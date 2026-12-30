package com.srb.kinobula.dto.notification;

import com.srb.kinobula.model.NotificationType;
import com.srb.kinobula.model.Notification;

import java.time.LocalDateTime;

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
