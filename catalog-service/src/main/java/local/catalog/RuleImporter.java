package local.catalog;

import jakarta.annotation.PostConstruct;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;

@Component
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
        digest=Files.readString(bundle.resolve("digest")).strip();
        namespace=db.queryForObject("SELECT namespace::text FROM catalog_state",String.class);
        if (digest.equals(db.queryForObject("SELECT digest FROM catalog_state",String.class))) {
            LoggerFactory.getLogger(getClass()).info("SRD unchanged, skipped import {}",digest);
            return;
        }
        String input=Files.readString(bundle.resolve("rules.json"));
        String actual=HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
            .digest(input.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        if (!digest.equals(actual)) throw new IllegalStateException("Invalid SRD bundle");
        tx.executeWithoutResult(status -> importRules(input));
    }

    private void importRules(String input) {
        if (digest.equals(db.queryForObject("SELECT digest FROM catalog_state FOR UPDATE",String.class))) return;
        db.execute("""
            CREATE TEMP TABLE incoming (
              id text, locale text, data jsonb NOT NULL, PRIMARY KEY(id,locale)
            ) ON COMMIT DROP
            """);
        int size=db.update("""
            INSERT INTO incoming
            SELECT obj->>'id',obj->>'locale',obj FROM jsonb_array_elements(?::jsonb) obj
            """,input);
        if (size==0) throw new IllegalArgumentException("Empty SRD bundle");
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
        LoggerFactory.getLogger(getClass()).info("Imported {} entries, {} new revisions",size,added);
    }
}
