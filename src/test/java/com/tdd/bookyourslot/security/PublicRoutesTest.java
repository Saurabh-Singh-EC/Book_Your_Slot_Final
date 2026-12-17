package com.tdd.bookyourslot.security;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.mock.web.MockHttpServletRequest;

import static org.assertj.core.api.Assertions.assertThat;

class PublicRoutesTest {

    @ParameterizedTest(name = "{0} {1} -> public: {2}")
    @CsvSource({
            // Account routes: any method, unchanged
            "POST, /api/v1/booking/register,              true",
            "POST, /api/v1/booking/login,                 true",
            "POST, /api/v1/booking/refresh-token,         true",
            "GET,  /api/v1/booking/refresh-token,         false",
            "POST, /api/v1/booking/reset-password,        true",
            "GET,  /api/v1/booking/verify/password/abc,   true",
            "POST, /api/v1/booking/reset-password/key,    true",
            // Browsing: GET only, one level deep
            "GET,  /api/v1/movies,                        true",
            "GET,  /api/v1/movies/5,                      true",
            "GET,  /api/v1/showtimes/5/seats,             true",
            "POST, /api/v1/movies,                        false",
            "PUT,  /api/v1/movies/5,                      false",
            "GET,  /api/v1/movies/5/admin,                false",
            "GET,  /api/v1/showtimes/5,                   false",
            // Booking stays protected
            "GET,  /api/v1/booking,                       false",
            "POST, /api/v1/booking/book,                  false",
            "POST, /api/v1/booking/cancel,                false",
            "GET,  /api/v1/booking/user/profile,          false",
            // Health checks: GET only; other actuator endpoints stay protected
            "GET,  /actuator/health,                      true",
            "GET,  /actuator/health/liveness,             true",
            "GET,  /actuator/health/readiness,            true",
            "POST, /actuator/health,                      false",
            "GET,  /actuator,                             false",
            "GET,  /actuator/env,                         false",
            "GET,  /actuator/health/db/details,           false",
    })
    void matchesOnlyTheIntendedRoutes(String method, String path, boolean expected) {
        assertThat(PublicRoutes.matches(new MockHttpServletRequest(method, path))).isEqualTo(expected);
    }
}
