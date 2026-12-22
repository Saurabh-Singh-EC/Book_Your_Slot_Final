package com.tdd.bookyourslot.integration;

import com.tdd.bookyourslot.integration.support.AbstractIntegrationTest;
import jakarta.servlet.RequestDispatcher;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import tools.jackson.databind.JsonNode;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * Every error is an RFC 9457 problem (application/problem+json), whichever part of the app writes it: the
 * controllers' exception handler, the security filter and handlers, or the /error page.
 */
class ProblemDetailsIntegrationTest extends AbstractIntegrationTest {

    @Test
    void anErrorFromTheControllersIsAProblem() throws Exception {
        JsonNode problem = problem(get("/api/v1/movies/999999999"), 404);

        // No "type": RFC 9457 reads a missing one as "about:blank" (the status says it all). "instance" is optional.
        assertThat(problem.propertyNames()).containsExactlyInAnyOrder("title", "status", "detail");
        assertThat(problem.get("title").asString()).isEqualTo("Not Found");
        assertThat(problem.get("detail").asString()).isEqualTo("Movie not found.");
    }

    @Test
    void anErrorFromTheSecurityFilterIsAProblem() throws Exception {
        JsonNode problem = problem(get("/api/v1/bookings").header("Authorization", "Bearer not-a-jwt"), 401);

        assertThat(problem.propertyNames()).containsExactlyInAnyOrder("title", "status", "detail");
        assertThat(problem.get("title").asString()).isEqualTo("Unauthorized");
    }

    @Test
    void theErrorPageAnswersWithAProblem() throws Exception {
        JsonNode problem = problem(get("/error").requestAttr(RequestDispatcher.ERROR_STATUS_CODE, 500), 500);

        assertThat(problem.propertyNames()).containsExactlyInAnyOrder("title", "status", "detail");
        assertThat(problem.get("detail").asString()).isEqualTo("Something went wrong. Please try again.");
    }

    @Test
    void validationErrorsAreListedPerField() throws Exception {
        JsonNode problem = problem(post("/api/v1/auth/register").contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of(
                        "firstName", "A", "lastName", "B", "email", "not-an-email", "password", PASSWORD, "address", "x"))), 400);

        assertThat(problem.get("detail").asString()).isEqualTo("Invalid email. Please enter a valid email address");
        assertThat(problem.get("errors").toString())
                .isEqualTo("[{\"field\":\"email\",\"message\":\"Invalid email. Please enter a valid email address\"}]");
    }

    private JsonNode problem(MockHttpServletRequestBuilder request, int status) throws Exception {
        MvcResult result = mockMvc.perform(request).andReturn();
        assertThat(result.getResponse().getStatus()).isEqualTo(status);
        assertThat(result.getResponse().getContentType()).startsWith(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        JsonNode problem = objectMapper.readTree(result.getResponse().getContentAsString());
        assertThat(problem.get("status").asInt()).isEqualTo(status);
        return problem;
    }
}
