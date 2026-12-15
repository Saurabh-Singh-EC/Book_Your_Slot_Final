package com.codeWithSrb.bookyourslot.integration;

import com.codeWithSrb.bookyourslot.dto.CreateMovieRequestDTO;
import com.codeWithSrb.bookyourslot.dto.CreateScreenRequestDTO;
import com.codeWithSrb.bookyourslot.dto.CreateShowtimeRequestDTO;
import com.codeWithSrb.bookyourslot.integration.support.AbstractIntegrationTest;
import com.codeWithSrb.bookyourslot.model.Movie;
import com.codeWithSrb.bookyourslot.model.Screen;
import com.codeWithSrb.bookyourslot.model.Showtime;
import com.codeWithSrb.bookyourslot.repository.MovieRepository;
import com.codeWithSrb.bookyourslot.repository.ShowtimeRepository;
import com.codeWithSrb.bookyourslot.service.MovieService;
import com.codeWithSrb.bookyourslot.service.ScreenService;
import com.codeWithSrb.bookyourslot.service.ShowtimeService;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/** The public browsing endpoints over HTTP, against the real database. No token is sent unless stated. */
class BrowseIntegrationTest extends AbstractIntegrationTest {

    private static final String MOVIES = "/api/v1/movies";

    @Autowired private MovieService movieService;
    @Autowired private ScreenService screenService;
    @Autowired private ShowtimeService showtimeService;
    @Autowired private MovieRepository movieRepository;
    @Autowired private ShowtimeRepository showtimeRepository;
    @Autowired private Clock clock;

    private Screen screen;

    @BeforeEach
    void setUp() {
        screen = screenService.createScreen(CreateScreenRequestDTO.builder()
                .name("Browse screen " + UUID.randomUUID()).rows(3).seatsPerRow(4).build());
    }

    @Test
    void nowShowingListsOnlyActiveMoviesWithAShowStillToCome() throws Exception {
        Movie upcoming = newMovie();
        schedule(upcoming, tomorrowAt(10));
        Movie onlyPastShows = newMovie();
        pastShowtime(onlyPastShows);
        Movie noShows = newMovie();
        Movie inactive = newMovie();
        schedule(inactive, tomorrowAt(14));
        deactivate(inactive);

        ApiResponse response = getPublic(MOVIES).assertStatus(200);

        List<Long> ids = ids(response.json().at("/data/movies"));
        assertThat(ids).contains(upcoming.getId())
                .doesNotContain(onlyPastShows.getId(), noShows.getId(), inactive.getId());
        JsonNode listed = find(response.json().at("/data/movies"), upcoming.getId());
        assertThat(listed.path("title").asText()).isEqualTo(upcoming.getTitle());
        assertThat(listed.path("durationMinutes").asInt()).isEqualTo(120);
    }

    @Test
    void movieDetailsShowUpcomingShowtimesEarliestFirst() throws Exception {
        Movie movie = newMovie();
        Showtime later = schedule(movie, tomorrowAt(18));
        Showtime earlier = schedule(movie, tomorrowAt(10));
        pastShowtime(movie);

        ApiResponse response = getPublic(MOVIES + "/" + movie.getId()).assertStatus(200);

        assertThat(response.json().at("/data/movie/title").asText()).isEqualTo(movie.getTitle());
        JsonNode showtimes = response.json().at("/data/showtimes");
        assertThat(ids(showtimes)).containsExactly(earlier.getId(), later.getId());
        assertThat(showtimes.get(0).path("screenName").asText()).isEqualTo(screen.getName());
        assertThat(LocalDateTime.parse(showtimes.get(0).path("startTime").asText())).isEqualTo(tomorrowAt(10));
        assertThat(showtimes.get(0).path("price").decimalValue()).isEqualByComparingTo("200");
    }

    @Test
    void movieDetailsOfUnknownOrInactiveMovieIsNotFound() throws Exception {
        Movie inactive = newMovie();
        deactivate(inactive);

        assertThat(getPublic(MOVIES + "/" + inactive.getId()).assertStatus(404).text()).isEqualTo("Movie not found.");
        getPublic(MOVIES + "/999999999").assertStatus(404);
        getPublic(MOVIES + "/not-a-number").assertStatus(400);
    }

