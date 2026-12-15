package com.codeWithSrb.bookyourslot.bootstrap;

import com.codeWithSrb.bookyourslot.dto.CreateMovieRequestDTO;
import com.codeWithSrb.bookyourslot.dto.CreateScreenRequestDTO;
import com.codeWithSrb.bookyourslot.dto.CreateShowtimeRequestDTO;
import com.codeWithSrb.bookyourslot.exception.ApiException;
import com.codeWithSrb.bookyourslot.model.Movie;
import com.codeWithSrb.bookyourslot.model.Screen;
import com.codeWithSrb.bookyourslot.repository.MovieRepository;
import com.codeWithSrb.bookyourslot.repository.ScreenRepository;
import com.codeWithSrb.bookyourslot.repository.ShowtimeRepository;
import com.codeWithSrb.bookyourslot.service.MovieService;
import com.codeWithSrb.bookyourslot.service.ScreenService;
import com.codeWithSrb.bookyourslot.service.ShowtimeService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;

/**
 * Loads sample screens, movies and showtimes in the dev profile, until admin endpoints exist.
 *
 * <p>Safe to run on every startup: it only adds what is missing, and tops up showtimes so there are
 * always shows for today and the next {@value #DAYS_AHEAD} days. It goes through the normal services,
 * so the same business rules apply as for admin-created data. Delete this class once admins manage
 * the catalogue through the API.
 */
@Component
@Profile("dev")
@Slf4j
public class SampleDataLoader implements ApplicationRunner {

    private static final int DAYS_AHEAD = 2;
    private static final int EVENING_FROM_HOUR = 18;
    private static final BigDecimal DAY_PRICE = new BigDecimal("200.00");
    private static final BigDecimal EVENING_PRICE = new BigDecimal("300.00");

    private record ScreenSpec(String name, int rows, int seatsPerRow, List<LocalTime> showTimes) {}

    private static final List<ScreenSpec> SCREENS = List.of(
            new ScreenSpec("Screen 1", 5, 8, List.of(LocalTime.of(10, 0), LocalTime.of(14, 0), LocalTime.of(18, 0), LocalTime.of(21, 30))),
            new ScreenSpec("Screen 2", 4, 6, List.of(LocalTime.of(10, 30), LocalTime.of(14, 30), LocalTime.of(18, 30), LocalTime.of(22, 0)))
    );

    // Fictional titles. Every duration fits in the shortest gap between shows (3h30).
    private static final List<CreateMovieRequestDTO> MOVIES = List.of(
            CreateMovieRequestDTO.builder().title("Orbit of Echoes").durationMinutes(148).language("English").certificate("UA")
                    .description("A rescue crew follows a distress signal that seems to come from their own ship.").build(),
            CreateMovieRequestDTO.builder().title("The Lantern Keeper").durationMinutes(118).language("English").certificate("U")
                    .description("A retired lighthouse keeper takes in a runaway on the night of the worst storm in decades.").build(),
            CreateMovieRequestDTO.builder().title("Monsoon Heist").durationMinutes(135).language("Hindi").certificate("UA")
                    .description("Four strangers plan a bank job timed to the first heavy rain of the season.").build(),
            CreateMovieRequestDTO.builder().title("Kite Season").durationMinutes(110).language("Hindi").certificate("U")
                    .description("Two rival families compete in a neighbourhood kite festival.").build()
    );

    private final MovieService movieService;
    private final ScreenService screenService;
    private final ShowtimeService showtimeService;
    private final MovieRepository movieRepository;
    private final ScreenRepository screenRepository;
    private final ShowtimeRepository showtimeRepository;
    private final Clock clock;

    public SampleDataLoader(MovieService movieService,
                            ScreenService screenService,
                            ShowtimeService showtimeService,
                            MovieRepository movieRepository,
                            ScreenRepository screenRepository,
                            ShowtimeRepository showtimeRepository,
                            Clock clock) {
        this.movieService = movieService;
        this.screenService = screenService;
        this.showtimeService = showtimeService;
        this.movieRepository = movieRepository;
        this.screenRepository = screenRepository;
        this.showtimeRepository = showtimeRepository;
        this.clock = clock;
    }

    @Override
    public void run(ApplicationArguments args) {
        List<Movie> movies = MOVIES.stream().map(this::findOrCreateMovie).toList();
        int created = 0;
        for (int screenIndex = 0; screenIndex < SCREENS.size(); screenIndex++) {
            ScreenSpec spec = SCREENS.get(screenIndex);
            Screen screen = findOrCreateScreen(spec);
            created += topUpShowtimes(screen, spec.showTimes(), movies, screenIndex);
        }
        log.info("Sample data ready: {} movies, {} screens, {} new showtimes", movies.size(), SCREENS.size(), created);
    }

    private Movie findOrCreateMovie(CreateMovieRequestDTO request) {
        return movieRepository.findByTitle(request.getTitle())
                .orElseGet(() -> movieService.createMovie(request));
    }

    private Screen findOrCreateScreen(ScreenSpec spec) {
        return screenRepository.findByName(spec.name())
                .orElseGet(() -> screenService.createScreen(CreateScreenRequestDTO.builder()
                        .name(spec.name()).rows(spec.rows()).seatsPerRow(spec.seatsPerRow()).build()));
    }

    /** Adds the missing future showtimes for today and the next days. Movies rotate so each screen shows a mix. */
    private int topUpShowtimes(Screen screen, List<LocalTime> showTimes, List<Movie> movies, int screenIndex) {
        LocalDateTime now = LocalDateTime.now(clock);
        LocalDate today = now.toLocalDate();
        int created = 0;

        for (int day = 0; day <= DAYS_AHEAD; day++) {
            for (int slot = 0; slot < showTimes.size(); slot++) {
                LocalDateTime start = today.plusDays(day).atTime(showTimes.get(slot));
                if (!start.isAfter(now) || showtimeRepository.existsByScreenIdAndStartTime(screen.getId(), start)) {
                    continue;
                }
                Movie movie = movies.get((day + slot + screenIndex) % movies.size());
                try {
                    showtimeService.scheduleShowtime(CreateShowtimeRequestDTO.builder()
                            .movieId(movie.getId()).screenId(screen.getId()).startTime(start)
                            .price(start.getHour() >= EVENING_FROM_HOUR ? EVENING_PRICE : DAY_PRICE)
                            .build());
                    created++;
                } catch (ApiException e) {
                    // e.g. the slot clashes with a show added by other means: keep what exists.
                    log.warn("Skipped sample showtime on '{}' at {}: {}", screen.getName(), start, e.getMessage());
                }
            }
        }
        return created;
    }
}
