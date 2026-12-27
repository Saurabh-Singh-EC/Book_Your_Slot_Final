package com.tdd.bookyourslot.migration;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.mysql.MySQLContainer;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** V5 widens user ids (and what points to them) to BIGINT and makes the user's fields required, keeping all data. */
class LongUserIdMigrationTest {

    private static final MySQLContainer MYSQL = new MySQLContainer("mysql:8.4");
    private static JdbcTemplate db;

    @BeforeAll
    static void databaseAtV4() {
        MYSQL.start();
        db = new JdbcTemplate(new DriverManagerDataSource(MYSQL.getJdbcUrl(), MYSQL.getUsername(), MYSQL.getPassword()));
        flyway("4").migrate();
    }

    @AfterAll
    static void stop() {
        MYSQL.stop();
    }

    @Test
    void userIdsBecomeBigintAndNothingIsLost() {
        db.update("insert into user_info (email, first_name, last_name, password, address, token_version, role) "
                + "values ('alice@example.com', 'Alice', 'Meier', 'hash', 'Street 1', 0, 'USER')");
        Long alice = db.queryForObject("select id from user_info where email = 'alice@example.com'", Long.class);
        db.update("insert into notification (created_at, message, type, fk_user_id) values (now(), 'Hello', 'SHOW_CANCELLED', ?)", alice);

        flyway("5").migrate();

        assertThat(db.queryForObject("select fk_user_id from notification where message = 'Hello'", Long.class)).isEqualTo(alice);
        assertThat(columns("select table_name as t, column_name as c, data_type as type from information_schema.columns "
                + "where table_schema = database() and ((table_name = 'user_info' and column_name = 'id') or column_name = 'fk_user_id')"))
                .allSatisfy(column -> assertThat(column.get("type")).isEqualTo("bigint"))
                .hasSize(3);
        assertThat(columns("select column_name as c, is_nullable as nullable from information_schema.columns "
                + "where table_schema = database() and table_name = 'user_info' "
                + "and column_name in ('first_name', 'last_name', 'email', 'password', 'address')"))
                .hasSize(5).allSatisfy(column -> assertThat(column.get("nullable")).isEqualTo("NO"));
        // The links to users are enforced again.
        assertThat(db.queryForObject("select count(*) from information_schema.referential_constraints "
                + "where constraint_schema = database() and constraint_name in ('fk_booking_user', 'fk_notification_user')", Integer.class))
                .isEqualTo(2);
    }

    private static List<Map<String, Object>> columns(String sql) {
        return db.queryForList(sql);
    }

    private static Flyway flyway(String target) {
        return Flyway.configure().dataSource(MYSQL.getJdbcUrl(), MYSQL.getUsername(), MYSQL.getPassword())
                .locations("classpath:db/migration").target(target).load();
    }
}
