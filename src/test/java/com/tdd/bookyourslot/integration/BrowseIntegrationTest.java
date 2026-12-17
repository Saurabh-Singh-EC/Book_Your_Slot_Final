package com.tdd.bookyourslot.integration;

import com.tdd.bookyourslot.dto.catalog.CreateMovieRequestDTO;
import com.tdd.bookyourslot.dto.catalog.CreateScreenRequestDTO;
import com.tdd.bookyourslot.dto.catalog.CreateShowtimeRequestDTO;
import com.tdd.bookyourslot.dto.catalog.MovieResponseDTO;
import com.tdd.bookyourslot.dto.catalog.ScreenResponseDTO;
import com.tdd.bookyourslot.dto.catalog.ShowtimeResponseDTO;
import com.tdd.bookyourslot.integration.support.AbstractIntegrationTest;
import com.tdd.bookyourslot.model.Movie;
import com.tdd.bookyourslot.model.Showtime;
import com.tdd.bookyourslot.repository.MovieRepository;
import com.tdd.bookyourslot.repository.ScreenRepository;
import com.tdd.bookyourslot.repository.ShowtimeRepository;
import com.tdd.bookyourslot.service.MovieService;
import com.tdd.bookyourslot.service.ScreenService;
import com.tdd.bookyourslot.service.ShowtimeService;
import tools.jackson.databind.JsonNode;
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
    @Autowired private ScreenRepository screenRepository;
    @Autowired private ShowtimeRepository showtimeRepository;
    @Autowired private Clock clock;

    private ScreenResponseDTO screen;

    @BeforeEach
    void setUp() {
        screen = screenService.createScreen(CreateScreenRequestDTO.builder()
                .name("Browse screen " + UUID.randomUUID()).rows(3).seatsPerRow(4).build());
    }

    @Test
    void nowShowingListsOnlyActiveMoviesWithAShowStillToCome() throws Exception {
        MovieResponseDTO upcoming = newMovie();
        schedule(upcoming, tomorrowAt(10));
        MovieResponseDTO onlyPastShows = newMovie();
        pastShowtime(onlyPastShows);
        MovieResponseDTO noShows = newMovie();
        MovieResponseDTO inactive = newMovie();
        schedule(inactive, tomorrowAt(14));
        deactivate(inactive);

        ApiResponse response = getPublic(MOVIES).assertStatus(200);

        List<Long> ids = ids(response.json().at("/data/movies"));
        assertThat(ids).contains(upcoming.id())
                .doesNotContain(onlyPastShows.id(), noShows.id(), inactive.id());
        JsonNode listed = find(response.json().at("/data/movies"), upcoming.id());
        assertThat(listed.path("title").asString()).isEqualTo(upcoming.title());
        assertThat(listed.path("durationMinutes").asInt()).isEqualTo(120);
    }

    @Test
    void movieDetailsShowUpcomingShowtimesEarliestFirst() throws Exception {
        MovieResponseDTO movie = newMovie();
        ShowtimeResponseDTO later = schedule(movie, tomorrowAt(18));
        ShowtimeResponseDTO earlier = schedule(movie, tomorrowAt(10));
        pastShowtime(movie);

        ApiResponse response = getPublic(MOVIES + "/" + movie.id()).assertStatus(200);

        assertThat(response.json().at("/data/movie/title").asString()).isEqualTo(movie.title());
        JsonNode showtimes = response.json().at("/data/showtimes");
        assertThat(ids(showtimes)).containsExactly(earlier.id(), later.id());
        assertThat(showtimes.get(0).path("screenName").asString()).isEqualTo(screen.name());
        assertThat(LocalDateTime.parse(showtimes.get(0).path("startTime").asString())).isEqualTo(tomorrowAt(10));
        assertThat(showtimes.get(0).path("price").decimalValue()).isEqualByComparingTo("200");
    }

    @Test
    void movieDetailsOfUnknownOrInactiveMovieIsNotFound() throws Exception {
        MovieResponseDTO inactive = newMovie();
        deactivate(inactive);

        assertThat(getPublic(MOVIES + "/" + inactive.id()).assertStatus(404).text()).isEqualTo("Movie not found.");
        getPublic(MOVIES + "/999999999").assertStatus(404);
        getPublic(MOVIES + "/not-a-number").assertStatus(400);
    }

    @Test
    void seatMapShowsEverySeatByRow() throws Exception {
        ShowtimeResponseDTO showtime = schedule(newMovie(), tomorrowAt(10));

        JsonNode map = getPublic("/api/v1/showtimes/" + showtime.id() + "/seats").assertStatus(200)
                .json().at("/data/seatMap");

        assertThat(map.path("showtimeId").asLong()).isEqualTo(showtime.id());
        assertThat(map.path("screenName").asString()).isEqualTo(screen.name());
        assertThat(map.path("bookable").asBoolean()).isTrue();
        assertThat(map.path("totalSeats").asInt()).isEqualTo(12);
        assertThat(map.path("availableSeats").asInt()).isEqualTo(12);
        JsonNode rows = map.path("rows");
        assertThat(rows).hasSize(3);
        assertThat(rows.get(0).path("row").asString()).isEqualTo("A");
        assertThat(rows.get(2).path("row").asString()).isEqualTo("C");
        JsonNode lastSeat = rows.get(2).path("seats").get(3);
        assertThat(lastSeat.path("label").asString()).isEqualTo("C4");
        assertThat(lastSeat.path("status").asString()).isEqualTo("AVAILABLE");
        assertThat(lastSeat.path("id").asLong()).isPositive();
    }

    @Test
    void seatMapOfAStartedShowIsNotBookable() throws Exception {
        ShowtimeResponseDTO past = pastShowtime(newMovie());

        JsonNode map = getPublic("/api/v1/showtimes/" + past.id() + "/seats").assertStatus(200).json().at("/data/seatMap");

        assertThat(map.path("bookable").asBoolean()).isFalse();
    }

    @Test
    void seatMapOfUnknownShowtimeOrInactiveMovieIsNotFound() throws Exception {
        MovieResponseDTO movie = newMovie();
        ShowtimeResponseDTO showtime = schedule(movie, tomorrowAt(10));
        deactivate(movie);

        getPublic("/api/v1/showtimes/" + showtime.id() + "/seats").assertStatus(404);
        assertThat(getPublic("/api/v1/showtimes/999999999/seats").assertStatus(404).text()).isEqualTo("Showtime not found.");
    }

    @Test
    void browsingWorksForLoggedInUsersToo() throws Exception {
        String token = registerAndLogin(uniqueEmail());

        getUrl(token, MOVIES).assertStatus(200);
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

    private MovieResponseDTO newMovie() {
        return movieService.createMovie(CreateMovieRequestDTO.builder()
                .title("Browse movie " + UUID.randomUUID()).durationMinutes(120).language("English").build());
    }

    private ShowtimeResponseDTO schedule(MovieResponseDTO movie, LocalDateTime start) {
        return showtimeService.scheduleShowtime(CreateShowtimeRequestDTO.builder()
                .movieId(movie.id()).screenId(screen.id()).startTime(start).price(new BigDecimal("200.00")).build()).showtime();
    }

    /** A show that started an hour ago. Saved directly: the service only schedules future shows. */
    private ShowtimeResponseDTO pastShowtime(MovieResponseDTO movie) {
        LocalDateTime start = LocalDateTime.now(clock).minusHours(1).truncatedTo(ChronoUnit.SECONDS);
        Showtime past = showtimeRepository.save(new Showtime(movieRepository.findById(movie.id()).orElseThrow(),
                screenRepository.findById(screen.id()).orElseThrow(), start, start.plusMinutes(120), new BigDecimal("200.00")));
        return ShowtimeResponseDTO.from(past);
    }

    private void deactivate(MovieResponseDTO movie) {
        Movie stored = movieRepository.findById(movie.id()).orElseThrow();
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
