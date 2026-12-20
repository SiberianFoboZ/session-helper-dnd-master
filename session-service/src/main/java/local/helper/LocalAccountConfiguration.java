package local.helper;

import org.springframework.boot.sql.init.dependency.DependsOnDatabaseInitialization;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.UUID;

@Configuration(proxyBeanMethods=false)
@Profile("local & !production")
class LocalAccountConfiguration {
    // The normal email validator cannot register an address without a domain suffix.
    private static final String EMAIL = "session-manager@localhost";

    @Bean
    @DependsOnDatabaseInitialization
    Auth.Account localAccount(JdbcTemplate db) {
        db.update("INSERT INTO account(id,email,login) VALUES(?,?,?) ON CONFLICT(email) DO NOTHING",
            UUID.randomUUID(), EMAIL, "session-manager");
        return db.queryForObject("SELECT id,email,login FROM account WHERE email=?",
            (rs,n)->new Auth.Account(rs.getObject("id",UUID.class),rs.getString("email"),rs.getString("login")),EMAIL);
    }
}
