package com.tdd.bookyourslot.controller;

import com.tdd.bookyourslot.dto.notification.NotificationListResponseDTO;
import com.tdd.bookyourslot.dto.notification.NotificationResponseDTO;
import com.tdd.bookyourslot.security.AuthenticatedUser;
import com.tdd.bookyourslot.service.NotificationService;
import org.springframework.data.domain.Pageable;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/notifications")
public class NotificationController {

    private final NotificationService notificationService;

    public NotificationController(NotificationService notificationService) {
        this.notificationService = notificationService;
    }

    @GetMapping
    public NotificationListResponseDTO notifications(Authentication authentication, Pageable pageable) {
        AuthenticatedUser user = (AuthenticatedUser) authentication.getPrincipal();
        return notificationService.getNotifications(user.getUser(), pageable);
    }

    @PostMapping("/{notificationId}/read")
    public NotificationResponseDTO markRead(@PathVariable Long notificationId, Authentication authentication) {
        AuthenticatedUser user = (AuthenticatedUser) authentication.getPrincipal();
        return notificationService.markRead(notificationId, user.getUser());
    }
}
