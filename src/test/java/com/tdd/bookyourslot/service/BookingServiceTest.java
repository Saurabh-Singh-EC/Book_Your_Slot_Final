package com.tdd.bookyourslot.service;

import com.tdd.bookyourslot.dto.booking.BookSeatsRequestDTO;
import com.tdd.bookyourslot.dto.booking.BookingResponseDTO;
import com.tdd.bookyourslot.enumeration.BookingStatus;
import com.tdd.bookyourslot.enumeration.CancelledBy;
import com.tdd.bookyourslot.enumeration.Role;
import com.tdd.bookyourslot.enumeration.ShowSeatStatus;
import com.tdd.bookyourslot.exception.ApiException;
import com.tdd.bookyourslot.model.*;
import com.tdd.bookyourslot.repository.BookingRepository;
import com.tdd.bookyourslot.repository.SeatRepository;
import com.tdd.bookyourslot.repository.ShowSeatRepository;
import com.tdd.bookyourslot.repository.ShowtimeRepository;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class BookingServiceTest {

    private static final LocalDateTime NOW = LocalDateTime.of(2030, 1, 1, 12, 0);

    @Mock private BookingRepository bookingRepository;
    @Mock private ShowSeatRepository showSeatRepository;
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
        service = new BookingService(bookingRepository, showSeatRepository, showtimeRepository, seatRepository, clock);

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
            Seat a2 = seat(101L, "A", 2), b1 = seat(102L, "B", 1);
            ShowSeat showA2 = showSeat(a2), showB1 = showSeat(b1);
            givenShowtime();
            givenSeatsInScreen(a2, b1);
            when(showSeatRepository.lockSeats(eq(3L), any())).thenReturn(List.of(showA2, showB1));
            when(bookingRepository.save(any())).thenAnswer(call -> call.getArgument(0));

            BookingResponseDTO booking = service.bookSeats(request(102L, 101L), alice);

            assertThat(booking.status()).isEqualTo(BookingStatus.CONFIRMED);
            assertThat(booking.seats()).containsExactly("A2", "B1");
            assertThat(booking.totalPrice()).isEqualByComparingTo("500.00");
            assertThat(booking.movieTitle()).isEqualTo("Kite Season");
            assertThat(booking.screenName()).isEqualTo("Screen 1");
            assertThat(booking.createdAt()).isEqualTo(NOW);
            assertThat(List.of(showA2, showB1)).allSatisfy(seat -> {
                assertThat(seat.getStatus()).isEqualTo(ShowSeatStatus.BOOKED);
                assertThat(seat.getBooking().getUser()).isSameAs(alice);
            });
        }

        @Test
        void locksTheShowSharedBeforeTheSeatsAndOnlyTheChosenSeatsInIdOrder() {
            Seat a1 = seat(101L, "A", 1), a2 = seat(102L, "A", 2);
            givenShowtime();
            givenSeatsInScreen(a1, a2);
            when(showSeatRepository.lockSeats(eq(3L), any())).thenReturn(List.of(showSeat(a1), showSeat(a2)));
            when(bookingRepository.save(any())).thenAnswer(call -> call.getArgument(0));

            service.bookSeats(request(102L, 101L), alice);

            InOrder order = inOrder(showtimeRepository, showSeatRepository, bookingRepository);
            order.verify(showtimeRepository).findByIdForShare(3L);
            // A sorted set: every booking asks for its seats in the same order.
            order.verify(showSeatRepository).lockSeats(3L, Set.of(101L, 102L));
            order.verify(bookingRepository).save(any());
            order.verify(showSeatRepository).flush();
            verify(showtimeRepository, never()).findById(anyLong());
        }

        @Test
        void rejectsTheSameSeatTwice() {
            assertApiError(() -> service.bookSeats(request(101L, 101L), alice), HttpStatus.BAD_REQUEST);
            verifyNoInteractions(showtimeRepository, showSeatRepository, bookingRepository);
        }

        @Test
        void unknownShowtimeOrInactiveMovieIsNotFound() {
            when(showtimeRepository.findByIdForShare(3L)).thenReturn(Optional.empty());
            assertApiError(() -> service.bookSeats(request(101L), alice), HttpStatus.NOT_FOUND);

            movie.setActive(false);
            givenShowtime();
            assertApiError(() -> service.bookSeats(request(101L), alice), HttpStatus.NOT_FOUND);
            verifyNoInteractions(showSeatRepository, bookingRepository);
        }

        @Test
        void bookingClosesWhenTheShowStarts() {
            showtime.setStartTime(NOW);
            givenShowtime();

            assertApiError(() -> service.bookSeats(request(101L), alice), HttpStatus.BAD_REQUEST);
            verifyNoInteractions(showSeatRepository, bookingRepository);
        }

        @Test
        void cancelledShowCannotBeBooked() {
            showtime.cancel(NOW.minusHours(1), "Projector failure");
            givenShowtime();

            assertThatThrownBy(() -> service.bookSeats(request(101L), alice))
                    .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST))
                    .hasMessage("This show has been cancelled. Booking is closed.");
            verifyNoInteractions(showSeatRepository, bookingRepository);
        }

        @Test
        void rejectsSeatsOfAnotherScreenBeforeLockingAnything() {
            givenShowtime();
            givenSeatsInScreen(seat(101L, "A", 1)); // 999 is not in this screen

            assertApiError(() -> service.bookSeats(request(101L, 999L), alice), HttpStatus.BAD_REQUEST);
            verifyNoInteractions(showSeatRepository, bookingRepository);
        }

        @Test
        void rejectsSeatsWithoutAShowSeatRow() {
            Seat a1 = seat(101L, "A", 1), a2 = seat(102L, "A", 2);
            givenShowtime();
            givenSeatsInScreen(a1, a2);
            when(showSeatRepository.lockSeats(eq(3L), any())).thenReturn(List.of(showSeat(a1)));

            assertApiError(() -> service.bookSeats(request(101L, 102L), alice), HttpStatus.BAD_REQUEST);
            verifyNoInteractions(bookingRepository);
        }

        @Test
        void takenSeatsAreAConflictNamingTheSeatsAndNothingIsWritten() {
            Seat a1 = seat(101L, "A", 1), a2 = seat(102L, "A", 2), a3 = seat(103L, "A", 3);
            ShowSeat free = showSeat(a2);
            givenShowtime();
            givenSeatsInScreen(a1, a2, a3);
            when(showSeatRepository.lockSeats(eq(3L), any())).thenReturn(List.of(bookedShowSeat(a1), free, bookedShowSeat(a3)));

            assertThatThrownBy(() -> service.bookSeats(request(101L, 102L, 103L), alice))
                    .isInstanceOfSatisfying(ApiException.class, e -> {
                        assertThat(e.getStatus()).isEqualTo(HttpStatus.CONFLICT);
                        assertThat(e.getMessage()).isEqualTo("Seats A1, A3 are already booked. Please choose other seats.");
                    });
            assertThat(free.isAvailable()).isTrue();
            verifyNoInteractions(bookingRepository);
        }
    }

    @Nested
    class Cancel {

        @Test
        void theOwnerIsRecognisedByIdValueNotByObject() {
            // Ids are Long objects: two loads of the same user hold equal but separate ones (== fails above 127).
            UserInfo owner = user(1000);
            givenBookingOf(owner);

            assertThat(service.cancelBooking(5L, user(1000)).status()).isEqualTo(BookingStatus.CANCELLED);
        }

        @Test
        void ownerCanCancelAndSeatsAreReleased() {
            Booking booking = givenBookingOf(alice);
            ShowSeat held = heldBy(booking);

            BookingResponseDTO cancelled = service.cancelBooking(5L, alice);

            assertThat(cancelled.status()).isEqualTo(BookingStatus.CANCELLED);
            assertThat(cancelled.cancelledAt()).isEqualTo(NOW);
            assertThat(cancelled.seats()).containsExactly("A1");
            assertThat(held.isAvailable()).isTrue();
            assertThat(held.getBooking()).isNull();
        }

        @Test
        void locksInTheSameOrderAsBooking() {
            Booking booking = givenBookingOf(alice);
            heldBy(booking);

            service.cancelBooking(5L, alice);

            InOrder order = inOrder(showtimeRepository, bookingRepository, showSeatRepository);
            order.verify(showtimeRepository).findByIdForShare(3L);
            order.verify(bookingRepository).findByIdForUpdate(5L);
            order.verify(showSeatRepository).lockSeatsOfBooking(5L);
            // The booking is never loaded before its lock, so a cancel that committed meanwhile is seen.
            verify(bookingRepository, never()).findById(anyLong());
        }

        @Test
        void adminCanCancelAnyonesBooking() {
            givenBookingOf(alice);

            assertThat(service.cancelBooking(5L, admin(bob)).status()).isEqualTo(BookingStatus.CANCELLED);
        }

        @Test
        void otherUserGetsNotFoundAndNothingChanges() {
            Booking booking = givenBookingOf(alice);

            assertApiError(() -> service.cancelBooking(5L, bob), HttpStatus.NOT_FOUND);
            assertApiError(() -> service.cancelBooking(5L, bob), HttpStatus.NOT_FOUND);
            assertThat(booking.isCancelled()).isFalse();
            verify(showSeatRepository, never()).lockSeatsOfBooking(anyLong());
        }

        @Test
        void missingBookingIsNotFound() {
            when(bookingRepository.findShowtimeIdById(anyLong())).thenReturn(Optional.empty());

            assertApiError(() -> service.cancelBooking(5L, alice), HttpStatus.NOT_FOUND);
            verifyNoInteractions(showtimeRepository, showSeatRepository);
        }

        @Test
        void cancellingTwiceIsAConflict() {
            givenBookingOf(alice).cancelByCustomer(NOW.minusHours(1));

            assertApiError(() -> service.cancelBooking(5L, alice), HttpStatus.CONFLICT);
            verify(showSeatRepository, never()).lockSeatsOfBooking(anyLong());
        }

        @Test
        void allowedUntilExactlyTwelveHoursBeforeTheShow() {
            showtime.setStartTime(NOW.plusHours(12));
            givenBookingOf(alice);

            assertThat(service.cancelBooking(5L, alice).status()).isEqualTo(BookingStatus.CANCELLED);
        }

        @Test
        void customerCancellationIsRecordedAsTheCustomersWithNoReason() {
            givenBookingOf(alice);

            BookingResponseDTO cancelled = service.cancelBooking(5L, alice);

            assertThat(cancelled.cancelledBy()).isEqualTo(CancelledBy.CUSTOMER);
            assertThat(cancelled.cancellationReason()).isNull();
        }

        @Test
        void refusedWithinTwelveHoursOfTheShowEvenForAdmins() {
            showtime.setStartTime(NOW.plusHours(12).minusMinutes(1));
            Booking booking = givenBookingOf(alice);

            assertApiError(() -> service.cancelBooking(5L, alice), HttpStatus.BAD_REQUEST);
            assertApiError(() -> service.cancelBooking(5L, admin(bob)), HttpStatus.BAD_REQUEST);
            assertThat(booking.isCancelled()).isFalse();
            verify(showSeatRepository, never()).lockSeatsOfBooking(anyLong());
        }
    }

    @Test
    void listsTheUsersBookings() {
        Booking booking = booking(alice);
        when(bookingRepository.findAllByUserIdNewestFirst(10L, PageRequest.of(0, 20))).thenReturn(new PageImpl<>(List.of(booking)));

        assertThat(service.getUserBookings(alice, PageRequest.of(0, 20, Sort.by("id"))))
                .extracting(BookingResponseDTO::id).containsExactly(5L);
    }

    private void givenShowtime() {
        when(showtimeRepository.findByIdForShare(3L)).thenReturn(Optional.of(showtime));
    }

    private void givenSeatsInScreen(Seat... seats) {
        when(seatRepository.findByScreenIdAndIdInOrderById(eq(2L), any())).thenReturn(List.of(seats));
    }

    private Booking givenBookingOf(UserInfo owner) {
        Booking booking = booking(owner);
        when(bookingRepository.findShowtimeIdById(5L)).thenReturn(Optional.of(3L));
        givenShowtime();
        when(bookingRepository.findByIdForUpdate(5L)).thenReturn(Optional.of(booking));
        return booking;
    }

    /** A show seat held by the booking, returned when the booking's seats are locked. */
    private ShowSeat heldBy(Booking booking) {
        ShowSeat held = showSeat(seat(101L, "A", 1));
        held.book(booking);
        when(showSeatRepository.lockSeatsOfBooking(5L)).thenReturn(List.of(held));
        return held;
    }

    private Booking booking(UserInfo owner) {
        Booking booking = new Booking(owner, showtime, List.of(seat(101L, "A", 1)), NOW.minusDays(1));
        ReflectionTestUtils.setField(booking, "id", 5L);
        return booking;
    }

    private ShowSeat showSeat(Seat seat) {
        return new ShowSeat(showtime, seat);
    }

    private ShowSeat bookedShowSeat(Seat seat) {
        ShowSeat showSeat = showSeat(seat);
        showSeat.book(booking(bob));
        return showSeat;
    }

    private static BookSeatsRequestDTO request(Long... seatIds) {
        return BookSeatsRequestDTO.builder().showtimeId(3L).seatIds(List.of(seatIds)).build();
    }

    private Seat seat(Long id, String row, int number) {
        Seat seat = new Seat(screen, row, number);
        seat.setId(id);
        return seat;
    }

    private static UserInfo user(long id) {
        UserInfo user = new UserInfo("Test", "User", "user" + id + "@test.com", "x", "addr");
        user.setId(id);
        return user;
    }

    private static void assertApiError(ThrowingCallable call, HttpStatus status) {
        assertThatThrownBy(call).isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.getStatus()).isEqualTo(status));
    }

    private static UserInfo admin(UserInfo user) {
        user.setRole(Role.ADMIN);
        return user;
    }
}
