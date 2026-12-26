package com.tdd.bookyourslot.integration;

import com.tdd.bookyourslot.integration.support.AbstractIntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;

/**
 * What a browser does when a page from another address calls the API (the test profile allows
 * http://frontend.example): it asks first (a preflight OPTIONS request), and reads the answer only if allowed.
 */
class CorsIntegrationTest extends AbstractIntegrationTest {

    private static final String ALLOWED = "http://frontend.example";
    private static final String UNKNOWN = "https://evil.example";

    @Test
    void aPreflightFromTheFrontEndIsAllowedWithoutAToken() throws Exception {
        MockHttpServletResponse response = perform(preflight(ALLOWED, "/api/v1/bookings", "POST"));

        assertThat(response.getStatus()).isEqualTo(200);
        assertThat(response.getHeader("Access-Control-Allow-Origin")).isEqualTo(ALLOWED);
        assertThat(response.getHeader("Access-Control-Allow-Methods")).contains("POST");
        assertThat(response.getHeader("Access-Control-Allow-Headers")).containsIgnoringCase("authorization").containsIgnoringCase("content-type");
        assertThat(response.getHeader("Access-Control-Max-Age")).isEqualTo("3600");
        // Tokens travel in a header: cookies are never allowed.
        assertThat(response.getHeader("Access-Control-Allow-Credentials")).isNull();
    }

    @Test
    void theFrontEndCanReadAnswers() throws Exception {
        MockHttpServletResponse response = perform(get("/api/v1/movies").header("Origin", ALLOWED));

        assertThat(response.getStatus()).isEqualTo(200);
        assertThat(response.getHeader("Access-Control-Allow-Origin")).isEqualTo(ALLOWED);
    }

    @Test
    void anyOtherWebsiteIsRefused() throws Exception {
        MockHttpServletResponse preflight = perform(preflight(UNKNOWN, "/api/v1/bookings", "POST"));
        MockHttpServletResponse call = perform(get("/api/v1/movies").header("Origin", UNKNOWN));

        assertThat(preflight.getStatus()).isEqualTo(403);
        assertThat(call.getStatus()).isEqualTo(403);
        assertThat(preflight.getHeader("Access-Control-Allow-Origin")).isNull();
        assertThat(call.getHeader("Access-Control-Allow-Origin")).isNull();
    }

    @Test
    void onlyTheMethodsTheApiUsesAreAllowed() throws Exception {
        assertThat(perform(preflight(ALLOWED, "/api/v1/bookings", "DELETE")).getStatus()).isEqualTo(403);
    }

    @Test
    void callsWithoutAnOriginAreNotAffected() throws Exception {
        // Postman, curl, other servers: CORS is only about browsers.
        MockHttpServletResponse response = perform(get("/api/v1/movies"));

        assertThat(response.getStatus()).isEqualTo(200);
        assertThat(response.getHeader("Access-Control-Allow-Origin")).isNull();
    }

    private static MockHttpServletRequestBuilder preflight(String origin, String path, String method) {
        return options(path).header("Origin", origin)
                .header("Access-Control-Request-Method", method)
                .header("Access-Control-Request-Headers", "authorization,content-type");
    }

    private MockHttpServletResponse perform(MockHttpServletRequestBuilder request) throws Exception {
        return mockMvc.perform(request).andReturn().getResponse();
    }
}
