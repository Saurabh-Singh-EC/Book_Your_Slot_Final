package com.codeWithSrb.bookyourslot.integration;

import com.codeWithSrb.bookyourslot.integration.support.AbstractIntegrationTest;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

/** Admins adding movies, screens and showtimes through the API, and who may do it. */
class AdminCatalogIntegrationTest extends AbstractIntegrationTest {

    private static final String ADMIN = "/api/v1/admin";

    @Autowired private Clock clock;

    @Test
    void onlyAdminsCanUseTheAdminEndpoints() throws Exception {
        String user = registerAndLogin(uniqueEmail());

        call(get(ADMIN + "/screens")).assertStatus(401);
        call(json(post(ADMIN + "/movies"), null, movie(uniqueTitle()))).assertStatus(401);

        call(json(get(ADMIN + "/screens"), user, null)).assertStatus(403);
        call(json(post(ADMIN + "/movies"), user, movie(uniqueTitle()))).assertStatus(403);
        call(json(post(ADMIN + "/screens"), user, screen(uniqueName(), 2, 2))).assertStatus(403);
        call(json(post(ADMIN + "/showtimes"), user, Map.of("movieId", 1, "screenId", 1))).assertStatus(403);
        // Any other method under /admin is for admins only too.
        call(json(put(ADMIN + "/movies"), user, movie(uniqueTitle()))).assertStatus(403);
    }

    @Test
    void scheduledShowCanBeBrowsedAndBookedStraightAway() throws Exception {
        String admin = adminToken();

        JsonNode movie = adminPost(admin, "/movies", movie("Admin Film " + UUID.randomUUID())).assertStatus(201).json().at("/data/movie");
        assertThat(movie.path("durationMinutes").asInt()).isEqualTo(120);
        assertThat(movie.path("language").asText()).isEqualTo("English");

        String screenName = uniqueName();
        JsonNode screen = adminPost(admin, "/screens", screen(screenName, 3, 4)).assertStatus(201).json().at("/data/screen");
        assertThat(screen.path("rows").asInt()).isEqualTo(3);
        assertThat(screen.path("seatsPerRow").asInt()).isEqualTo(4);
        assertThat(screen.path("seatCount").asInt()).isEqualTo(12);

        JsonNode listed = findByName(call(json(get(ADMIN + "/screens"), admin, null)).assertStatus(200).json().at("/data/screens"), screenName);
        assertThat(listed.path("id").asLong()).isEqualTo(screen.path("id").asLong());
        assertThat(listed.path("rows").asInt()).isEqualTo(3);
        assertThat(listed.path("seatsPerRow").asInt()).isEqualTo(4);
        assertThat(listed.path("seatCount").asInt()).isEqualTo(12);

        LocalDateTime start = inTenDays(18);
        JsonNode scheduled = adminPost(admin, "/showtimes", show(movie.path("id").asLong(), screen.path("id").asLong(), start))
                .assertStatus(201).json().at("/data");
        long showtimeId = scheduled.at("/showtime/id").asLong();
        assertThat(LocalDateTime.parse(scheduled.at("/showtime/endTime").asText())).isEqualTo(start.plusMinutes(120));
        assertThat(scheduled.at("/movie/id").asLong()).isEqualTo(movie.path("id").asLong());

        // Users see it without logging in...
        JsonNode showtimes = call(get("/api/v1/movies/" + movie.path("id").asLong())).assertStatus(200).json().at("/data/showtimes");
        assertThat(showtimes).extracting(s -> s.path("id").asLong()).containsExactly(showtimeId);
        JsonNode seatMap = call(get("/api/v1/showtimes/" + showtimeId + "/seats")).assertStatus(200).json().at("/data/seatMap");
        assertThat(seatMap.path("availableSeats").asInt()).isEqualTo(12);

        // ...and can book it.
        long seatId = seatMap.at("/rows/0/seats/0/id").asLong();
        String user = registerAndLogin(uniqueEmail());
        postAs(user, "/book", Map.of("showtimeId", showtimeId, "seatIds", List.of(seatId))).assertStatus(201);
        assertThat(call(get("/api/v1/showtimes/" + showtimeId + "/seats")).json().at("/data/seatMap/availableSeats").asInt()).isEqualTo(11);
    }

