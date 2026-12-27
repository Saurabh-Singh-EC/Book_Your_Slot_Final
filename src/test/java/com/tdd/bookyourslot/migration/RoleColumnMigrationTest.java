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

/** V4 moves each user's role from the user_role and role tables onto the user, and every user keeps theirs. */
class RoleColumnMigrationTest {

    private static final MySQLContainer MYSQL = new MySQLContainer("mysql:8.4");
    private static JdbcTemplate db;

    @BeforeAll
    static void databaseAtV3() {
        MYSQL.start();
        db = new JdbcTemplate(new DriverManagerDataSource(MYSQL.getJdbcUrl(), MYSQL.getUsername(), MYSQL.getPassword()));
        flyway("3").migrate();
    }

    @AfterAll
    static void stop() {
        MYSQL.stop();
    }

    @Test
    void everyUserKeepsTheirRole() {
        long user = insertUser("user@example.com", "USER");
        long admin = insertUser("admin@example.com", "ADMIN");

        flyway("4").migrate();

        assertThat(db.queryForList("select email, role from user_info order by id"))
                .containsExactly(Map.of("email", "user@example.com", "role", "USER"),
                        Map.of("email", "admin@example.com", "role", "ADMIN"));
        assertThat(user).isNotEqualTo(admin);
        assertThat(db.queryForObject("select count(*) from information_schema.tables "
                + "where table_schema = database() and table_name in ('role', 'user_role')", Integer.class)).isZero();
    }

    private static long insertUser(String email, String roleName) {
        db.update("insert into user_info (email, first_name, last_name, password, address, token_version) "
                + "values (?, 'First', 'Last', 'hash', 'Street', 0)", email);
        Long id = db.queryForObject("select id from user_info where email = ?", Long.class, email);
        db.update("insert into user_role (fk_user_id, fk_role_id) values (?, (select id from role where name = ?))", id, roleName);
        return id;
    }

    private static Flyway flyway(String target) {
        return Flyway.configure().dataSource(MYSQL.getJdbcUrl(), MYSQL.getUsername(), MYSQL.getPassword())
                .locations("classpath:db/migration").target(target).load();
    }
}
