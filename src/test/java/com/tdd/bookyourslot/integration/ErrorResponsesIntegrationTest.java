package com.tdd.bookyourslot.integration;

import com.tdd.bookyourslot.integration.support.AbstractIntegrationTest;
import jakarta.servlet.RequestDispatcher;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;

class ErrorResponsesIntegrationTest extends AbstractIntegrationTest {

    private String token;

    @BeforeEach
    void login() throws Exception {
        token = registerAndLogin(uniqueEmail());
    }

    @Test
    void unknownRouteIs404() throws Exception {
        ApiResponse response = getAs(token, "/no-such-route").assertStatus(404);

        assertThat(response.text()).isEqualTo("The requested resource was not found.");
        assertNoInternals(response);
    }

    // The URLs from before the move to /auth, /users/me and /bookings: nothing may still depend on them.
    @ParameterizedTest(name = "{0} {1}")
    @CsvSource({
            "POST, /api/v1/booking/register",
            "POST, /api/v1/booking/login",
            "POST, /api/v1/booking/refresh-token",
            "POST, /api/v1/booking/reset-password",
            "GET,  /api/v1/booking/verify/password/abc",
            "POST, /api/v1/booking/reset-password/key",
            "GET,  /api/v1/booking/user/profile",
            "POST, /api/v1/booking/user/reset-password",
            "GET,  /api/v1/booking",
            "POST, /api/v1/booking/book",
            "POST, /api/v1/booking/cancel",
    })
    void oldUrlsAreGone(String method, String path) throws Exception {
        call(request(HttpMethod.valueOf(method), path).header("Authorization", "Bearer " + token)).assertStatus(404);
    }

    @Test
    void wrongParameterTypeIs400NamingTheParameter() throws Exception {
        ApiResponse response = call(get("/api/v1/movies/abc")).assertStatus(400);

        assertThat(response.text()).isEqualTo("Invalid value for 'movieId'.");
        assertNoInternals(response);
        assertThat(postAs(token, "/bookings/abc/cancel", null).assertStatus(400).text()).isEqualTo("Invalid value for 'bookingId'.");
    }

    @Test
    void unreadableBodyIs400() throws Exception {
        ApiResponse response = call(post(BASE + "/bookings").header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON).content("{not json")).assertStatus(400);

        assertThat(response.text()).isEqualTo("The request body is missing or is not valid JSON.");
        assertNoInternals(response);
    }

    @Test
    void wrongMethodIs405AndSaysWhichMethodsWork() throws Exception {
        MvcResult result = mockMvc.perform(delete(BASE + "/bookings").header("Authorization", "Bearer " + token)).andReturn();

        assertThat(result.getResponse().getStatus()).isEqualTo(405);
        assertThat(result.getResponse().getHeader("Allow")).contains("POST");
        assertThat(result.getResponse().getContentAsString()).contains("Method DELETE is not supported for this resource.");
    }

    @Test
    void errorEndpointAnswersWithTheForwardedStatusAndNeedsNoToken() throws Exception {
        // What the servlet container does when an error happens outside Spring MVC.
        ApiResponse serverError = call(get("/error").requestAttr(RequestDispatcher.ERROR_STATUS_CODE, 500)).assertStatus(500);
        ApiResponse badRequest = call(get("/error").requestAttr(RequestDispatcher.ERROR_STATUS_CODE, 400)).assertStatus(400);
        ApiResponse direct = call(get("/error")).assertStatus(404);

        assertThat(serverError.text()).isEqualTo("Something went wrong. Please try again.");
        assertThat(badRequest.text()).isEqualTo("Bad Request.");
        assertThat(direct.text()).isEqualTo("The requested resource was not found.");
        for (ApiResponse response : List.of(serverError, badRequest, direct)) {
            assertThat(response.json().path("statusCode").asInt()).isEqualTo(response.status());
        }
    }

    private static void assertNoInternals(ApiResponse response) {
        assertThat(response.json().toString())
                .doesNotContain("developerMessage", "java.", "Exception", "org.springframework");
    }
}
