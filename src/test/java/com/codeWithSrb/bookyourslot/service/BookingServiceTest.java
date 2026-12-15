package com.codeWithSrb.bookyourslot.service;

import com.codeWithSrb.bookyourslot.dto.BookSeatsRequestDTO;
import com.codeWithSrb.bookyourslot.dto.BookingResponseDTO;
import com.codeWithSrb.bookyourslot.enumeration.BookingStatus;
import com.codeWithSrb.bookyourslot.exception.ApiException;
import com.codeWithSrb.bookyourslot.model.*;
import com.codeWithSrb.bookyourslot.repository.BookedSeatRepository;
import com.codeWithSrb.bookyourslot.repository.BookingRepository;
import com.codeWithSrb.bookyourslot.repository.SeatRepository;
import com.codeWithSrb.bookyourslot.repository.ShowtimeRepository;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class BookingServiceTest {

    private static final LocalDateTime NOW = LocalDateTime.of(2030, 1, 1, 12, 0);
    private static final Role USER_ROLE = new Role("USER", "USER:READ");
    private static final Role ADMIN_ROLE = new Role("ADMIN", "ADMIN:READ");

    @Mock private BookingRepository bookingRepository;
    @Mock private BookedSeatRepository bookedSeatRepository;
    @Mock private ShowtimeRepository showtimeRepository;
    @Mock private SeatRepository seatRepository;

    private BookingService service;
    private Movie movie;
    private Screen screen;
    private Showtime showtime;
    private UserInfo alice;
    private UserInfo bob;

    @BeforeEach
    void setUp() {
        Clock clock = Clock.fixed(NOW.toInstant(ZoneOffset.UTC), ZoneOffset.UTC);
        service = new BookingService(bookingRepository, bookedSeatRepository, showtimeRepository, seatRepository, clock);

        movie = new Movie();
        movie.setId(1L);
        movie.setTitle("Kite Season");
        movie.setDurationMinutes(110);
        movie.setActive(true);
        screen = new Screen("Screen 1");
        screen.setId(2L);
        showtime = new Showtime(movie, screen, NOW.plusDays(1), NOW.plusDays(1).plusMinutes(110), new BigDecimal("250.00"));
        showtime.setId(3L);
        alice = user(10);
        bob = user(11);
    }

    @Nested
    class BookSeats {

        @Test
        void booksAllSeatsWithTotalPriceAndSortedLabels() {
            givenShowtime();
            givenSeatsInScreen(seat(102L, "B", 1), seat(101L, "A", 2));
            when(bookedSeatRepository.findTakenSeats(eq(3L), any())).thenReturn(List.of());

            BookingResponseDTO booking = service.bookSeats(request(102L, 101L), alice);

            assertThat(booking.status()).isEqualTo(BookingStatus.CONFIRMED);
            assertThat(booking.seats()).containsExactly("A2", "B1");
            assertThat(booking.totalPrice()).isEqualByComparingTo("500.00");
            assertThat(booking.movieTitle()).isEqualTo("Kite Season");
            assertThat(booking.screenName()).isEqualTo("Screen 1");
            assertThat(booking.createdAt()).isEqualTo(NOW);
            verify(bookingRepository).saveAndFlush(argThat(saved -> saved.getSeats().size() == 2 && saved.getUser() == alice));
        }

        @Test
        void rejectsTheSameSeatTwice() {
            assertApiError(() -> service.bookSeats(request(101L, 101L), alice), HttpStatus.BAD_REQUEST);
            verifyNoInteractions(bookingRepository);
        }

        @Test
        void unknownShowtimeOrInactiveMovieIsNotFound() {
            when(showtimeRepository.findWithMovieAndScreenById(3L)).thenReturn(Optional.empty());
            assertApiError(() -> service.bookSeats(request(101L), alice), HttpStatus.NOT_FOUND);

            movie.setActive(false);
            givenShowtime();
            assertApiError(() -> service.bookSeats(request(101L), alice), HttpStatus.NOT_FOUND);
            verifyNoInteractions(bookingRepository);
        }

        @Test
        void bookingClosesWhenTheShowStarts() {
            showtime.setStartTime(NOW);
            givenShowtime();

            assertApiError(() -> service.bookSeats(request(101L), alice), HttpStatus.BAD_REQUEST);
            verifyNoInteractions(bookingRepository);
        }

        @Test
        void rejectsSeatsOfAnotherScreen() {
            givenShowtime();
            givenSeatsInScreen(seat(101L, "A", 1)); // 999 is not in this screen

            assertApiError(() -> service.bookSeats(request(101L, 999L), alice), HttpStatus.BAD_REQUEST);
            verifyNoInteractions(bookingRepository);
        }

        @Test
        void takenSeatsAreAConflictNamingTheSeats() {
            givenShowtime();
            givenSeatsInScreen(seat(101L, "A", 1), seat(102L, "A", 2), seat(103L, "A", 3));
            when(bookedSeatRepository.findTakenSeats(eq(3L), any())).thenReturn(List.of(seat(101L, "A", 1), seat(103L, "A", 3)));

            assertThatThrownBy(() -> service.bookSeats(request(101L, 102L, 103L), alice))
                    .isInstanceOfSatisfying(ApiException.class, e -> {
                        assertThat(e.getStatus()).isEqualTo(HttpStatus.CONFLICT);
                        assertThat(e.getMessage()).isEqualTo("Seats A1, A3 are already booked. Please choose other seats.");
                    });
            verifyNoInteractions(bookingRepository);
        }

        @Test
        void seatTakenByAConcurrentRequestIsAConflict() {
            givenShowtime();
            givenSeatsInScreen(seat(101L, "A", 1));
            when(bookedSeatRepository.findTakenSeats(eq(3L), any())).thenReturn(List.of());
            when(bookingRepository.saveAndFlush(any())).thenThrow(new DataIntegrityViolationException("Duplicate entry"));

            assertApiError(() -> service.bookSeats(request(101L), alice), HttpStatus.CONFLICT);
        }
    }

    @Nested
    class Cancel {

        @Test
        void ownerCanCancelAndSeatsAreReleased() {
            Booking booking = givenBookingOf(alice);

            BookingResponseDTO cancelled = service.cancelBooking(5L, alice, USER_ROLE);

            assertThat(cancelled.status()).isEqualTo(BookingStatus.CANCELLED);
            assertThat(cancelled.cancelledAt()).isEqualTo(NOW);
            assertThat(cancelled.seats()).containsExactly("A1");
            assertThat(booking.getSeats()).isEmpty();
        }

        @Test
        void adminCanCancelAnyonesBooking() {
            givenBookingOf(alice);

            assertThat(service.cancelBooking(5L, bob, ADMIN_ROLE).status()).isEqualTo(BookingStatus.CANCELLED);
        }

        @Test
        void otherUserGetsNotFoundAndNothingChanges() {
            Booking booking = givenBookingOf(alice);

            assertApiError(() -> service.cancelBooking(5L, bob, USER_ROLE), HttpStatus.NOT_FOUND);
            assertApiError(() -> service.cancelBooking(5L, bob, null), HttpStatus.NOT_FOUND);
            assertThat(booking.isCancelled()).isFalse();
        }

        @Test
        void missingBookingIsNotFound() {
            when(bookingRepository.findByIdForUpdate(anyLong())).thenReturn(Optional.empty());

            assertApiError(() -> service.cancelBooking(5L, alice, USER_ROLE), HttpStatus.NOT_FOUND);
        }

        @Test
        void cancellingTwiceIsAConflict() {
            givenBookingOf(alice).cancel(NOW.minusHours(1));

            assertApiError(() -> service.cancelBooking(5L, alice, USER_ROLE), HttpStatus.CONFLICT);
        }

        @Test
        void allowedUntilExactlyTwelveHoursBeforeTheShow() {
            showtime.setStartTime(NOW.plusHours(12));
            givenBookingOf(alice);

            assertThat(service.cancelBooking(5L, alice, USER_ROLE).status()).isEqualTo(BookingStatus.CANCELLED);
        }

        @Test
        void refusedWithinTwelveHoursOfTheShowEvenForAdmins() {
            showtime.setStartTime(NOW.plusHours(12).minusMinutes(1));
            Booking booking = givenBookingOf(alice);

            assertApiError(() -> service.cancelBooking(5L, alice, USER_ROLE), HttpStatus.BAD_REQUEST);
            assertApiError(() -> service.cancelBooking(5L, bob, ADMIN_ROLE), HttpStatus.BAD_REQUEST);
            assertThat(booking.isCancelled()).isFalse();
        }
    }

    @Test
    void listsTheUsersBookings() {
        Booking booking = booking(alice);
        when(bookingRepository.findAllByUserIdNewestFirst(10)).thenReturn(List.of(booking));

        assertThat(service.getUserBookings(alice)).extracting(BookingResponseDTO::id).containsExactly(5L);
    }

    // ---- helpers ------------------------------------------------------------------------------

    private void givenShowtime() {
        when(showtimeRepository.findWithMovieAndScreenById(3L)).thenReturn(Optional.of(showtime));
    }

    private void givenSeatsInScreen(Seat... seats) {
        when(seatRepository.findByScreenIdAndIdInOrderById(eq(2L), any())).thenReturn(List.of(seats));
    }

    private Booking givenBookingOf(UserInfo owner) {
        Booking booking = booking(owner);
        when(bookingRepository.findByIdForUpdate(5L)).thenReturn(Optional.of(booking));
        return booking;
    }

    private Booking booking(UserInfo owner) {
        Booking booking = new Booking(owner, showtime, List.of(seat(101L, "A", 1)), NOW.minusDays(1));
        ReflectionTestUtils.setField(booking, "id", 5L);
        return booking;
    }

    private static BookSeatsRequestDTO request(Long... seatIds) {
        return BookSeatsRequestDTO.builder().showtimeId(3L).seatIds(List.of(seatIds)).build();
    }

    private Seat seat(Long id, String row, int number) {
        Seat seat = new Seat(screen, row, number);
        seat.setId(id);
        return seat;
    }

    private static UserInfo user(int id) {
        UserInfo user = new UserInfo("Test", "User", "user" + id + "@test.com", "x", "addr");
        user.setId(id);
        return user;
    }

    private static void assertApiError(ThrowingCallable call, HttpStatus status) {
        assertThatThrownBy(call).isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.getStatus()).isEqualTo(status));
    }
}
