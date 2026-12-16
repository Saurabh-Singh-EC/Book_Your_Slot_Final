package com.tdd.bookyourslot.dto.notification;

import java.util.List;

/** A user's notifications, newest first, and how many are still unread (e.g. for a badge). */
public record NotificationListResponseDTO(List<NotificationResponseDTO> notifications, long unreadCount) {

    public static NotificationListResponseDTO of(List<NotificationResponseDTO> notifications) {
        return new NotificationListResponseDTO(notifications, notifications.stream().filter(n -> !n.read()).count());
    }
}
