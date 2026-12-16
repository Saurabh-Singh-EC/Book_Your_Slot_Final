package com.tdd.bookyourslot.integration;

import com.tdd.bookyourslot.dto.catalog.CreateMovieRequestDTO;
import com.tdd.bookyourslot.dto.catalog.CreateScreenRequestDTO;
import com.tdd.bookyourslot.dto.catalog.CreateShowtimeRequestDTO;
import com.tdd.bookyourslot.dto.catalog.MovieResponseDTO;
import com.tdd.bookyourslot.dto.catalog.ScreenResponseDTO;
import com.tdd.bookyourslot.dto.catalog.ShowtimeResponseDTO;
import com.tdd.bookyourslot.exception.ApiException;
import com.tdd.bookyourslot.integration.support.AbstractIntegrationTest;
import com.tdd.bookyourslot.model.Seat;
import com.tdd.bookyourslot.repository.*;
import com.tdd.bookyourslot.service.MovieService;
import com.tdd.bookyourslot.service.ScreenService;
import com.tdd.bookyourslot.service.ShowtimeService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Movies, screens, seats and showtimes against the real database: constraints, overlap query, seat rows. */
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
        ScreenResponseDTO screen = newScreen(3, 4);

        assertThat(seatRepository.findByScreenIdOrderByRowLabelAscSeatNumberAsc(screen.id())).hasSize(12);
        assertThat(seatRepository.findByScreenIdOrderByRowLabelAscSeatNumberAsc(screen.id()))
                .extracting(Seat::getLabel).startsWith("A1", "A2").endsWith("C3", "C4");
    }

    @Test
    void databaseRejectsADuplicateSeat() {
        ScreenResponseDTO screen = newScreen(1, 1);

        assertThatThrownBy(() -> seatRepository.saveAndFlush(new Seat(screenRepository.findById(screen.id()).orElseThrow(), "A", 1)))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void overlapQueryMatchesOnlyRealOverlaps() {
        ScreenResponseDTO screen = newScreen(1, 1);
        MovieResponseDTO movie = newMovie(120);
        LocalDateTime start = tomorrowAt(10);
        showtimeService.scheduleShowtime(showtime(movie, screen, start)).showtime();
        LocalDateTime end = start.plusMinutes(120);

        assertThat(showtimeRepository.existsOverlapping(screen.id(), start.plusMinutes(119), end.plusMinutes(119))).isTrue();
        assertThat(showtimeRepository.existsOverlapping(screen.id(), start.minusMinutes(119), start.plusMinutes(1))).isTrue();
        assertThat(showtimeRepository.existsOverlapping(screen.id(), start.minusHours(1), end.plusHours(1))).isTrue();
        // Back-to-back shows touch but do not overlap.
        assertThat(showtimeRepository.existsOverlapping(screen.id(), end, end.plusMinutes(90))).isFalse();
        assertThat(showtimeRepository.existsOverlapping(screen.id(), start.minusMinutes(90), start)).isFalse();

        assertThatThrownBy(() -> showtimeService.scheduleShowtime(showtime(movie, screen, start.plusMinutes(30))).showtime())
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.getStatus()).isEqualTo(HttpStatus.CONFLICT));
        assertThat(showtimeService.scheduleShowtime(showtime(movie, screen, end)).showtime()).isNotNull();
    }

    @Test
    void schedulingAShowCreatesOneAvailableSeatPerScreenSeat() {
        ScreenResponseDTO screen = newScreen(3, 5);
        ShowtimeResponseDTO showtime = showtimeService.scheduleShowtime(showtime(newMovie(90), screen, tomorrowAt(10))).showtime();

        assertThat(jdbcTemplate.queryForObject("select count(*) from show_seat where fk_showtime_id = ?", Long.class, showtime.id())).isEqualTo(15);
        assertThat(jdbcTemplate.queryForList("select distinct status from show_seat where fk_showtime_id = ?",
                String.class, showtime.id())).containsExactly("AVAILABLE");
    }

    private ScreenResponseDTO newScreen(int rows, int seatsPerRow) {
        return screenService.createScreen(CreateScreenRequestDTO.builder()
                .name("Test screen " + UUID.randomUUID()).rows(rows).seatsPerRow(seatsPerRow).build());
    }

    private MovieResponseDTO newMovie(int minutes) {
        return movieService.createMovie(CreateMovieRequestDTO.builder()
                .title("Test movie " + UUID.randomUUID()).durationMinutes(minutes).build());
    }

    private LocalDateTime tomorrowAt(int hour) {
        return LocalDateTime.now(clock).plusDays(1).truncatedTo(ChronoUnit.DAYS).withHour(hour);
    }

    private static CreateShowtimeRequestDTO showtime(MovieResponseDTO movie, ScreenResponseDTO screen, LocalDateTime start) {
        return CreateShowtimeRequestDTO.builder()
                .movieId(movie.id()).screenId(screen.id()).startTime(start).price(new BigDecimal("200.00")).build();
    }
}
