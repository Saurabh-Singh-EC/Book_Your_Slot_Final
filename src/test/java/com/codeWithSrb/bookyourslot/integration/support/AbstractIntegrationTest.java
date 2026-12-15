package com.codeWithSrb.bookyourslot.integration.support;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.testcontainers.containers.MySQLContainer;

import java.util.Map;
import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * Base class for integration tests: the full application (security filter, controllers, services, JPA)
 * against a real MySQL running in Docker via Testcontainers.
 *
 * <p>One MySQL container is started for the whole test run and shared by every subclass, so the
 * Spring context is also reused. Tests must therefore not depend on an empty database: create your
 * own data with unique values (see {@link #uniqueEmail()}).
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
public abstract class AbstractIntegrationTest {

    protected static final String BASE = "/api/v1/booking";
    protected static final String PASSWORD = "Passw0rd!";

    // Pinned LTS image so test runs are reproducible. Started once, stopped by Testcontainers at JVM exit.
    private static final MySQLContainer<?> MYSQL = new MySQLContainer<>("mysql:8.4");

    static {
        MYSQL.start();
    }

    @DynamicPropertySource
    static void datasource(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", MYSQL::getJdbcUrl);
        registry.add("spring.datasource.username", MYSQL::getUsername);
        registry.add("spring.datasource.password", MYSQL::getPassword);
    }

    @Autowired protected MockMvc mockMvc;
    @Autowired protected ObjectMapper objectMapper;
    @Autowired protected JdbcTemplate jdbcTemplate;

    // ---- request helpers -------------------------------------------------------------------

    /** Sends the request and returns status + parsed JSON body. Never throws on 4xx/5xx. */
    protected ApiResponse call(MockHttpServletRequestBuilder request) throws Exception {
        MvcResult result = mockMvc.perform(request).andReturn();
        String body = result.getResponse().getContentAsString();
        return new ApiResponse(result.getResponse().getStatus(), body.isBlank() ? null : objectMapper.readTree(body));
    }

    protected ApiResponse getAs(String token, String path) throws Exception {
        return call(withToken(get(BASE + path), token));
    }

    protected ApiResponse postAs(String token, String path, Object body) throws Exception {
        return call(withToken(post(BASE + path), token)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(body)));
    }

    protected ApiResponse postPublic(String path, Object body) throws Exception {
        return postAs(null, path, body);
    }

    private static MockHttpServletRequestBuilder withToken(MockHttpServletRequestBuilder request, String token) {
        return token == null ? request : request.header("Authorization", "Bearer " + token);
    }

    // ---- user helpers ----------------------------------------------------------------------

    protected static String uniqueEmail() {
        return "user-" + UUID.randomUUID().toString().substring(0, 8) + "@test.com";
    }

    protected ApiResponse register(String email) throws Exception {
        return postPublic("/register", Map.of(
                "firstName", "Test", "lastName", "User", "email", email, "password", PASSWORD, "address", "1 Test Street"));
    }

    protected ApiResponse login(String email, String password) throws Exception {
        return postPublic("/login", Map.of("email", email, "password", password));
    }

    /** Registers a new user with {@link #PASSWORD} and returns their access token. */
    protected String registerAndLogin(String email) throws Exception {
        register(email).assertStatus(200);
        return login(email, PASSWORD).assertStatus(200).json().at("/data/access_token").asText();
    }

    /** Gives the user the ADMIN role directly in the database (there is no API for it yet). */
    protected void makeAdmin(String email) {
        jdbcTemplate.update("""
                update user_role set fk_role_id = (select id from role where name = 'ADMIN')
                where fk_user_id = (select id from user_info where email = ?)""", email);
    }

    /** Status + JSON body of a response, with small assertion helpers. */
    public record ApiResponse(int status, JsonNode json) {

        public ApiResponse assertStatus(int expected) {
            if (status != expected) {
                throw new AssertionError("Expected HTTP " + expected + " but got " + status + ": " + json);
            }
            return this;
        }

        /** The user-facing text: "message" on success, "reason" on error. */
        public String text() {
            if (json == null) return "";
            return json.hasNonNull("reason") ? json.get("reason").asText() : json.path("message").asText();
        }
    }
}
