package com.tdd.bookyourslot.integration.support;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ArrayNode;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.mysql.MySQLContainer;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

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

    protected static final String BASE = "/api/v1";
    protected static final String PASSWORD = "Passw0rd!-2030";

    // Pinned LTS image so test runs are reproducible. Started once, stopped by Testcontainers at JVM exit.
    private static final MySQLContainer MYSQL = new MySQLContainer("mysql:8.4");
    // Catches the app's emails; nothing is delivered. Port 1025 takes mail, 8025 is its API.
    private static final GenericContainer<?> MAILPIT = new GenericContainer<>("axllent/mailpit:v1.35.1")
            .withExposedPorts(1025, 8025);

    static {
        MYSQL.start();
        MAILPIT.start();
    }

    @DynamicPropertySource
    static void datasource(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", MYSQL::getJdbcUrl);
        registry.add("spring.datasource.username", MYSQL::getUsername);
        registry.add("spring.datasource.password", MYSQL::getPassword);
        registry.add("spring.mail.host", MAILPIT::getHost);
        registry.add("spring.mail.port", () -> MAILPIT.getMappedPort(1025));
    }

    @Autowired protected MockMvc mockMvc;
    @Autowired protected ObjectMapper objectMapper;
    @Autowired protected JdbcTemplate jdbcTemplate;

    /**
     * Every item of a paged list, read page by page (the tests share one database, so a list can span pages).
     */
    protected ArrayNode allPages(String token, String path) throws Exception {
        ArrayNode items = objectMapper.createArrayNode();
        for (int page = 0; ; page++) {
            JsonNode body = getUrl(token, path + (path.contains("?") ? "&" : "?") + "size=100&page=" + page).assertStatus(200).json();
            body.path("content").forEach(items::add);
            if (page + 1 >= body.at("/page/totalPages").asInt()) {
                return items;
            }
        }
    }

    /** The emails the app sent during the tests. */
    protected Mailbox mailbox() {
        return new Mailbox(MAILPIT, objectMapper);
    }

    /**
     * Starts every request at once from a start gate (as close as threads allow), so their transactions really
     * overlap, and returns the responses in task order.
     */
    protected static List<ApiResponse> runAtTheSameTime(List<Callable<ApiResponse>> requests) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(requests.size());
        try {
            CountDownLatch ready = new CountDownLatch(requests.size());
            CountDownLatch go = new CountDownLatch(1);
            List<Future<ApiResponse>> futures = new ArrayList<>();
            for (Callable<ApiResponse> request : requests) {
                futures.add(pool.submit(() -> {
                    ready.countDown();
                    go.await();
                    return request.call();
                }));
            }
            ready.await();
            go.countDown();
            List<ApiResponse> responses = new ArrayList<>();
            for (Future<ApiResponse> future : futures) {
                responses.add(future.get(60, TimeUnit.SECONDS));
            }
            return responses;
        } finally {
            pool.shutdownNow();
        }
    }

    /** Sends the request and returns status + parsed JSON body. Never throws on 4xx/5xx. */
    protected ApiResponse call(MockHttpServletRequestBuilder request) throws Exception {
        MvcResult result = mockMvc.perform(request).andReturn();
        String body = result.getResponse().getContentAsString();
        return new ApiResponse(result.getResponse().getStatus(), body.isBlank() ? null : objectMapper.readTree(body));
    }

    protected ApiResponse send(MockHttpServletRequestBuilder request, String token, Object body) throws Exception {
        if (token != null) {
            request.header("Authorization", "Bearer " + token);
        }
        if (body != null) {
            request.contentType(MediaType.APPLICATION_JSON).content(objectMapper.writeValueAsString(body));
        }
        return call(request);
    }

    protected ApiResponse getUrl(String token, String path) throws Exception {
        return send(get(path), token, null);
    }

    protected ApiResponse postUrl(String token, String path, Object body) throws Exception {
        return send(post(path), token, body);
    }

    protected ApiResponse getAs(String token, String path) throws Exception {
        return getUrl(token, BASE + path);
    }

    protected ApiResponse postAs(String token, String path, Object body) throws Exception {
        return postUrl(token, BASE + path, body);
    }

    protected ApiResponse postPublic(String path, Object body) throws Exception {
        return postAs(null, path, body);
    }

    protected static String uniqueEmail() {
        return "user-" + UUID.randomUUID().toString().substring(0, 8) + "@test.com";
    }

    protected ApiResponse register(String email) throws Exception {
        return postPublic("/auth/register", Map.of(
                "firstName", "Test", "lastName", "User", "email", email, "password", PASSWORD, "address", "1 Test Street"));
    }

    protected ApiResponse login(String email, String password) throws Exception {
        return postPublic("/auth/login", Map.of("email", email, "password", password));
    }

    /** Registers a user whose email address is already verified, so they can log in. */
    protected ApiResponse registerVerified(String email) throws Exception {
        ApiResponse response = register(email).assertStatus(201);
        verifyEmail(email);
        return response;
    }

    protected String registerAndLogin(String email) throws Exception {
        registerVerified(email);
        return login(email, PASSWORD).assertStatus(200).json().at("/access_token").asString();
    }

    /** Registers a new user, makes them admin and returns an access token that carries the admin permissions. */
    protected String registerAdminAndLogin() throws Exception {
        String email = uniqueEmail();
        registerVerified(email);
        makeAdmin(email);
        return login(email, PASSWORD).assertStatus(200).json().at("/access_token").asString();
    }

    /** Marks the email address verified directly in the database, as following the emailed link would. */
    protected void verifyEmail(String email) {
        jdbcTemplate.update("update user_info set email_verified_at = now(6) where email = ?", email);
    }

    /** Gives the user the ADMIN role directly in the database (an existing token keeps its old permissions). */
    protected void makeAdmin(String email) {
        jdbcTemplate.update("update user_info set role = 'ADMIN' where email = ?", email);
    }

    public record ApiResponse(int status, JsonNode json) {

        public ApiResponse assertStatus(int expected) {
            if (status != expected) {
                throw new AssertionError("Expected HTTP " + expected + " but got " + status + ": " + json);
            }
            return this;
        }

        public String text() {
            if (json == null) return "";
            return json.path("detail").asString();
        }
    }
}
