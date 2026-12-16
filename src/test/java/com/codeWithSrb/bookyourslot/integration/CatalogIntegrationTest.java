package com.codeWithSrb.bookyourslot.integration;

import com.codeWithSrb.bookyourslot.bootstrap.SampleDataLoader;
import com.codeWithSrb.bookyourslot.model.Showtime;
import com.codeWithSrb.bookyourslot.dto.CreateMovieRequestDTO;
import com.codeWithSrb.bookyourslot.dto.CreateScreenRequestDTO;
import com.codeWithSrb.bookyourslot.dto.CreateShowtimeRequestDTO;
import com.codeWithSrb.bookyourslot.exception.ApiException;
import com.codeWithSrb.bookyourslot.integration.support.AbstractIntegrationTest;
import com.codeWithSrb.bookyourslot.model.Movie;
import com.codeWithSrb.bookyourslot.model.Screen;
import com.codeWithSrb.bookyourslot.model.Seat;
import com.codeWithSrb.bookyourslot.repository.*;
import com.codeWithSrb.bookyourslot.service.MovieService;
import com.codeWithSrb.bookyourslot.service.ScreenService;
import com.codeWithSrb.bookyourslot.service.ShowtimeService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.DefaultApplicationArguments;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Movies, screens, seats and showtimes against the real database: constraints, overlap query, sample data. */
class CatalogIntegrationTest extends AbstractIntegrationTest {

    @Autowired private MovieService movieService;
    @Autowired private ScreenService screenService;
    @Autowired private ShowtimeService showtimeService;
    @Autowired private MovieRepository movieRepository;
    @Autowired private ScreenRepository screenRepository;
    @Autowired private SeatRepository seatRepository;
    @Autowired private ShowtimeRepository showtimeRepository;
    @Autowired private Clock clock;

    @Test
    void screenIsStoredWithAllItsSeats() {
        Screen screen = newScreen(3, 4);

        assertThat(seatRepository.findByScreenIdOrderByRowLabelAscSeatNumberAsc(screen.getId())).hasSize(12);
        assertThat(seatRepository.findByScreenIdOrderByRowLabelAscSeatNumberAsc(screen.getId()))
                .extracting(Seat::getLabel).startsWith("A1", "A2").endsWith("C3", "C4");
    }

