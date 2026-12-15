package com.codeWithSrb.bookyourslot.service;

import com.codeWithSrb.bookyourslot.dto.BookSeatsRequestDTO;
import com.codeWithSrb.bookyourslot.dto.BookingResponseDTO;
import com.codeWithSrb.bookyourslot.exception.ApiException;
import com.codeWithSrb.bookyourslot.model.Booking;
import com.codeWithSrb.bookyourslot.model.Role;
import com.codeWithSrb.bookyourslot.model.Seat;
import com.codeWithSrb.bookyourslot.model.Showtime;
import com.codeWithSrb.bookyourslot.model.UserInfo;
import com.codeWithSrb.bookyourslot.repository.BookedSeatRepository;
import com.codeWithSrb.bookyourslot.repository.BookingRepository;
import com.codeWithSrb.bookyourslot.repository.SeatRepository;
import com.codeWithSrb.bookyourslot.repository.ShowtimeRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;

import static com.codeWithSrb.bookyourslot.enumeration.RoleName.ADMIN;

/**
 * Booking and cancelling seats.
 *
 * <p>Rules: up to {@value BookSeatsRequestDTO#MAX_SEATS_PER_BOOKING} seats per booking, all or nothing;
 * booking closes when the show starts; cancelling closes {@link #CANCELLATION_CUTOFF} before it.
 * Only the owner or an admin can cancel.
 */
@Service
@Slf4j
public class BookingService {

    /** A booking can be cancelled up to this long before the show starts. */
    public static final Duration CANCELLATION_CUTOFF = Duration.ofHours(12);

    static final String SHOWTIME_NOT_FOUND_MESSAGE = "Showtime not found.";
    static final String BOOKING_NOT_FOUND_MESSAGE = "Booking not found.";
    static final String SEATS_JUST_TAKEN_MESSAGE = "One or more of the selected seats were just booked by someone else. Please choose again.";

    private final BookingRepository bookingRepository;
    private final BookedSeatRepository bookedSeatRepository;
    private final ShowtimeRepository showtimeRepository;
    private final SeatRepository seatRepository;
    private final Clock clock;

    public BookingService(BookingRepository bookingRepository,
                          BookedSeatRepository bookedSeatRepository,
                          ShowtimeRepository showtimeRepository,
                          SeatRepository seatRepository,
                          Clock clock) {
        this.bookingRepository = bookingRepository;
        this.bookedSeatRepository = bookedSeatRepository;
        this.showtimeRepository = showtimeRepository;
        this.seatRepository = seatRepository;
        this.clock = clock;
    }

    @Transactional
    public BookingResponseDTO bookSeats(BookSeatsRequestDTO request, UserInfo user) {
        // Sorted, so concurrent bookings insert seats in the same order and are less likely to deadlock.
        Set<Long> seatIds = new TreeSet<>(request.getSeatIds());
        if (seatIds.size() != request.getSeatIds().size()) {
            throw ApiException.badRequest("Each seat can only be selected once.");
        }

        Showtime showtime = showtimeRepository.findWithMovieAndScreenById(request.getShowtimeId())
                .filter(found -> found.getMovie().isActive())
                .orElseThrow(() -> ApiException.notFound(SHOWTIME_NOT_FOUND_MESSAGE));
        LocalDateTime now = now();
        if (showtime.hasStarted(now)) {
            throw ApiException.badRequest("This show has already started. Booking is closed.");
        }

        List<Seat> seats = seatRepository.findByScreenIdAndIdInOrderById(showtime.getScreen().getId(), seatIds);
        if (seats.size() != seatIds.size()) {
            throw ApiException.badRequest("Some of the selected seats are not in this showtime's screen.");
        }

        List<Seat> taken = bookedSeatRepository.findTakenSeats(showtime.getId(), seatIds);
        if (!taken.isEmpty()) {
            throw ApiException.conflict(alreadyBookedMessage(taken));
        }

        Booking booking = new Booking(user, showtime, seats, now);
        try {
            // Flush now so a seat taken by a concurrent request fails here, on the unique key, not at commit.
            bookingRepository.saveAndFlush(booking);
        } catch (DataIntegrityViolationException e) {
            throw ApiException.conflict(SEATS_JUST_TAKEN_MESSAGE);
        }

        log.info("Booking {}: user {} booked {} for showtime {}", booking.getId(), user.getId(), booking.getSeatLabels(), showtime.getId());
        return BookingResponseDTO.from(booking);
    }

    @Transactional(readOnly = true)
    public List<BookingResponseDTO> getUserBookings(UserInfo user) {
        return bookingRepository.findAllByUserIdNewestFirst(user.getId()).stream()
                .map(BookingResponseDTO::from)
                .toList();
    }

    @Transactional
    public BookingResponseDTO cancelBooking(Long bookingId, UserInfo requester, Role requesterRole) {
        // Someone else's booking looks the same as a missing one, so ids cannot be probed.
        Booking booking = bookingRepository.findByIdForUpdate(bookingId)
                .filter(found -> canCancel(found, requester, requesterRole))
                .orElseThrow(() -> ApiException.notFound(BOOKING_NOT_FOUND_MESSAGE));

        if (booking.isCancelled()) {
            throw ApiException.conflict("This booking is already cancelled.");
        }
        LocalDateTime now = now();
        if (now.isAfter(booking.getShowtime().getStartTime().minus(CANCELLATION_CUTOFF))) {
            throw ApiException.badRequest("Bookings can only be cancelled at least "
                    + CANCELLATION_CUTOFF.toHours() + " hours before the show starts.");
        }

        booking.cancel(now);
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
