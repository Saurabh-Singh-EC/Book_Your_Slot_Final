package com.srb.kinobula.integration;

import com.srb.kinobula.integration.support.AbstractIntegrationTest;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

/** Without API_DOCS_ENABLED, as in prod, the API documentation does not exist. */
class ApiDocsOffIntegrationTest extends AbstractIntegrationTest {

    @ParameterizedTest
    @ValueSource(strings = {"/v3/api-docs", "/v3/api-docs/swagger-config", "/swagger-ui.html", "/swagger-ui/index.html"})
    void isNotFound(String path) throws Exception {
        assertThat(getUrl(null, path).status()).isEqualTo(404);
    }
}
