package com.codeWithSrb.bookyourslot.service;

import com.codeWithSrb.bookyourslot.dto.admin.ShowCancellationResponseDTO;
import com.codeWithSrb.bookyourslot.enumeration.BookingStatus;
import com.codeWithSrb.bookyourslot.enumeration.CancelledBy;
import com.codeWithSrb.bookyourslot.enumeration.ShowtimeStatus;
import com.codeWithSrb.bookyourslot.exception.ApiException;
import com.codeWithSrb.bookyourslot.model.*;
import com.codeWithSrb.bookyourslot.repository.BookingRepository;
import com.codeWithSrb.bookyourslot.repository.ShowSeatRepository;
import com.codeWithSrb.bookyourslot.repository.ShowtimeRepository;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class ShowCancellationServiceTest {

    private static final LocalDateTime NOW = LocalDateTime.of(2030, 1, 1, 12, 0);

    @Mock private ShowtimeRepository showtimeRepository;
    @Mock private BookingRepository bookingRepository;
    @Mock private ShowSeatRepository showSeatRepository;
    @Mock private NotificationService notificationService;

    private ShowCancellationService service;
    private Showtime showtime;

    @BeforeEach
    void setUp() {
        Clock clock = Clock.fixed(NOW.toInstant(ZoneOffset.UTC), ZoneOffset.UTC);
        service = new ShowCancellationService(showtimeRepository, bookingRepository, showSeatRepository, notificationService, clock);
        Movie movie = new Movie();
        movie.setTitle("Kite Season");
        Screen screen = new Screen("Screen 1");
        // Starts in an hour: the 12-hour rule for customers does not apply to the cinema.
        showtime = new Showtime(movie, screen, NOW.plusHours(1), NOW.plusHours(3), new BigDecimal("200.00"));
        showtime.setId(3L);
    }

    @Test
    void cancelsTheShowEveryConfirmedBookingAndNotifiesEachOwner() {
        Booking alice = booking("alice"), bob = booking("bob");
        when(showtimeRepository.findByIdForUpdate(3L)).thenReturn(Optional.of(showtime));
        when(bookingRepository.findConfirmedByShowtimeId(3L)).thenReturn(List.of(alice, bob));
        when(showSeatRepository.releaseAllOfShowtime(3L)).thenReturn(3);

        ShowCancellationResponseDTO result = service.cancelShowtime(3L, "  Projector failure ");

        assertThat(result).isEqualTo(new ShowCancellationResponseDTO(3L, NOW, "Projector failure", 2, 3));
        assertThat(showtime.getStatus()).isEqualTo(ShowtimeStatus.CANCELLED);
        assertThat(showtime.getCancellationReason()).isEqualTo("Projector failure");
        assertThat(List.of(alice, bob)).allSatisfy(booking -> {
            assertThat(booking.getStatus()).isEqualTo(BookingStatus.CANCELLED);
            assertThat(booking.getCancelledBy()).isEqualTo(CancelledBy.CINEMA);
            assertThat(booking.getCancellationReason()).isEqualTo("Projector failure");
            assertThat(booking.getCancelledAt()).isEqualTo(NOW);
        });
        // The show's exclusive lock comes first; everything else happens under it.
        InOrder order = inOrder(showtimeRepository, bookingRepository, notificationService, showSeatRepository);
        order.verify(showtimeRepository).findByIdForUpdate(3L);
        order.verify(bookingRepository).findConfirmedByShowtimeId(3L);
        order.verify(notificationService).notifyShowCancelled(alice);
        order.verify(notificationService).notifyShowCancelled(bob);
        order.verify(showSeatRepository).releaseAllOfShowtime(3L);
    }

    @Test
    void unknownShowIsNotFound() {
        when(showtimeRepository.findByIdForUpdate(3L)).thenReturn(Optional.empty());

        assertApiError(() -> service.cancelShowtime(3L, "x"), HttpStatus.NOT_FOUND, "Showtime not found.");
    }

    @Test
    void alreadyCancelledShowIsAConflictAndChangesNothing() {
        showtime.cancel(NOW.minusHours(1), "First reason");
        when(showtimeRepository.findByIdForUpdate(3L)).thenReturn(Optional.of(showtime));

        assertApiError(() -> service.cancelShowtime(3L, "Second reason"), HttpStatus.CONFLICT, "This show is already cancelled.");
        assertThat(showtime.getCancellationReason()).isEqualTo("First reason");
        verifyNoInteractions(bookingRepository, notificationService, showSeatRepository);
    }

    @Test
    void startedShowCannotBeCancelled() {
        showtime.setStartTime(NOW);
        when(showtimeRepository.findByIdForUpdate(3L)).thenReturn(Optional.of(showtime));

        assertApiError(() -> service.cancelShowtime(3L, "x"), HttpStatus.BAD_REQUEST,
                "This show has already started and can no longer be cancelled.");
        assertThat(showtime.isCancelled()).isFalse();
        verifyNoInteractions(bookingRepository, notificationService, showSeatRepository);
    }

    private Booking booking(String name) {
        UserInfo user = new UserInfo(name, "T", name + "@test.com", "x", "addr");
        Seat seat = new Seat(showtime.getScreen(), "A", 1);
        return new Booking(user, showtime, List.of(seat), NOW.minusDays(1));
    }

    private static void assertApiError(ThrowingCallable call, HttpStatus status, String message) {
        assertThatThrownBy(call)
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.getStatus()).isEqualTo(status))
                .hasMessage(message);
    }
}
