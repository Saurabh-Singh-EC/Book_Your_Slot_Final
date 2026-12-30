package com.srb.kinobula.integration;

import com.srb.kinobula.integration.support.AbstractIntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.test.context.TestPropertySource;
import tools.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;

/** The API documentation, turned on as in local and UAT. */
@TestPropertySource(properties = "API_DOCS_ENABLED=true")
class ApiDocsIntegrationTest extends AbstractIntegrationTest {

    @Test
    void theSpecDescribesTheApiWithoutAToken() throws Exception {
        JsonNode spec = getUrl(null, "/v3/api-docs").assertStatus(200).json();

        assertThat(spec.at("/info/title").asString()).isEqualTo("Kinobula API");
        assertThat(spec.at("/components/securitySchemes/bearerToken/scheme").asString()).isEqualTo("bearer");
        List<String> paths = new ArrayList<>(spec.get("paths").propertyNames());
        assertThat(paths).contains("/api/v1/movies", "/api/v1/bookings", "/api/v1/auth/login", "/api/v1/admin/showtimes");
        assertThat(paths).allMatch(path -> path.startsWith("/api/"));
    }

    @Test
    void listsTakeOnlyPageAndSize() throws Exception {
        JsonNode spec = getUrl(null, "/v3/api-docs").assertStatus(200).json();

        List<String> parameters = new ArrayList<>();
        spec.at("/paths/~1api~1v1~1movies/get/parameters").forEach(parameter -> parameters.add(parameter.get("name").asString()));
        assertThat(parameters).containsExactly("page", "size");
    }

    // Checked against the running app, not the list the documentation is built from: an endpoint is documented as
    // needing a token exactly when calling it without one answers 401.
    @Test
    void everyEndpointDocumentedAsNeedingATokenRefusesACallWithoutOne() throws Exception {
        JsonNode spec = getUrl(null, "/v3/api-docs").assertStatus(200).json();

        int checked = 0;
        for (Map.Entry<String, JsonNode> path : spec.get("paths").properties()) {
            for (Map.Entry<String, JsonNode> operation : path.getValue().properties()) {
                boolean needsToken = operation.getValue().has("security");
                String url = path.getKey().replaceAll("\\{[^}]+}", "1");
                int status = call(request(HttpMethod.valueOf(operation.getKey().toUpperCase()), url)).status();

                assertThat(status == 401).as("%s %s answered %d", operation.getKey(), path.getKey(), status).isEqualTo(needsToken);
                checked++;
            }
        }
        assertThat(checked).isGreaterThan(25);
    }

    @Test
    void swaggerUiOpensWithoutAToken() throws Exception {
        // An HTML page: its status only, not the JSON body the other helpers read.
        assertThat(mockMvc.perform(get("/swagger-ui.html")).andReturn().getResponse().getStatus()).isEqualTo(302);
        assertThat(mockMvc.perform(get("/swagger-ui/index.html")).andReturn().getResponse().getStatus()).isEqualTo(200);
    }
}
