package com.tdd.bookyourslot.dto.notification;

import org.springframework.data.web.PagedModel;

/** One page of the user's notifications, and the number of unread ones among all of them (not only this page). */
public record NotificationListResponseDTO(PagedModel<NotificationResponseDTO> notifications, long unreadCount) {
}
