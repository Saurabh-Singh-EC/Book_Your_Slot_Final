package com.tdd.bookyourslot.service;

import com.tdd.bookyourslot.dto.catalog.CreateShowtimeRequestDTO;
import com.tdd.bookyourslot.dto.catalog.ScheduledShowtimeResponseDTO;
import com.tdd.bookyourslot.exception.ApiException;
import com.tdd.bookyourslot.model.Movie;
import com.tdd.bookyourslot.model.Screen;
import com.tdd.bookyourslot.model.Showtime;
import com.tdd.bookyourslot.repository.ShowSeatRepository;
import com.tdd.bookyourslot.repository.ShowtimeRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;

import java.math.BigDecimal;
import java.time.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class ShowtimeServiceTest {

    private static final LocalDateTime NOW = LocalDateTime.of(2030, 1, 1, 12, 0);
    private static final LocalDateTime TOMORROW_TEN = NOW.plusDays(1).withHour(10);

    @Mock private ShowtimeRepository showtimeRepository;
    @Mock private ShowSeatRepository showSeatRepository;
    @Mock private MovieService movieService;
    @Mock private ScreenService screenService;

    private ShowtimeService service;
    private Movie movie;
    private Screen screen;

    @BeforeEach
    void setUp() {
        Clock clock = Clock.fixed(NOW.toInstant(ZoneOffset.UTC), ZoneOffset.UTC);
        service = new ShowtimeService(showtimeRepository, showSeatRepository, movieService, screenService, clock);

        movie = new Movie();
        movie.setId(1L);
        movie.setTitle("Kite Season");
        movie.setDurationMinutes(110);
        movie.setActive(true);
        screen = new Screen("Screen 1");
        screen.setId(2L);
    }

    @Test
    void schedulesWithEndTimeFromTheMovieDuration() {
        givenMovieAndScreen();
        when(showtimeRepository.save(any())).thenAnswer(call -> call.getArgument(0));

        ScheduledShowtimeResponseDTO scheduled = service.scheduleShowtime(request(TOMORROW_TEN));

        ArgumentCaptor<Showtime> saved = ArgumentCaptor.forClass(Showtime.class);
        verify(showtimeRepository).save(saved.capture());
        Showtime showtime = saved.getValue();
        assertThat(showtime.getStartTime()).isEqualTo(TOMORROW_TEN);
        assertThat(showtime.getEndTime()).isEqualTo(TOMORROW_TEN.plusMinutes(110));
        assertThat(showtime.getMovie()).isSameAs(movie);
        assertThat(showtime.getScreen()).isSameAs(screen);
        assertThat(scheduled.showtime().endTime()).isEqualTo(TOMORROW_TEN.plusMinutes(110));
        assertThat(scheduled.showtime().screenName()).isEqualTo("Screen 1");
        assertThat(scheduled.movie().title()).isEqualTo("Kite Season");
        verify(showtimeRepository).existsOverlapping(2L, TOMORROW_TEN, TOMORROW_TEN.plusMinutes(110));
        // Every scheduled show gets its own seat rows, which bookings lock.
        verify(showSeatRepository).createForShowtime(showtime.getId());
    }

    @Test
    void rejectsInactiveMovie() {
        movie.setActive(false);
        when(movieService.getMovie(1L)).thenReturn(movie);

        assertApiError(() -> service.scheduleShowtime(request(TOMORROW_TEN)), HttpStatus.BAD_REQUEST);
        verify(showtimeRepository, never()).save(any());
        verifyNoInteractions(showSeatRepository);
    }

    @Test
    void rejectsStartInThePastOrExactlyNow() {
        givenMovieAndScreen();

        assertApiError(() -> service.scheduleShowtime(request(NOW.minusMinutes(1))), HttpStatus.BAD_REQUEST);
        assertApiError(() -> service.scheduleShowtime(request(NOW)), HttpStatus.BAD_REQUEST);
        verify(showtimeRepository, never()).save(any());
    }

    @Test
    void rejectsOverlapOnTheSameScreen() {
        givenMovieAndScreen();
        when(showtimeRepository.existsOverlapping(any(), any(), any())).thenReturn(true);

        assertApiError(() -> service.scheduleShowtime(request(TOMORROW_TEN)), HttpStatus.CONFLICT);
        verify(showtimeRepository, never()).save(any());
    }

    @Test
    void unknownMovieOrScreenIsNotFound() {
        when(movieService.getMovie(1L)).thenThrow(ApiException.notFound("Movie not found."));

        assertApiError(() -> service.scheduleShowtime(request(TOMORROW_TEN)), HttpStatus.NOT_FOUND);
    }

    private void givenMovieAndScreen() {
        when(movieService.getMovie(1L)).thenReturn(movie);
        when(screenService.lockScreen(2L)).thenReturn(screen);
    }

    private static CreateShowtimeRequestDTO request(LocalDateTime start) {
        return CreateShowtimeRequestDTO.builder().movieId(1L).screenId(2L).startTime(start).price(new BigDecimal("200.00")).build();
    }

    private static void assertApiError(Runnable call, HttpStatus status) {
        assertThatThrownBy(call::run)
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.getStatus()).isEqualTo(status));
    }
}
