package com.tdd.bookyourslot.service;

import com.tdd.bookyourslot.dto.catalog.MovieDetailsResponseDTO;
import com.tdd.bookyourslot.dto.catalog.SeatMapResponseDTO.SeatStatus;
import com.tdd.bookyourslot.dto.catalog.SeatMapResponseDTO.SeatView;
import com.tdd.bookyourslot.dto.catalog.SeatMapResponseDTO;
import com.tdd.bookyourslot.exception.ApiException;
import com.tdd.bookyourslot.model.Movie;
import com.tdd.bookyourslot.model.Screen;
import com.tdd.bookyourslot.model.Seat;
import com.tdd.bookyourslot.model.Showtime;
import com.tdd.bookyourslot.repository.MovieRepository;
import com.tdd.bookyourslot.repository.SeatRepository;
import com.tdd.bookyourslot.repository.ShowSeatRepository;
import com.tdd.bookyourslot.repository.ShowtimeRepository;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class BrowseServiceTest {

    private static final LocalDateTime NOW = LocalDateTime.of(2030, 1, 1, 12, 0);

    @Mock private MovieRepository movieRepository;
    @Mock private ShowtimeRepository showtimeRepository;
    @Mock private SeatRepository seatRepository;
    @Mock private ShowSeatRepository showSeatRepository;

    private BrowseService service;
    private Movie movie;
    private Screen screen;

    @BeforeEach
    void setUp() {
        Clock clock = Clock.fixed(NOW.toInstant(ZoneOffset.UTC), ZoneOffset.UTC);
        service = new BrowseService(movieRepository, showtimeRepository, seatRepository, showSeatRepository, clock);

        movie = new Movie();
        movie.setId(1L);
        movie.setTitle("Kite Season");
        movie.setDurationMinutes(110);
        movie.setActive(true);
        screen = new Screen("Screen 1");
        screen.setId(2L);
    }

    @Test
    void nowShowingAsksForShowsAfterTheCurrentTime() {
        // The page the client asked for, without its sort: the query's own order applies.
        when(movieRepository.findShowingAfter(NOW, PageRequest.of(1, 5))).thenReturn(new PageImpl<>(List.of(movie)));

        assertThat(service.getNowShowing(PageRequest.of(1, 5, Sort.by("price")))).singleElement()
                .satisfies(dto -> {
                    assertThat(dto.id()).isEqualTo(1L);
                    assertThat(dto.title()).isEqualTo("Kite Season");
                    assertThat(dto.durationMinutes()).isEqualTo(110);
                });
    }

    @Test
    void movieDetailsListUpcomingShowtimesWithTheirScreen() {
        when(movieRepository.findByIdAndActiveTrue(1L)).thenReturn(Optional.of(movie));
        when(showtimeRepository.findUpcomingByMovieId(1L, NOW)).thenReturn(List.of(showtime(NOW.plusHours(2))));

        MovieDetailsResponseDTO details = service.getMovieDetails(1L);

        assertThat(details.movie().title()).isEqualTo("Kite Season");
        assertThat(details.showtimes()).singleElement().satisfies(dto -> {
            assertThat(dto.id()).isEqualTo(7L);
            assertThat(dto.startTime()).isEqualTo(NOW.plusHours(2));
            assertThat(dto.screenName()).isEqualTo("Screen 1");
            assertThat(dto.price()).isEqualByComparingTo("200");
        });
    }

    @Test
    void unknownOrInactiveMovieIsNotFound() {
        when(movieRepository.findByIdAndActiveTrue(99L)).thenReturn(Optional.empty());

        assertNotFound(() -> service.getMovieDetails(99L));
        verifyNoInteractions(showtimeRepository);
    }

    @Test
    void seatMapGroupsSeatsByRowInOrder() {
        givenShowtime(showtime(NOW.plusHours(2)));
        when(seatRepository.findByScreenIdOrderByRowLabelAscSeatNumberAsc(2L))
                .thenReturn(List.of(seat(10L, "A", 1), seat(11L, "A", 2), seat(12L, "B", 1), seat(13L, "B", 2)));

        SeatMapResponseDTO map = service.getSeatMap(7L);

        assertThat(map.showtimeId()).isEqualTo(7L);
        assertThat(map.movieTitle()).isEqualTo("Kite Season");
        assertThat(map.screenName()).isEqualTo("Screen 1");
        assertThat(map.rows()).extracting(SeatMapResponseDTO.Row::row).containsExactly("A", "B");
        assertThat(map.rows().get(1).seats()).extracting(SeatView::id, SeatView::label)
                .containsExactly(tuple(12L, "B1"), tuple(13L, "B2"));
        assertThat(map.rows()).flatExtracting(SeatMapResponseDTO.Row::seats)
                .extracting(SeatView::status).containsOnly(SeatStatus.AVAILABLE);
        assertThat(map.totalSeats()).isEqualTo(4);
        assertThat(map.availableSeats()).isEqualTo(4);
        assertThat(map.bookable()).isTrue();
    }

    @Test
    void seatMapMarksBookedSeats() {
        givenShowtime(showtime(NOW.plusHours(2)));
        when(seatRepository.findByScreenIdOrderByRowLabelAscSeatNumberAsc(2L))
                .thenReturn(List.of(seat(10L, "A", 1), seat(11L, "A", 2), seat(12L, "A", 3)));
        when(showSeatRepository.findBookedSeatIds(7L)).thenReturn(Set.of(11L));

        SeatMapResponseDTO map = service.getSeatMap(7L);

        assertThat(map.rows().get(0).seats()).extracting(SeatView::label, SeatView::status).containsExactly(
                tuple("A1", SeatStatus.AVAILABLE), tuple("A2", SeatStatus.BOOKED), tuple("A3", SeatStatus.AVAILABLE));
        assertThat(map.totalSeats()).isEqualTo(3);
        assertThat(map.availableSeats()).isEqualTo(2);
    }

    @Test
    void seatMapOfAStartedShowIsNotBookable() {
        givenShowtime(showtime(NOW));

        assertThat(service.getSeatMap(7L).bookable()).isFalse();
    }

    @Test
    void seatMapOfUnknownShowtimeOrInactiveMovieIsNotFound() {
        when(showtimeRepository.findWithMovieAndScreenById(99L)).thenReturn(Optional.empty());
        assertNotFound(() -> service.getSeatMap(99L));

        movie.setActive(false);
        givenShowtime(showtime(NOW.plusHours(2)));
        assertNotFound(() -> service.getSeatMap(7L));
        verifyNoInteractions(seatRepository);
    }

    private void givenShowtime(Showtime showtime) {
        when(showtimeRepository.findWithMovieAndScreenById(7L)).thenReturn(Optional.of(showtime));
    }

    private Showtime showtime(LocalDateTime start) {
        Showtime showtime = new Showtime(movie, screen, start, start.plusMinutes(110), new BigDecimal("200.00"));
        showtime.setId(7L);
        return showtime;
    }

    private Seat seat(Long id, String row, int number) {
        Seat seat = new Seat(screen, row, number);
        seat.setId(id);
        return seat;
    }

    private static void assertNotFound(org.assertj.core.api.ThrowableAssert.ThrowingCallable call) {
        assertThatThrownBy(call)
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.getStatus()).isEqualTo(HttpStatus.NOT_FOUND));
    }
}
