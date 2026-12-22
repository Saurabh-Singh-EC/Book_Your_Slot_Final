package com.tdd.bookyourslot.integration;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.testcontainers.mysql.MySQLContainer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * A real database outage: this class stops its own MySQL (not the one shared by the other integration tests) and
 * expects 503 from every path that reaches the database. Getting connections again afterwards is Hikari's job.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class DatabaseUnavailableIntegrationTest {

    private static final String BASE = "/api/v1/booking";
    private static final String EMAIL = "outage@test.com";
    private static final String PASSWORD = "Passw0rd!";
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
        // Keeps the test short: each request waits this long for a connection before giving up.
        registry.add("spring.datasource.hikari.connection-timeout", () -> "2000");
    }

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;

    @Test
    void answers503WhileTheDatabaseIsDown() throws Exception {
        Map<String, String> registration = Map.of(
                "firstName", "Out", "lastName", "Age", "email", EMAIL, "password", PASSWORD, "address", "1 Test Street");
        assertThat(call(json(post(BASE + "/register"), registration)).status()).isEqualTo(201);
        String token = call(json(post(BASE + "/login"), Map.of("email", EMAIL, "password", PASSWORD)))
                .json().at("/data/access_token").asString();

        MYSQL.stop();

        assertUnavailable(get("/api/v1/movies"));
        assertUnavailable(get(BASE).header("Authorization", "Bearer " + token));
        assertUnavailable(json(post(BASE + "/login"), Map.of("email", EMAIL, "password", PASSWORD)));
        assertUnavailable(json(post(BASE + "/register"), Map.of(
                "firstName", "New", "lastName", "User", "email", "new@test.com", "password", PASSWORD, "address", "1 Test Street")));
    }

    private void assertUnavailable(MockHttpServletRequestBuilder request) throws Exception {
        Response response = call(request);
        assertThat(response.status()).as(response.json().toString()).isEqualTo(503);
        assertThat(response.json().get("reason").asString()).isEqualTo(UNAVAILABLE);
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
