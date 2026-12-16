package com.codeWithSrb.bookyourslot.service;

import com.codeWithSrb.bookyourslot.dto.BookSeatsRequestDTO;
import com.codeWithSrb.bookyourslot.dto.BookingResponseDTO;
import com.codeWithSrb.bookyourslot.exception.ApiException;
import com.codeWithSrb.bookyourslot.model.*;
import com.codeWithSrb.bookyourslot.repository.BookingRepository;
import com.codeWithSrb.bookyourslot.repository.SeatRepository;
import com.codeWithSrb.bookyourslot.repository.ShowSeatRepository;
import com.codeWithSrb.bookyourslot.repository.ShowtimeRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;

import static com.codeWithSrb.bookyourslot.exception.ErrorMessages.SHOWTIME_NOT_FOUND;
import static com.codeWithSrb.bookyourslot.enumeration.RoleName.ADMIN;

/**
 * Booking and cancelling seats.
 *
 * <p>Rules: up to {@value BookSeatsRequestDTO#MAX_SEATS_PER_BOOKING} seats per booking, all or nothing;
 * booking closes when the show starts; cancelling closes {@link #CANCELLATION_CUTOFF} before it.
 * Only the owner or an admin can cancel.
 *
 * <p>Concurrency: both operations take their locks in the same order — the showtime (shared), then the
 * booking (cancel only), then the seats (exclusive, in seat-id order) — and read the latest committed data
 * (READ COMMITTED). So requests for different seats run in parallel, requests for the same seat queue,
 * and no two requests can wait on each other in a circle. A lock wait longer than the database's limit
 * (5 seconds, see application.yml) ends in 409.
 */
@Service
@Slf4j
public class BookingService {

    /** A booking can be cancelled up to this long before the show starts. */
    public static final Duration CANCELLATION_CUTOFF = Duration.ofHours(12);

    static final String BOOKING_NOT_FOUND_MESSAGE = "Booking not found.";
    static final String SEATS_NOT_IN_SCREEN_MESSAGE = "Some of the selected seats are not in this showtime's screen.";

    private final BookingRepository bookingRepository;
    private final ShowSeatRepository showSeatRepository;
    private final ShowtimeRepository showtimeRepository;
    private final SeatRepository seatRepository;
    private final Clock clock;

    public BookingService(BookingRepository bookingRepository,
                          ShowSeatRepository showSeatRepository,
                          ShowtimeRepository showtimeRepository,
                          SeatRepository seatRepository,
                          Clock clock) {
        this.bookingRepository = bookingRepository;
        this.showSeatRepository = showSeatRepository;
        this.showtimeRepository = showtimeRepository;
        this.seatRepository = seatRepository;
        this.clock = clock;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public BookingResponseDTO bookSeats(BookSeatsRequestDTO request, UserInfo user) {
        Set<Long> seatIds = new TreeSet<>(request.getSeatIds());
        if (seatIds.size() != request.getSeatIds().size()) {
            throw ApiException.badRequest("Each seat can only be selected once.");
        }

        // 1. Shared lock on the show: other bookings go ahead, a change to the show itself waits.
        Showtime showtime = showtimeRepository.findByIdForShare(request.getShowtimeId())
                .filter(found -> found.getMovie().isActive())
                .orElseThrow(() -> ApiException.notFound(SHOWTIME_NOT_FOUND));
        // Read under the shared lock, so a cancellation that committed while we waited is seen here.
        if (showtime.isCancelled()) {
            throw ApiException.badRequest("This show has been cancelled. Booking is closed.");
        }
        LocalDateTime now = now();
        if (showtime.hasStarted(now)) {
            throw ApiException.badRequest("This show has already started. Booking is closed.");
        }

        List<Seat> seats = seatRepository.findByScreenIdAndIdInOrderById(showtime.getScreen().getId(), seatIds);
        if (seats.size() != seatIds.size()) {
            throw ApiException.badRequest(SEATS_NOT_IN_SCREEN_MESSAGE);
        }

        // 2. Exclusive locks on the chosen seats only. Someone booking one of them makes us wait;
        //    once we hold them, nobody else can take them until we commit or roll back.
        List<ShowSeat> showSeats = showSeatRepository.lockSeats(showtime.getId(), seatIds);
        if (showSeats.size() != seatIds.size()) {
            throw ApiException.badRequest(SEATS_NOT_IN_SCREEN_MESSAGE);
        }
        List<Seat> taken = showSeats.stream().filter(seat -> !seat.isAvailable()).map(ShowSeat::getSeat).toList();
        if (!taken.isEmpty()) {
            throw ApiException.conflict(alreadyBookedMessage(taken));
        }

        // 3. Write while holding the locks.
        Booking booking = bookingRepository.save(new Booking(user, showtime, seats, now));
        showSeats.forEach(seat -> seat.book(booking));
        showSeatRepository.flush();

        log.info("Booking {}: user {} booked {} for showtime {}", booking.getId(), user.getId(), booking.getSeatLabels(), showtime.getId());
        return BookingResponseDTO.from(booking);
    }

    @Transactional(readOnly = true)
    public List<BookingResponseDTO> getUserBookings(UserInfo user) {
        return bookingRepository.findAllByUserIdNewestFirst(user.getId()).stream()
                .map(BookingResponseDTO::from)
                .toList();
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public BookingResponseDTO cancelBooking(Long bookingId, UserInfo requester, Role requesterRole) {
        // Same lock order as booking: the show (shared), then the booking, then its seats.
        // The booking is loaded only by the locked read, so it reflects any cancel that committed while we waited.
        Long showtimeId = bookingRepository.findShowtimeIdById(bookingId)
                .orElseThrow(() -> ApiException.notFound(BOOKING_NOT_FOUND_MESSAGE));
        Showtime showtime = showtimeRepository.findByIdForShare(showtimeId)
                .orElseThrow(() -> ApiException.notFound(BOOKING_NOT_FOUND_MESSAGE));
        // Someone else's booking looks the same as a missing one, so ids cannot be probed.
        Booking booking = bookingRepository.findByIdForUpdate(bookingId)
                .filter(found -> canCancel(found, requester, requesterRole))
                .orElseThrow(() -> ApiException.notFound(BOOKING_NOT_FOUND_MESSAGE));

        if (booking.isCancelled()) {
            throw ApiException.conflict("This booking is already cancelled.");
        }
        LocalDateTime now = now();
        if (now.isAfter(showtime.getStartTime().minus(CANCELLATION_CUTOFF))) {
            throw ApiException.badRequest("Bookings can only be cancelled at least "
                    + CANCELLATION_CUTOFF.toHours() + " hours before the show starts.");
        }

        showSeatRepository.lockSeatsOfBooking(bookingId).forEach(ShowSeat::release);
        booking.cancelByCustomer(now);
        bookingRepository.flush();

        log.info("Booking {} cancelled by user {}", booking.getId(), requester.getId());
        return BookingResponseDTO.from(booking);
    }

    private static boolean canCancel(Booking booking, UserInfo requester, Role requesterRole) {
        boolean isOwner = booking.getUser().getId() == requester.getId();
        boolean isAdmin = requesterRole != null && ADMIN.name().equals(requesterRole.getName());
        return isOwner || isAdmin;
    }

    private static String alreadyBookedMessage(List<Seat> taken) {
        String labels = taken.stream().map(Seat::getLabel).collect(Collectors.joining(", "));
        return (taken.size() == 1 ? "Seat " + labels + " is" : "Seats " + labels + " are")
                + " already booked. Please choose other seats.";
    }

    private LocalDateTime now() {
        return LocalDateTime.now(clock);
    }
}
