package local.catalog;

import java.nio.file.Path;
import org.flywaydb.core.api.migration.BaseJavaMigration;
import org.flywaydb.core.api.migration.Context;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.springframework.stereotype.Component;

@Component
public class V6__Seed_SRD extends BaseJavaMigration {
    private final Path bundle;

    public V6__Seed_SRD(@Value("${catalog.bundle}") Path bundle) {
        this.bundle=bundle;
    }

    @Override
    public void migrate(Context context) {
        // Flyway owns the connection and commits the data together with the migration.
        var source=new SingleConnectionDataSource(context.getConnection(),true);
        RuleImporter.synchronize(new JdbcTemplate(source),bundle);
    }
}
