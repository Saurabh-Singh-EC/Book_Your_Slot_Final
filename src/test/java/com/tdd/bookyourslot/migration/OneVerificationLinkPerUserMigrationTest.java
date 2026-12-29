package com.tdd.bookyourslot.migration;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.mysql.MySQLContainer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** V7 allows one verification link per user; duplicates left by simultaneous resends keep only the newest. */
class OneVerificationLinkPerUserMigrationTest {

    private static final MySQLContainer MYSQL = new MySQLContainer("mysql:8.4");
    private static JdbcTemplate db;

    @BeforeAll
    static void databaseAtV6() {
        MYSQL.start();
        db = new JdbcTemplate(new DriverManagerDataSource(MYSQL.getJdbcUrl(), MYSQL.getUsername(), MYSQL.getPassword()));
        flyway("6").migrate();
    }

    @AfterAll
    static void stop() {
        MYSQL.stop();
    }

    @Test
    void keepsTheNewestLinkOfEachUserAndAllowsNoSecondOne() {
        long alice = user("alice@example.com");
        long bob = user("bob@example.com");
        link(alice, "a1");
        link(alice, "a2");
        link(bob, "b1");

        flyway("7").migrate();

        assertThat(db.queryForList("select key_hash from email_verification order by key_hash", String.class))
                .containsExactly(hash("a2"), hash("b1"));
        assertThatThrownBy(() -> link(bob, "b2")).isInstanceOf(DuplicateKeyException.class);
        assertThat(db.queryForList("select distinct index_name from information_schema.statistics where table_schema = "
                + "database() and table_name = 'email_verification' and column_name = 'fk_user_id'", String.class))
                .containsExactly("uk_email_verification_user");
    }

    private static long user(String email) {
        db.update("insert into user_info (email, first_name, last_name, password, address, token_version, role) "
                + "values (?, 'Test', 'User', 'hash', 'Street 1', 0, 'USER')", email);
        return db.queryForObject("select id from user_info where email = ?", Long.class, email);
    }

    private static void link(long userId, String key) {
        db.update("insert into email_verification (fk_user_id, key_hash, created_at, expires_at) "
                + "values (?, ?, now(6), now(6) + interval 1 day)", userId, hash(key));
    }

    private static String hash(String key) {
        return (key + "-".repeat(64)).substring(0, 64);
    }

    private static Flyway flyway(String target) {
        return Flyway.configure().dataSource(MYSQL.getJdbcUrl(), MYSQL.getUsername(), MYSQL.getPassword())
                .locations("classpath:db/migration").target(target).load();
    }
}
