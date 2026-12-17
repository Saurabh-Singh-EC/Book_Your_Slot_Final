package com.tdd.bookyourslot.e2e;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.hasItem;

/** Admins create movies and screens and schedule shows; the rules that protect the catalogue. */
class AdminCatalogE2E extends E2ESupport {

    private long movieId;
    private long screenId;

    @BeforeAll
    void catalogue() {
        movieId = createMovie(unique("E2E Catalogue Movie"), 100);
        screenId = createScreen(3, 4);
    }

    @Test
    void createsAMovie() {
        String title = unique("E2E New Movie");

        asAdmin().body(Map.of("title", title, "durationMinutes", 95, "language", "Hindi"))
                .post("/api/v1/admin/movies").then().statusCode(201)
                .body("data.movie.title", equalTo(title))
                .body("data.movie.durationMinutes", equalTo(95));
    }

    @Test
    void refusesADuplicateMovieTitle() {
        String title = unique("E2E Duplicate Movie");
        createMovie(title, 90);

        asAdmin().body(Map.of("title", title, "durationMinutes", 90))
                .post("/api/v1/admin/movies").then().statusCode(409);
    }

    @Test
    void refusesAnInvalidMovie() {
        asAdmin().body(Map.of("title", unique("E2E Bad Movie"), "durationMinutes", 0))
                .post("/api/v1/admin/movies").then().statusCode(400)
                .body("reason", equalTo("Duration must be at least 1 minute"));
    }

    @Test
    void createsAScreenWithAllItsSeats() {
        String name = unique("E2E New Screen");

        asAdmin().body(Map.of("name", name, "rows", 5, "seatsPerRow", 8))
                .post("/api/v1/admin/screens").then().statusCode(201)
                .body("data.screen.name", equalTo(name))
                .body("data.screen.seatCount", equalTo(40));
    }

    @Test
    void refusesADuplicateScreenAndTooManyRows() {
        String name = unique("E2E Duplicate Screen");
        asAdmin().body(Map.of("name", name, "rows", 1, "seatsPerRow", 1)).post("/api/v1/admin/screens").then().statusCode(201);

        asAdmin().body(Map.of("name", name, "rows", 1, "seatsPerRow", 1)).post("/api/v1/admin/screens").then().statusCode(409);
        asAdmin().body(Map.of("name", unique("E2E Big Screen"), "rows", 27, "seatsPerRow", 1))
                .post("/api/v1/admin/screens").then().statusCode(400);
    }

    @Test
    void listsScreens() {
        asAdmin().get("/api/v1/admin/screens").then().statusCode(200)
                .body("data.screens.id", hasItem((int) screenId));
    }

    @Test
    void schedulesAShowThatEndsAfterTheMovie() {
        LocalDateTime start = daysAhead(3, 10);

        long id = schedule(movieId, screenId, start, "250.00");

        String endTime = asAdmin().get("/api/v1/admin/showtimes").then().statusCode(200)
                .extract().path("data.showtimes.find { it.id == " + id + " }.endTime");
        assertThat(LocalDateTime.parse(endTime)).isEqualTo(start.plusMinutes(100));
    }

    @Test
    void refusesAnOverlappingShowOnTheSameScreen() {
        LocalDateTime start = daysAhead(4, 10);
        schedule(movieId, screenId, start, "200.00");

        scheduleResponse(movieId, screenId, start.plusMinutes(30), "200.00").then().statusCode(409);
    }

    @Test
    void refusesAShowInThePast() {
        scheduleResponse(movieId, screenId, serverNow().minusHours(1), "200.00").then().statusCode(400);
    }
}
