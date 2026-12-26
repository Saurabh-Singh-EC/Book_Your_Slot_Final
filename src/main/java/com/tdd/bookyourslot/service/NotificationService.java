package com.tdd.bookyourslot.service;

import com.tdd.bookyourslot.dto.notification.NotificationListResponseDTO;
import com.tdd.bookyourslot.dto.notification.NotificationResponseDTO;
import com.tdd.bookyourslot.enumeration.NotificationType;
import com.tdd.bookyourslot.exception.ApiException;
import com.tdd.bookyourslot.model.Booking;
import com.tdd.bookyourslot.model.Notification;
import com.tdd.bookyourslot.model.Showtime;
import com.tdd.bookyourslot.model.UserInfo;
import com.tdd.bookyourslot.repository.NotificationRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PagedModel;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

import static com.tdd.bookyourslot.service.Paging.withoutSort;

@Service
public class NotificationService {

    static final String NOTIFICATION_NOT_FOUND_MESSAGE = "Notification not found.";
    private static final DateTimeFormatter SHOW_TIME = DateTimeFormatter.ofPattern("EEE d MMM yyyy 'at' HH:mm", Locale.ENGLISH);

    private final NotificationRepository notificationRepository;
    private final Clock clock;

    public NotificationService(NotificationRepository notificationRepository, Clock clock) {
        this.notificationRepository = notificationRepository;
        this.clock = clock;
    }

    /**
     * Tells the booking's owner that the cinema cancelled the show. Runs inside the cancellation's transaction,
     * so the notification exists exactly when the cancellation does.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void notifyShowCancelled(Booking booking) {
        Showtime showtime = booking.getShowtime();
        String message = "The cinema has cancelled " + showtime.getMovie().getTitle()
                + " on " + SHOW_TIME.format(showtime.getStartTime())
                + ". Your booking for seats " + String.join(", ", booking.getSeatLabelList()) + " is cancelled."
                + " Reason: " + booking.getCancellationReason();
        notificationRepository.save(new Notification(booking.getUser(), NotificationType.SHOW_CANCELLED, message, booking,
                LocalDateTime.now(clock)));
    }

    @Transactional(readOnly = true)
    /** One page of the user's notifications, newest first, and how many of all of them are unread. */
    public NotificationListResponseDTO getNotifications(UserInfo user, Pageable pageable) {
        Page<NotificationResponseDTO> page = notificationRepository
                .findByUserIdOrderByCreatedAtDescIdDesc(user.getId(), withoutSort(pageable))
                .map(NotificationResponseDTO::from);
        return new NotificationListResponseDTO(new PagedModel<>(page), notificationRepository.countByUserIdAndReadAtIsNull(user.getId()));
    }

    /** Someone else's notification looks the same as a missing one. */
    @Transactional
    public NotificationResponseDTO markRead(Long notificationId, UserInfo user) {
        Notification notification = notificationRepository.findByIdAndUserId(notificationId, user.getId())
                .orElseThrow(() -> ApiException.notFound(NOTIFICATION_NOT_FOUND_MESSAGE));
        notification.markRead(LocalDateTime.now(clock));
        return NotificationResponseDTO.from(notification);
    }
}
