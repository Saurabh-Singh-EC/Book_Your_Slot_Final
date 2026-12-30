package com.srb.kinobula.e2e;

import io.restassured.path.json.JsonPath;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.equalTo;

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
        assertThat(allPages(E2ESupport::anonymous, "/api/v1/movies")).extracting(movie -> ((Number) movie.get("id")).longValue())
                .contains(movieId);
    }

    @Test
    void doesNotListAMovieWithoutShows() {
        long withoutShows = createMovie();

        assertThat(allPages(E2ESupport::anonymous, "/api/v1/movies")).extracting(movie -> ((Number) movie.get("id")).longValue())
                .doesNotContain(withoutShows);
    }

    @Test
    void listsAMovieNotShownYetAsUpcomingWithItsOpeningDay() {
        long opening = createMovie();
        schedule(opening, screenId, daysAhead(4, 18), "180.00");

        Map<String, Object> listed = allPages(E2ESupport::anonymous, "/api/v1/movies/upcoming").stream()
                .filter(upcoming -> ((Number) ((Map<?, ?>) upcoming.get("movie")).get("id")).longValue() == opening)
                .findFirst().orElseThrow();
        assertThat(listed.get("opensOn")).isEqualTo(daysAhead(4, 18).toLocalDate().toString());
    }

    @Test
    void listsTheProgrammeOfADay() {
        JsonPath programme = anonymous().queryParam("date", daysAhead(2, 18).toLocalDate().toString())
                .get("/api/v1/showtimes").then().statusCode(200).extract().jsonPath();

        assertThat(longs(programme.getList("find { it.movie.id == " + movieId + " }.showtimes.id")))
                .containsExactly(showtimeId);
    }

    @Test
    void showsAMovieWithItsShows() {
        JsonPath body = anonymous().get("/api/v1/movies/{id}", movieId).then().statusCode(200).extract().jsonPath();

        assertThat(body.getLong("movie.id")).isEqualTo(movieId);
        assertThat(longs(body.getList("showtimes.id"))).contains(showtimeId);
        assertThat(body.getDouble("showtimes.find { it.id == " + showtimeId + " }.price")).isEqualTo(180.0);
    }

    @Test
    void showsTheSeatMapOfANewShow() {
        JsonPath seatMap = seatMap(showtimeId);

        assertThat(seatMap.getInt("totalSeats")).isEqualTo(10);
        assertThat(seatMap.getBoolean("bookable")).isTrue();
        assertThat(seatMap.getList("rows.row")).containsExactly("A", "B");
        assertThat(seatMap.getList("rows.seats.flatten().label")).contains("A1", "B5");
    }

    @Test
    void theSeatMapShowsBookedSeats() {
        long show = schedule(movieId, screenId, daysAhead(3, 18), "180.00");
        List<Long> seats = seatIds(show).subList(0, 2);

        bookOk(newUser(), show, seats);

        JsonPath seatMap = seatMap(show);
        assertThat(seatMap.getInt("availableSeats")).isEqualTo(8);
        assertThat(seatMap.getList("rows.seats.flatten().findAll { it.status == 'BOOKED' }.id"))
                .hasSize(2);
    }

    @Test
    void anUnknownMovieOrShowIs404() {
        anonymous().get("/api/v1/movies/{id}", Long.MAX_VALUE).then().statusCode(404)
                .body("detail", equalTo("Movie not found."));
        anonymous().get("/api/v1/showtimes/{id}/seats", Long.MAX_VALUE).then().statusCode(404)
                .body("detail", equalTo("Showtime not found."));
    }
}
