package com.tdd.bookyourslot.e2e;

import io.restassured.path.json.JsonPath;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;

/** What anyone can see without logging in: movies showing, their shows and live seat maps. */
class BrowseE2E extends E2ESupport {

    private long movieId;
    private long screenId;
    private long showtimeId;

    @BeforeAll
    void catalogue() {
        movieId = createMovie();
        screenId = createScreen(2, 5);
        showtimeId = schedule(movieId, screenId, daysAhead(2, 18), "180.00");
    }

    @Test
    void listsAMovieThatHasAnUpcomingShow() {
        anonymous().get("/api/v1/movies").then().statusCode(200)
                .body("data.movies.id", hasItem((int) movieId));
    }

    @Test
    void doesNotListAMovieWithoutShows() {
        long withoutShows = createMovie();

        anonymous().get("/api/v1/movies").then().statusCode(200)
                .body("data.movies.id", not(hasItem((int) withoutShows)));
    }

    @Test
    void showsAMovieWithItsShows() {
        JsonPath body = anonymous().get("/api/v1/movies/{id}", movieId).then().statusCode(200).extract().jsonPath();

        assertThat(body.getLong("data.movie.id")).isEqualTo(movieId);
        assertThat(longs(body.getList("data.showtimes.id"))).contains(showtimeId);
        assertThat(body.getDouble("data.showtimes.find { it.id == " + showtimeId + " }.price")).isEqualTo(180.0);
    }

    @Test
    void showsTheSeatMapOfANewShow() {
        JsonPath seatMap = seatMap(showtimeId);

        assertThat(seatMap.getInt("data.seatMap.totalSeats")).isEqualTo(10);
        assertThat(seatMap.getBoolean("data.seatMap.bookable")).isTrue();
        assertThat(seatMap.getList("data.seatMap.rows.row")).containsExactly("A", "B");
        assertThat(seatMap.getList("data.seatMap.rows.seats.flatten().label")).contains("A1", "B5");
    }

    @Test
    void theSeatMapShowsBookedSeats() {
        long show = schedule(movieId, screenId, daysAhead(3, 18), "180.00");
        List<Long> seats = seatIds(show).subList(0, 2);

        bookOk(newUser(), show, seats);

        JsonPath seatMap = seatMap(show);
        assertThat(seatMap.getInt("data.seatMap.availableSeats")).isEqualTo(8);
        assertThat(seatMap.getList("data.seatMap.rows.seats.flatten().findAll { it.status == 'BOOKED' }.id"))
                .hasSize(2);
    }

    @Test
    void anUnknownMovieOrShowIs404() {
        anonymous().get("/api/v1/movies/{id}", Long.MAX_VALUE).then().statusCode(404)
                .body("reason", equalTo("Movie not found."));
        anonymous().get("/api/v1/showtimes/{id}/seats", Long.MAX_VALUE).then().statusCode(404)
                .body("reason", equalTo("Showtime not found."));
    }
}
