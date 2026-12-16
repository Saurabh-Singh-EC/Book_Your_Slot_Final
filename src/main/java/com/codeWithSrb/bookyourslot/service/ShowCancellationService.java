package com.codeWithSrb.bookyourslot.service;

import com.codeWithSrb.bookyourslot.dto.admin.ShowCancellationResponseDTO;
import com.codeWithSrb.bookyourslot.exception.ApiException;
import com.codeWithSrb.bookyourslot.model.Booking;
import com.codeWithSrb.bookyourslot.model.Showtime;
import com.codeWithSrb.bookyourslot.repository.BookingRepository;
import com.codeWithSrb.bookyourslot.repository.ShowSeatRepository;
import com.codeWithSrb.bookyourslot.repository.ShowtimeRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;

import static com.codeWithSrb.bookyourslot.exception.ErrorMessages.SHOWTIME_NOT_FOUND;

/**
 * The cinema cancelling a show: the show is marked cancelled (kept for history), every confirmed booking is
 * cancelled with the reason, its seats are freed, and each booking's owner gets an in-app notification.
 * All of it commits together or not at all.
 *
 * <p>Concurrency: it takes the show's exclusive lock first. Bookings and customer cancellations take the
 * show's shared lock before anything else, so the cancellation waits for those in progress, and those that
 * arrive later wait for it and then see the show cancelled. While the exclusive lock is held, nobody else
 * can change the show's bookings or seats, so they need no further locks.
 */
@Service
@Slf4j
public class ShowCancellationService {

    private final ShowtimeRepository showtimeRepository;
    private final BookingRepository bookingRepository;
    private final ShowSeatRepository showSeatRepository;
    private final NotificationService notificationService;
    private final Clock clock;

    public ShowCancellationService(ShowtimeRepository showtimeRepository,
                                   BookingRepository bookingRepository,
                                   ShowSeatRepository showSeatRepository,
                                   NotificationService notificationService,
                                   Clock clock) {
        this.showtimeRepository = showtimeRepository;
        this.bookingRepository = bookingRepository;
        this.showSeatRepository = showSeatRepository;
        this.notificationService = notificationService;
        this.clock = clock;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public ShowCancellationResponseDTO cancelShowtime(Long showtimeId, String reason) {
        Showtime showtime = showtimeRepository.findByIdForUpdate(showtimeId)
                .orElseThrow(() -> ApiException.notFound(SHOWTIME_NOT_FOUND));
        if (showtime.isCancelled()) {
            throw ApiException.conflict("This show is already cancelled.");
        }
        LocalDateTime now = LocalDateTime.now(clock);
        if (showtime.hasStarted(now)) {
            throw ApiException.badRequest("This show has already started and can no longer be cancelled.");
        }

        String trimmedReason = reason.trim();
        showtime.cancel(now, trimmedReason);
        List<Booking> bookings = bookingRepository.findConfirmedByShowtimeId(showtimeId);
        for (Booking booking : bookings) {
            booking.cancelByCinema(now, trimmedReason);
            notificationService.notifyShowCancelled(booking);
        }
        int releasedSeats = showSeatRepository.releaseAllOfShowtime(showtimeId);

        log.info("Showtime {} cancelled: {} bookings cancelled, {} seats released. Reason: {}",
                showtimeId, bookings.size(), releasedSeats, trimmedReason);
        return new ShowCancellationResponseDTO(showtimeId, now, trimmedReason, bookings.size(), releasedSeats);
    }
}
