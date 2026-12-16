package com.codeWithSrb.bookyourslot.service;

import com.codeWithSrb.bookyourslot.dto.NotificationListResponseDTO;
import com.codeWithSrb.bookyourslot.dto.NotificationResponseDTO;
import com.codeWithSrb.bookyourslot.enumeration.NotificationType;
import com.codeWithSrb.bookyourslot.exception.ApiException;
import com.codeWithSrb.bookyourslot.model.Booking;
import com.codeWithSrb.bookyourslot.model.Notification;
import com.codeWithSrb.bookyourslot.model.Showtime;
import com.codeWithSrb.bookyourslot.model.UserInfo;
import com.codeWithSrb.bookyourslot.repository.NotificationRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/** In-app notifications: creating them, listing a user's, and marking them read. */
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

    /** The user's notifications, newest first, with the unread count. */
    @Transactional(readOnly = true)
    public NotificationListResponseDTO getNotifications(UserInfo user) {
        return NotificationListResponseDTO.of(notificationRepository.findByUserIdOrderByCreatedAtDescIdDesc(user.getId()).stream()
                .map(NotificationResponseDTO::from)
                .toList());
    }

    /** Marks one of the user's notifications read. Someone else's looks the same as a missing one. */
    @Transactional
    public NotificationResponseDTO markRead(Long notificationId, UserInfo user) {
        Notification notification = notificationRepository.findByIdAndUserId(notificationId, user.getId())
                .orElseThrow(() -> ApiException.notFound(NOTIFICATION_NOT_FOUND_MESSAGE));
        notification.markRead(LocalDateTime.now(clock));
        return NotificationResponseDTO.from(notification);
    }
}
