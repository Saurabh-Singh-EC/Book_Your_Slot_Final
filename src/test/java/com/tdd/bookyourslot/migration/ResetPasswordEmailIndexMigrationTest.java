package com.tdd.bookyourslot.migration;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.mysql.MySQLContainer;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** V8 indexes reset_password.email, so deleting one email's links no longer reads the whole table. */
class ResetPasswordEmailIndexMigrationTest {

    private static final MySQLContainer MYSQL = new MySQLContainer("mysql:8.4");
    private static JdbcTemplate db;

    @BeforeAll
    static void databaseAtV7() {
        MYSQL.start();
        db = new JdbcTemplate(new DriverManagerDataSource(MYSQL.getJdbcUrl(), MYSQL.getUsername(), MYSQL.getPassword()));
        flyway("7").migrate();
    }

    @AfterAll
    static void stop() {
        MYSQL.stop();
    }

    @Test
    void keepsTheLinksAndDeletesOneEmailsLinksThroughTheIndex() {
        for (int i = 0; i < 20; i++) {
            db.update("insert into reset_password (email, key_hash, expires_at) values (?, ?, now(6))",
                    "user" + i + "@example.com", String.format("%064d", i));
        }

        flyway("8").migrate();

        assertThat(db.queryForObject("select count(*) from reset_password", Integer.class)).isEqualTo(20);
        // The statement ResetPasswordRepository.deleteByEmail runs.
        Map<String, Object> plan = db.queryForMap("explain delete from reset_password where email = 'user7@example.com'");
        assertThat(plan.get("key")).isEqualTo("idx_reset_password_email");
    }

    private static Flyway flyway(String target) {
        return Flyway.configure().dataSource(MYSQL.getJdbcUrl(), MYSQL.getUsername(), MYSQL.getPassword())
                .locations("classpath:db/migration").target(target).load();
    }
}
