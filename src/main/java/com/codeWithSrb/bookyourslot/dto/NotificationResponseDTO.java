package com.codeWithSrb.bookyourslot.dto;

import com.codeWithSrb.bookyourslot.enumeration.NotificationType;
import com.codeWithSrb.bookyourslot.model.Notification;

import java.time.LocalDateTime;

/** A notification as its user sees it. */
public record NotificationResponseDTO(
        Long id,
        NotificationType type,
        String message,
        Long bookingId,
        LocalDateTime createdAt,
        boolean read,
        LocalDateTime readAt) {

    public static NotificationResponseDTO from(Notification notification) {
        Long bookingId = notification.getBooking() == null ? null : notification.getBooking().getId();
        return new NotificationResponseDTO(notification.getId(), notification.getType(), notification.getMessage(),
                bookingId, notification.getCreatedAt(), notification.isRead(), notification.getReadAt());
    }
}