    @Test
    void databaseRejectsADuplicateSeat() {
        Screen screen = newScreen(1, 1);

        assertThatThrownBy(() -> seatRepository.saveAndFlush(new Seat(screen, "A", 1)))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void overlapQueryMatchesOnlyRealOverlaps() {
        Screen screen = newScreen(1, 1);
        Movie movie = newMovie(120);
        LocalDateTime start = tomorrowAt(10);
        showtimeService.scheduleShowtime(showtime(movie, screen, start));
        LocalDateTime end = start.plusMinutes(120);

        assertThat(showtimeRepository.existsOverlapping(screen.getId(), start.plusMinutes(119), end.plusMinutes(119))).isTrue();
        assertThat(showtimeRepository.existsOverlapping(screen.getId(), start.minusMinutes(119), start.plusMinutes(1))).isTrue();
        assertThat(showtimeRepository.existsOverlapping(screen.getId(), start.minusHours(1), end.plusHours(1))).isTrue();
        // Back-to-back shows touch but do not overlap.
        assertThat(showtimeRepository.existsOverlapping(screen.getId(), end, end.plusMinutes(90))).isFalse();
        assertThat(showtimeRepository.existsOverlapping(screen.getId(), start.minusMinutes(90), start)).isFalse();

        assertThatThrownBy(() -> showtimeService.scheduleShowtime(showtime(movie, screen, start.plusMinutes(30))))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.getStatus()).isEqualTo(HttpStatus.CONFLICT));
        assertThat(showtimeService.scheduleShowtime(showtime(movie, screen, end))).isNotNull();
    }

    @Test
    void schedulingAShowCreatesOneAvailableSeatPerScreenSeat() {
        Screen screen = newScreen(3, 5);
        Showtime showtime = showtimeService.scheduleShowtime(showtime(newMovie(90), screen, tomorrowAt(10)));

        assertThat(jdbcTemplate.queryForObject("select count(*) from show_seat where fk_showtime_id = ?", Long.class, showtime.getId())).isEqualTo(15);
        assertThat(jdbcTemplate.queryForList("select distinct status from show_seat where fk_showtime_id = ?",
                String.class, showtime.getId())).containsExactly("AVAILABLE");
    }

    @Test
    void sampleDataLoaderIsSafeToRunAgain() {
        SampleDataLoader loader = new SampleDataLoader(movieService, screenService, showtimeService,
                movieRepository, screenRepository, showtimeRepository, clock);

        loader.run(new DefaultApplicationArguments());
        long movies = movieRepository.count();
        long screens = screenRepository.count();
        long seats = seatRepository.count();
        long showtimes = showtimeRepository.count();

        loader.run(new DefaultApplicationArguments());

        assertThat(movieRepository.count()).isEqualTo(movies);
        assertThat(screenRepository.count()).isEqualTo(screens);
        assertThat(seatRepository.count()).isEqualTo(seats);
        assertThat(showtimeRepository.count()).isEqualTo(showtimes);

        assertThat(movieRepository.findByTitle("Kite Season")).isPresent();
        Screen screen1 = screenRepository.findByName("Screen 1").orElseThrow();
        Screen screen2 = screenRepository.findByName("Screen 2").orElseThrow();
        assertThat(seatRepository.findByScreenIdOrderByRowLabelAscSeatNumberAsc(screen1.getId())).hasSize(40);
        assertThat(seatRepository.findByScreenIdOrderByRowLabelAscSeatNumberAsc(screen2.getId())).hasSize(24);
        // Tomorrow and the day after are always fully scheduled: 4 shows a day on each of the 2 screens.
        assertThat(jdbcTemplate.queryForObject("""
                select count(*) from showtime where fk_screen_id in (?, ?)
                and date(start_time) between current_date + interval 1 day and current_date + interval 2 day""",
                Long.class, screen1.getId(), screen2.getId())).isEqualTo(16);
        assertThat(jdbcTemplate.queryForObject("""
                select count(*) from showtime a join showtime b
                  on a.fk_screen_id = b.fk_screen_id and a.id < b.id
                 and a.start_time < b.end_time and a.end_time > b.start_time
                where a.status = 'SCHEDULED' and b.status = 'SCHEDULED'""", Long.class))
                .as("scheduled shows overlapping on a screen (a cancelled show frees its slot)").isZero();
        // Every sample show has a seat row for each seat of its screen.
        assertThat(jdbcTemplate.queryForObject("""
                select count(*) from showtime s where s.fk_screen_id in (?, ?)
                and (select count(*) from show_seat ss where ss.fk_showtime_id = s.id)
                 <> (select count(*) from seat where seat.fk_screen_id = s.fk_screen_id)""",
                Long.class, screen1.getId(), screen2.getId())).isZero();
    }

    private Screen newScreen(int rows, int seatsPerRow) {
        return screenService.createScreen(CreateScreenRequestDTO.builder()
                .name("Test screen " + UUID.randomUUID()).rows(rows).seatsPerRow(seatsPerRow).build());
    }

    private Movie newMovie(int minutes) {
        return movieService.createMovie(CreateMovieRequestDTO.builder()
                .title("Test movie " + UUID.randomUUID()).durationMinutes(minutes).build());
    }

    private LocalDateTime tomorrowAt(int hour) {
        return LocalDateTime.now(clock).plusDays(1).truncatedTo(ChronoUnit.DAYS).withHour(hour);
    }

    private static CreateShowtimeRequestDTO showtime(Movie movie, Screen screen, LocalDateTime start) {
        return CreateShowtimeRequestDTO.builder()
                .movieId(movie.getId()).screenId(screen.getId()).startTime(start).price(new BigDecimal("200.00")).build();
    }
}
