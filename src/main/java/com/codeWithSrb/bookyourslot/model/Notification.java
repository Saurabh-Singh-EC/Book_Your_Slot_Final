package com.codeWithSrb.bookyourslot.model;

import com.codeWithSrb.bookyourslot.enumeration.NotificationType;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

/** A message for a user, shown in the app (e.g. "the cinema cancelled your show"). */
@Getter
@NoArgsConstructor
@Entity
@Table(
        name = "notification",
        indexes = @Index(name = "idx_notification_user_created", columnList = "fk_user_id, created_at")
)
public class Notification {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "fk_user_id", nullable = false)
    private UserInfo user;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30)
    private NotificationType type;

    @Column(nullable = false, length = 1000)
    private String message;

    /** The booking the message is about, if any. */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "fk_booking_id")
    private Booking booking;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    /** When the user marked it read; null while unread. */
    @Column(name = "read_at")
    private LocalDateTime readAt;

    public Notification(UserInfo user, NotificationType type, String message, Booking booking, LocalDateTime now) {
        this.user = user;
        this.type = type;
        this.message = message;
        this.booking = booking;
        this.createdAt = now;
    }

    public boolean isRead() {
        return readAt != null;
    }

    /** Marks it read; marking it again keeps the first time. */
    public void markRead(LocalDateTime now) {
        if (readAt == null) {
            readAt = now;
        }
    }
}
