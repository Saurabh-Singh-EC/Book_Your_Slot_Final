package com.tdd.bookyourslot.integration;

import com.tdd.bookyourslot.integration.support.AbstractIntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

/**
 * What a browser does when a page from another address calls the API (the test profile allows
 * http://frontend.example): it asks first (a preflight OPTIONS request), and reads the answer only if allowed.
 */
class CorsIntegrationTest extends AbstractIntegrationTest {

    private static final String ALLOWED = "http://frontend.example";
    private static final String UNKNOWN = "https://evil.example";

    @Autowired
    @Qualifier("requestMappingHandlerMapping")
    private RequestMappingHandlerMapping handlerMapping;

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
        assertThat(perform(preflight(ALLOWED, "/api/v1/bookings", "PATCH")).getStatus()).isEqualTo(403);
    }

    @Test
    void everyMethodAnEndpointUsesIsAllowed() throws Exception {
        // A new endpoint with a method CORS does not allow would work in Postman but fail in the browser.
        Set<String> used = new TreeSet<>();
        handlerMapping.getHandlerMethods().keySet().stream()
                .filter(mapping -> mapping.getPatternValues().stream().anyMatch(path -> path.startsWith("/api/")))
                .forEach(mapping -> mapping.getMethodsCondition().getMethods().stream().map(RequestMethod::name).forEach(used::add));

        assertThat(used).contains("GET", "POST", "PUT", "DELETE");
        for (String method : used) {
            assertThat(perform(preflight(ALLOWED, "/api/v1/movies", method)).getStatus()).as(method).isEqualTo(200);
        }
    }

    @Test
    void theFrontEndCanEditTheProfile() throws Exception {
        String token = registerAndLogin(uniqueEmail());

        MockHttpServletResponse preflight = perform(preflight(ALLOWED, "/api/v1/users/me", "PUT"));
        MockHttpServletResponse call = perform(put("/api/v1/users/me").header("Origin", ALLOWED)
                .header("Authorization", "Bearer " + token).contentType("application/json")
                .content(objectMapper.writeValueAsString(Map.of("firstName", "Ada", "lastName", "Admin", "address", "1 Main Street"))));

        assertThat(preflight.getStatus()).isEqualTo(200);
        assertThat(preflight.getHeader("Access-Control-Allow-Methods")).contains("PUT");
        assertThat(call.getStatus()).isEqualTo(200);
        assertThat(call.getHeader("Access-Control-Allow-Origin")).isEqualTo(ALLOWED);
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