    @Test
    void seatMapShowsEverySeatByRow() throws Exception {
        Showtime showtime = schedule(newMovie(), tomorrowAt(10));

        JsonNode map = getPublic("/api/v1/showtimes/" + showtime.getId() + "/seats").assertStatus(200)
                .json().at("/data/seatMap");

        assertThat(map.path("showtimeId").asLong()).isEqualTo(showtime.getId());
        assertThat(map.path("screenName").asText()).isEqualTo(screen.getName());
        assertThat(map.path("bookable").asBoolean()).isTrue();
        assertThat(map.path("totalSeats").asInt()).isEqualTo(12);
        assertThat(map.path("availableSeats").asInt()).isEqualTo(12);
        JsonNode rows = map.path("rows");
        assertThat(rows).hasSize(3);
        assertThat(rows.get(0).path("row").asText()).isEqualTo("A");
        assertThat(rows.get(2).path("row").asText()).isEqualTo("C");
        JsonNode lastSeat = rows.get(2).path("seats").get(3);
        assertThat(lastSeat.path("label").asText()).isEqualTo("C4");
        assertThat(lastSeat.path("status").asText()).isEqualTo("AVAILABLE");
        assertThat(lastSeat.path("id").asLong()).isPositive();
    }

    @Test
    void seatMapOfAStartedShowIsNotBookable() throws Exception {
        Showtime past = pastShowtime(newMovie());

        JsonNode map = getPublic("/api/v1/showtimes/" + past.getId() + "/seats").assertStatus(200).json().at("/data/seatMap");

        assertThat(map.path("bookable").asBoolean()).isFalse();
    }

    @Test
    void seatMapOfUnknownShowtimeOrInactiveMovieIsNotFound() throws Exception {
        Movie movie = newMovie();
        Showtime showtime = schedule(movie, tomorrowAt(10));
        deactivate(movie);

        getPublic("/api/v1/showtimes/" + showtime.getId() + "/seats").assertStatus(404);
        assertThat(getPublic("/api/v1/showtimes/999999999/seats").assertStatus(404).text()).isEqualTo("Showtime not found.");
    }

    @Test
    void browsingWorksForLoggedInUsersToo() throws Exception {
        String token = registerAndLogin(uniqueEmail());

        call(get(MOVIES).header("Authorization", "Bearer " + token)).assertStatus(200);
    }

    @Test
    void onlyGetIsPublicOnBrowsingPaths() throws Exception {
        // No admin endpoints exist yet: without a token, other methods must be refused before reaching MVC.
        call(post(MOVIES).contentType(MediaType.APPLICATION_JSON).content("{}")).assertStatus(401);
        call(get("/api/v1/showtimes/1")).assertStatus(401);
        // Booking routes are unchanged.
        getAs(null, "").assertStatus(401);
    }

    // ---- helpers ------------------------------------------------------------------------------

    private ApiResponse getPublic(String path) throws Exception {
        return call(get(path));
    }

    private Movie newMovie() {
        return movieService.createMovie(CreateMovieRequestDTO.builder()
                .title("Browse movie " + UUID.randomUUID()).durationMinutes(120).language("English").build());
    }

    private Showtime schedule(Movie movie, LocalDateTime start) {
        return showtimeService.scheduleShowtime(CreateShowtimeRequestDTO.builder()
                .movieId(movie.getId()).screenId(screen.getId()).startTime(start).price(new BigDecimal("200.00")).build());
    }

    /** A show that started an hour ago. Saved directly: the service only schedules future shows. */
    private Showtime pastShowtime(Movie movie) {
        LocalDateTime start = LocalDateTime.now(clock).minusHours(1).truncatedTo(ChronoUnit.SECONDS);
        return showtimeRepository.save(new Showtime(movie, screen, start, start.plusMinutes(120), new BigDecimal("200.00")));
    }

    private void deactivate(Movie movie) {
        Movie stored = movieRepository.findById(movie.getId()).orElseThrow();
        stored.setActive(false);
        movieRepository.save(stored);
    }

    private LocalDateTime tomorrowAt(int hour) {
        return LocalDateTime.now(clock).plusDays(1).truncatedTo(ChronoUnit.DAYS).withHour(hour);
    }

    private static List<Long> ids(JsonNode array) {
        List<Long> ids = new ArrayList<>();
        array.forEach(node -> ids.add(node.path("id").asLong()));
        return ids;
    }

    private static JsonNode find(JsonNode array, Long id) {
        for (JsonNode node : array) {
            if (node.path("id").asLong() == id) return node;
        }
        throw new AssertionError("No element with id " + id + " in " + array);
    }
}
