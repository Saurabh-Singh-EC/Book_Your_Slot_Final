package com.srb.kinobula.security;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.mock.web.MockHttpServletRequest;

import static org.assertj.core.api.Assertions.assertThat;

class PublicRoutesTest {

    @ParameterizedTest(name = "{0} {1} -> public: {2}")
    @CsvSource({
            "POST, /api/v1/auth/register,                 true",
            "POST, /api/v1/auth/login,                    true",
            "POST, /api/v1/auth/refresh-token,            true",
            "GET,  /api/v1/auth/refresh-token,            false",
            "POST, /api/v1/auth/password-reset,           true",
            "GET,  /api/v1/auth/password-reset/abc,       true",
            "POST, /api/v1/auth/password-reset/abc,       false",
            "GET,  /api/v1/auth/password-reset/abc/x,     false",
            "POST, /api/v1/auth/password-reset/confirm,   true",
            "POST, /api/v1/auth/email-verification/confirm, true",
            "GET,  /api/v1/auth/email-verification/confirm, false",
            "POST, /api/v1/auth/email-verification/resend,  true",
            "POST, /api/v1/auth/email-verification/abc,     false",
            "GET,  /api/v1/auth/other,                    false",
            "GET,  /api/v1/movies,                        true",
            "GET,  /api/v1/movies/5,                      true",
            "GET,  /api/v1/movies/upcoming,               true",
            "GET,  /api/v1/showtimes,                     true",
            "GET,  /api/v1/showtimes/5/seats,             true",
            "POST, /api/v1/showtimes,                     false",
            "POST, /api/v1/movies,                        false",
            "PUT,  /api/v1/movies/5,                      false",
            "GET,  /api/v1/movies/5/admin,                false",
            "GET,  /api/v1/showtimes/5,                   false",
            "GET,  /api/v1/bookings,                      false",
            "POST, /api/v1/bookings,                      false",
            "POST, /api/v1/bookings/5/cancel,             false",
            "GET,  /api/v1/users/me,                      false",
            "PUT,  /api/v1/users/me,                      false",
            "POST, /api/v1/users/me/password,             false",
            "GET,  /actuator/health,                      true",
            "GET,  /actuator/health/liveness,             true",
            "GET,  /actuator/health/readiness,            true",
            "POST, /actuator/health,                      false",
            "GET,  /actuator,                             false",
            "GET,  /actuator/env,                         false",
            "GET,  /actuator/health/db/details,           false",
            "GET,  /v3/api-docs,                          true",
            "GET,  /v3/api-docs/swagger-config,           true",
            "GET,  /swagger-ui.html,                      true",
            "GET,  /swagger-ui/index.html,                true",
            "POST, /v3/api-docs,                          false",
            "GET,  /v3/api-docs/a/b,                      false",
    })
    void matchesOnlyTheIntendedRoutes(String method, String path, boolean expected) {
        assertThat(PublicRoutes.matches(new MockHttpServletRequest(method, path))).isEqualTo(expected);
    }

    @ParameterizedTest(name = "{0} {1} -> public: {2}")
    @CsvSource({
            "GET,  /api/v1/movies/{movieId},                true",
            "GET,  /api/v1/showtimes/{showtimeId}/seats,    true",
            "GET,  /api/v1/auth/password-reset/{key},       true",
            "POST, /api/v1/bookings/{bookingId}/cancel,     false",
    })
    void matchesDocumentedPathsWithPlaceholders(String method, String path, boolean expected) {
        assertThat(PublicRoutes.matches(method, path)).isEqualTo(expected);
    }
}
