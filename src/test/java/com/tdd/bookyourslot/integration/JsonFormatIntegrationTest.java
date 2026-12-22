package com.tdd.bookyourslot.integration;

import com.tdd.bookyourslot.integration.support.AbstractIntegrationTest;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Pins the JSON the API produces, so a library upgrade cannot change it unnoticed. Written after the move to
 * Jackson 3 (Spring Boot 4), whose new defaults changed these exact behaviours until
 * {@code spring.jackson.use-jackson2-defaults} restored them.
 */
class JsonFormatIntegrationTest extends AbstractIntegrationTest {

    @Test
    void httpStatusIsTheStatusName() throws Exception {
        ApiResponse ok = getUrl(null, "/api/v1/movies").assertStatus(200);

        assertThat(ok.json().get("httpStatus").asString()).isEqualTo("OK");
    }

    @Test
    void errorsWrittenBySecurityUseTheSameFormat() throws Exception {
        // Written by ErrorResponseWriter (outside Spring MVC), not by the controllers' exception handler.
        ApiResponse unauthorized = getUrl(null, "/api/v1/bookings").assertStatus(401);

        assertThat(unauthorized.json().get("httpStatus").asString()).isEqualTo("UNAUTHORIZED");
        assertThat(unauthorized.json().get("statusCode").asInt()).isEqualTo(401);
    }

    @Test
    void aMissingNumberFieldGetsTheValidationMessage() throws Exception {
        String admin = registerAdminAndLogin();

        ApiResponse missing = postUrl(admin, "/api/v1/admin/movies", Map.of("title", "No duration " + uniqueEmail()))
                .assertStatus(400);

        assertThat(missing.text()).isEqualTo("Duration must be at least 1 minute");
    }

    @Test
    void aNullNumberFieldGetsTheValidationMessage() throws Exception {
        String admin = registerAdminAndLogin();
        Map<String, Object> body = new HashMap<>();
        body.put("title", "Null duration " + uniqueEmail());
        body.put("durationMinutes", null);

        ApiResponse nullValue = postUrl(admin, "/api/v1/admin/movies", body).assertStatus(400);

        assertThat(nullValue.text()).isEqualTo("Duration must be at least 1 minute");
    }
}
