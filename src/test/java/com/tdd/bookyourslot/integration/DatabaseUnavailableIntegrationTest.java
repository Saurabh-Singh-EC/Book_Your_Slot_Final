package com.tdd.bookyourslot.integration;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.MethodOrderer.OrderAnnotation;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.TestInstance.Lifecycle;
import org.junit.jupiter.api.TestMethodOrder;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.testcontainers.mysql.MySQLContainer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.time.Duration;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * Real database outages on this class's own MySQL (not the one shared by the other integration tests): first a
 * frozen database (paused: no answer, no refusal), then a stopped one. Every path that reaches it must answer 503.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@TestInstance(Lifecycle.PER_CLASS)
@TestMethodOrder(OrderAnnotation.class)
class DatabaseUnavailableIntegrationTest {

    private static final String BASE = "/api/v1";
    private static final String EMAIL = "outage@test.com";
    private static final String PASSWORD = "Passw0rd!-2030";
    private static final String UNAVAILABLE = "The service is temporarily unavailable. Please try again shortly.";

    private static final MySQLContainer MYSQL = new MySQLContainer("mysql:8.4");

    static {
        MYSQL.start();
    }

    @DynamicPropertySource
    static void datasource(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", MYSQL::getJdbcUrl);
        registry.add("spring.datasource.username", MYSQL::getUsername);
        registry.add("spring.datasource.password", MYSQL::getPassword);
        // Short limits keep the test fast (production: 5s to connect, 30s for an answer).
        registry.add("spring.datasource.hikari.connection-timeout", () -> "2000");
        registry.add("spring.datasource.hikari.validation-timeout", () -> "1000");
        registry.add("spring.datasource.hikari.data-source-properties.connectTimeout", () -> "2000");
        registry.add("spring.datasource.hikari.data-source-properties.socketTimeout", () -> "3000");
    }

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private JdbcTemplate jdbcTemplate;

    private String token;

    @BeforeAll
    void registerUserWhileTheDatabaseIsUp() throws Exception {
        Map<String, String> registration = Map.of(
                "firstName", "Out", "lastName", "Age", "email", EMAIL, "password", PASSWORD, "address", "1 Test Street");
        assertThat(call(json(post(BASE + "/auth/register"), registration)).status()).isEqualTo(201);
        jdbcTemplate.update("update user_info set email_verified_at = now(6) where email = ?", EMAIL);
        token = call(json(post(BASE + "/auth/login"), Map.of("email", EMAIL, "password", PASSWORD)))
                .json().at("/access_token").asString();
    }

    // A frozen database must not hang the build either: fail instead.
    @Test
    @Order(1)
    @Timeout(value = 90, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
    void answers503WhenTheDatabaseIsFrozenAndRecoversAfterwards() throws Exception {
        MYSQL.getDockerClient().pauseContainerCmd(MYSQL.getContainerId()).exec();
        try {
            long start = System.nanoTime();
            assertUnavailable(get("/api/v1/movies"));
            assertUnavailable(get(BASE + "/bookings").header("Authorization", "Bearer " + token));
            assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(Duration.ofSeconds(30));
        } finally {
            MYSQL.getDockerClient().unpauseContainerCmd(MYSQL.getContainerId()).exec();
        }

        assertThat(call(get("/api/v1/movies")).status()).isEqualTo(200);
        assertThat(call(get(BASE + "/bookings").header("Authorization", "Bearer " + token)).status()).isEqualTo(200);
    }

    @Test
    @Order(2)
    void answers503WhenTheDatabaseIsStopped() throws Exception {
        MYSQL.stop();

        assertUnavailable(get("/api/v1/movies"));
        assertUnavailable(get(BASE + "/bookings").header("Authorization", "Bearer " + token));
        assertUnavailable(json(post(BASE + "/auth/login"), Map.of("email", EMAIL, "password", PASSWORD)));
        assertUnavailable(json(post(BASE + "/auth/register"), Map.of(
                "firstName", "New", "lastName", "User", "email", "new@test.com", "password", PASSWORD, "address", "1 Test Street")));
    }

    private void assertUnavailable(MockHttpServletRequestBuilder request) throws Exception {
        Response response = call(request);
        assertThat(response.status()).as(response.json().toString()).isEqualTo(503);
        assertThat(response.json().get("detail").asString()).isEqualTo(UNAVAILABLE);
    }

    private MockHttpServletRequestBuilder json(MockHttpServletRequestBuilder request, Object body) {
        return request.contentType(MediaType.APPLICATION_JSON).content(objectMapper.writeValueAsString(body));
    }

    private Response call(MockHttpServletRequestBuilder request) throws Exception {
        MvcResult result = mockMvc.perform(request).andReturn();
        return new Response(result.getResponse().getStatus(), objectMapper.readTree(result.getResponse().getContentAsString()));
    }

    private record Response(int status, JsonNode json) {
    }
}
