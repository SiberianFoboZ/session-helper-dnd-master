package local.catalog;

import jakarta.annotation.PostConstruct;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.sql.init.dependency.DependsOnDatabaseInitialization;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;

@Component
@DependsOnDatabaseInitialization
class RuleImporter {
    private final JdbcTemplate db;
    private final TransactionTemplate tx;
    private final Path bundle;
    String digest;
    String namespace;

    RuleImporter(JdbcTemplate db, TransactionTemplate tx, @Value("${catalog.bundle}") Path bundle) {
        this.db=db;
        this.tx=tx;
        this.bundle=bundle;
    }

    @PostConstruct
    void initialize() throws Exception {
        namespace=db.queryForObject("SELECT namespace::text FROM catalog_state",String.class);
        digest=tx.execute(status -> synchronize(db,bundle));
    }

    // Both callers own the transaction. Lock before checking the installed version.
    static String synchronize(JdbcTemplate db,Path bundle) {
        try {
            return load(db,bundle);
        } catch (java.io.IOException | java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException("Cannot load SRD bundle",e);
        }
    }

    private static String load(JdbcTemplate db,Path bundle)
            throws java.io.IOException, java.security.NoSuchAlgorithmException {
        String digest=Files.readString(bundle.resolve("digest")).strip();
        int expected=Integer.parseInt(Files.readString(bundle.resolve("count")).strip());
        if(expected<1)throw new IllegalStateException("Empty SRD bundle");
        String installed=db.queryForObject("SELECT digest FROM catalog_state FOR UPDATE",String.class);
        if (digest.equals(installed) && expected==db.queryForObject(
                "SELECT count(*) FROM rule_revision WHERE current_entry",Integer.class)) {
            LoggerFactory.getLogger(RuleImporter.class).info("SRD unchanged, skipped import {}",digest);
            return digest;
        }
        String input=Files.readString(bundle.resolve("rules.json"));
        String actual=HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
            .digest(input.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        if (!digest.equals(actual)) throw new IllegalStateException("Invalid SRD bundle");
        db.execute("""
            CREATE TEMP TABLE incoming (
              id text, locale text, data jsonb NOT NULL, PRIMARY KEY(id,locale)
            ) ON COMMIT DROP
            """);
        int size=db.update("""
            INSERT INTO incoming
            SELECT obj->>'id',obj->>'locale',obj FROM jsonb_array_elements(?::jsonb) obj
            """,input);
        if (size!=expected) throw new IllegalStateException("Unexpected SRD entry count");
        db.update("""
            UPDATE rule_revision r SET current_entry=false WHERE r.current_entry
              AND NOT EXISTS(SELECT FROM incoming i WHERE i.id=r.id AND i.locale=r.locale AND i.data=r.data)
            """);
        int added=db.update("""
            INSERT INTO rule_revision(id,locale,revision,data)
            SELECT i.id,i.locale,1+coalesce(max(r.revision),0),i.data
            FROM incoming i LEFT JOIN rule_revision r USING(id,locale)
            GROUP BY i.id,i.locale HAVING NOT coalesce(bool_or(r.current_entry),false)
            """);
        db.update("UPDATE catalog_state SET digest=?",digest);
        db.update("INSERT INTO catalog_outbox(digest) VALUES (?)",digest);
        LoggerFactory.getLogger(RuleImporter.class).info("Imported {} entries, {} new revisions",size,added);
        return digest;
    }
}
