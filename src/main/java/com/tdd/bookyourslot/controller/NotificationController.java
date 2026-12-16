package com.tdd.bookyourslot.controller;

import com.tdd.bookyourslot.dto.HttpResponse;
import com.tdd.bookyourslot.dto.notification.NotificationListResponseDTO;
import com.tdd.bookyourslot.security.UserDetailsImpl;
import com.tdd.bookyourslot.service.NotificationService;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

import static com.tdd.bookyourslot.util.ResponseUtils.ok;

/** The logged-in user's in-app notifications. */
@RestController
@RequestMapping("/api/v1/notifications")
public class NotificationController {

    private final NotificationService notificationService;

    public NotificationController(NotificationService notificationService) {
        this.notificationService = notificationService;
    }

    /** Newest first, with the number still unread. */
    @GetMapping
    public ResponseEntity<HttpResponse> notifications(Authentication authentication) {
        UserDetailsImpl user = (UserDetailsImpl) authentication.getPrincipal();
        NotificationListResponseDTO list = notificationService.getNotifications(user.getUserInfo());
        return ok("Notifications retrieved", Map.of("notifications", list.notifications(), "unreadCount", list.unreadCount()));
    }

    @PostMapping("/{notificationId}/read")
    public ResponseEntity<HttpResponse> markRead(@PathVariable Long notificationId, Authentication authentication) {
        UserDetailsImpl user = (UserDetailsImpl) authentication.getPrincipal();
        return ok("Notification marked as read", Map.of("notification", notificationService.markRead(notificationId, user.getUserInfo())));
    }
}
