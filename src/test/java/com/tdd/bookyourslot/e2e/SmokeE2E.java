package com.tdd.bookyourslot.e2e;

import io.restassured.path.json.JsonPath;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.equalTo;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

/**
 * A quick check that a deployment works, run after each deploy: {@code ./mvnw verify -Pe2e -Dgroups=smoke}.
 * Read-only, so it never leaves data behind: it creates no users, movies or bookings, and does not register the
 * admin account if it is missing (it fails instead).
 */
@Tag("smoke")
class SmokeE2E extends E2ESupport {

    @ParameterizedTest
    @ValueSource(strings = {"/actuator/health/liveness", "/actuator/health/readiness"})
    void isUp(String path) {
        anonymous().get(path).then().statusCode(200).body("status", equalTo("UP"));
    }

    @Test
    void theAdminCanLogInAndSeeTheirProfile() {
        JsonPath login = loginResponse(ADMIN_EMAIL, ADMIN_PASSWORD).then().statusCode(200).extract().jsonPath();
        assertThat(login.getString("user.roleName")).isEqualTo("ADMIN");

        as(login.getString("access_token")).get("/api/v1/users/me").then().statusCode(200)
                .body("email", equalTo(ADMIN_EMAIL));
    }

    @Test
    void protectedRoutesNeedAToken() {
        anonymous().get("/api/v1/bookings").then().statusCode(401);
    }

    @Test
    void listsMoviesWithTheirShowsAndSeatMaps() {
        List<Map<String, Object>> movies = anonymous().get("/api/v1/movies").then().statusCode(200)
                .extract().jsonPath().getList("content");
        assumeFalse(movies.isEmpty(), "No movie has upcoming shows here: nothing more to check.");

        long movieId = ((Number) movies.getFirst().get("id")).longValue();
        JsonPath movie = anonymous().get("/api/v1/movies/{id}", movieId).then().statusCode(200).extract().jsonPath();
        assertThat(movie.getLong("movie.id")).isEqualTo(movieId);

        List<Long> showtimes = longs(movie.getList("showtimes.id"));
        assertThat(showtimes).isNotEmpty();
        assertThat(seatMap(showtimes.getFirst()).getInt("totalSeats")).isPositive();
    }
}
