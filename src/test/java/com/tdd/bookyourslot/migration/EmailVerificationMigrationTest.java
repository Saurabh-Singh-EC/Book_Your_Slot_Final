package com.tdd.bookyourslot.migration;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.mysql.MySQLContainer;

import static org.assertj.core.api.Assertions.assertThat;

/** V6 adds email verification; accounts that existed before count as verified, so nobody is locked out. */
class EmailVerificationMigrationTest {

    private static final MySQLContainer MYSQL = new MySQLContainer("mysql:8.4");
    private static JdbcTemplate db;

    @BeforeAll
    static void databaseAtV5() {
        MYSQL.start();
        db = new JdbcTemplate(new DriverManagerDataSource(MYSQL.getJdbcUrl(), MYSQL.getUsername(), MYSQL.getPassword()));
        flyway("5").migrate();
    }

    @AfterAll
    static void stop() {
        MYSQL.stop();
    }

    @Test
    void existingAccountsAreVerifiedAndTheLinkTableExists() {
        db.update("insert into user_info (email, first_name, last_name, password, address, token_version, role) "
                + "values ('alice@example.com', 'Alice', 'Meier', 'hash', 'Street 1', 0, 'USER')");

        flyway("6").migrate();

        assertThat(db.queryForObject("select email_verified_at is not null from user_info where email = 'alice@example.com'",
                Boolean.class)).isTrue();
        assertThat(db.queryForObject("select is_nullable from information_schema.columns where table_schema = database() "
                + "and table_name = 'user_info' and column_name = 'email_verified_at'", String.class)).isEqualTo("YES");
        assertThat(db.queryForObject("select count(*) from email_verification", Integer.class)).isZero();
    }

    private static Flyway flyway(String target) {
        return Flyway.configure().dataSource(MYSQL.getJdbcUrl(), MYSQL.getUsername(), MYSQL.getPassword())
                .locations("classpath:db/migration").target(target).load();
    }
}