    @Test
    void invalidCatalogueRequestsAreRefusedWithAClearReason() throws Exception {
        String admin = adminToken();
        String title = uniqueTitle();
        long movieId = adminPost(admin, "/movies", movie(title)).assertStatus(201).json().at("/data/movie/id").asLong();
        long screenId = adminPost(admin, "/screens", screen(uniqueName(), 2, 2)).assertStatus(201).json().at("/data/screen/id").asLong();
        adminPost(admin, "/showtimes", show(movieId, screenId, inTenDays(10))).assertStatus(201);

        assertThat(adminPost(admin, "/movies", movie(title)).assertStatus(409).text()).contains("already exists");
        Map<String, Object> badMovie = movie(" ");
        badMovie.put("durationMinutes", 0);
        assertThat(adminPost(admin, "/movies", badMovie).assertStatus(400).text()).contains("Title is required", "Duration must be at least 1 minute");
        assertThat(adminPost(admin, "/screens", screen(uniqueName(), 27, 5)).assertStatus(400).text()).contains("at most 26 rows");

        // 10:00 plus a 120-minute movie runs until 12:00, so 11:00 on the same screen overlaps.
        assertThat(adminPost(admin, "/showtimes", show(movieId, screenId, inTenDays(11))).assertStatus(409).text()).contains("overlaps");
        assertThat(adminPost(admin, "/showtimes", show(movieId, screenId, LocalDateTime.now(clock).minusHours(1))).assertStatus(400).text())
                .contains("Start time must be in the future");
        assertThat(adminPost(admin, "/showtimes", show(999_999_999L, screenId, inTenDays(20))).assertStatus(404).text()).isEqualTo("Movie not found.");
        assertThat(adminPost(admin, "/showtimes", show(movieId, 999_999_999L, inTenDays(20))).assertStatus(404).text()).isEqualTo("Screen not found.");
        assertThat(adminPost(admin, "/showtimes", Map.of("movieId", movieId, "screenId", screenId, "startTime", inTenDays(20).toString()))
                .assertStatus(400).text()).contains("Price is required");
    }

    // ---- helpers -----------------------------------------------------------------------------

    private String adminToken() throws Exception {
        String email = uniqueEmail();
        register(email).assertStatus(201);
        makeAdmin(email);
        return login(email, PASSWORD).assertStatus(200).json().at("/data/access_token").asText();
    }

    private ApiResponse adminPost(String token, String path, Object body) throws Exception {
        return call(json(post(ADMIN + path), token, body));
    }

    private MockHttpServletRequestBuilder json(MockHttpServletRequestBuilder request, String token, Object body) throws Exception {
        if (token != null) {
            request.header("Authorization", "Bearer " + token);
        }
        return body == null ? request : request.contentType(MediaType.APPLICATION_JSON).content(objectMapper.writeValueAsString(body));
    }

    private static Map<String, Object> movie(String title) {
        Map<String, Object> movie = new HashMap<>();
        movie.put("title", title);
        movie.put("durationMinutes", 120);
        movie.put("language", "English");
        movie.put("certificate", "UA");
        return movie;
    }

    private static Map<String, Object> screen(String name, int rows, int seatsPerRow) {
        return Map.of("name", name, "rows", rows, "seatsPerRow", seatsPerRow);
    }

    private static Map<String, Object> show(long movieId, long screenId, LocalDateTime start) {
        return Map.of("movieId", movieId, "screenId", screenId, "startTime", start.toString(), "price", "250.00");
    }

    private LocalDateTime inTenDays(int hour) {
        return LocalDateTime.now(clock).plusDays(10).truncatedTo(ChronoUnit.DAYS).withHour(hour);
    }

    private static JsonNode findByName(JsonNode screens, String name) {
        for (JsonNode screen : screens) {
            if (name.equals(screen.path("name").asText())) {
                return screen;
            }
        }
        throw new AssertionError("Screen " + name + " not listed in " + screens);
    }

    private static String uniqueTitle() {
        return "Film " + UUID.randomUUID();
    }

    private static String uniqueName() {
        return "Screen " + UUID.randomUUID().toString().substring(0, 8);
    }
}
