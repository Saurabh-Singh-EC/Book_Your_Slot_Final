package com.codeWithSrb.bookyourslot.model;

import com.codeWithSrb.bookyourslot.enumeration.BookingStatus;
import com.codeWithSrb.bookyourslot.enumeration.CancelledBy;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Collectors;

/**
 * A user's booking of one or more seats for a showtime.
 *
 * <p>While CONFIRMED, its seats are the {@link ShowSeat} rows that point to it. Cancelling releases those
 * seats and keeps the booking itself (with its seat labels and price) as history.
 */
@Getter
@NoArgsConstructor
@Entity
@Table(
        name = "booking",
        indexes = @Index(name = "idx_booking_user_created", columnList = "fk_user_id, created_at")
)
public class Booking {

    public static final String SEAT_LABEL_SEPARATOR = ",";

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "fk_user_id", nullable = false)
    private UserInfo user;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "fk_showtime_id", nullable = false)
    private Showtime showtime;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private BookingStatus status;

    /** Seat count times the showtime's price when booked; later price changes do not affect it. */
    @Column(name = "total_price", nullable = false, precision = 10, scale = 2)
    private BigDecimal totalPrice;

    /** Labels of the booked seats, e.g. "C7,C8". Kept after cancelling, when the seats have been released. */
    @Column(name = "seat_labels", nullable = false, length = 200)
    private String seatLabels;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    @Column(name = "cancelled_at")
    private LocalDateTime cancelledAt;

    /** Set when cancelled. */
    @Enumerated(EnumType.STRING)
    @Column(name = "cancelled_by", length = 20)
    private CancelledBy cancelledBy;

    /** The cinema's reason when it cancelled the show; null for a customer's own cancellation. */
    @Column(name = "cancellation_reason", length = 500)
    private String cancellationReason;

    /** A confirmed booking of the given seats, which must all belong to the showtime's screen. */
    public Booking(UserInfo user, Showtime showtime, List<Seat> seats, LocalDateTime now) {
        this.user = user;
        this.showtime = showtime;
        this.status = BookingStatus.CONFIRMED;
        this.totalPrice = showtime.getPrice().multiply(BigDecimal.valueOf(seats.size()));
        this.seatLabels = seats.stream()
                .sorted(Comparator.comparing(Seat::getRowLabel).thenComparingInt(Seat::getSeatNumber))
                .map(Seat::getLabel)
                .collect(Collectors.joining(SEAT_LABEL_SEPARATOR));
        this.createdAt = now;
    }

    public boolean isCancelled() {
        return status == BookingStatus.CANCELLED;
    }

    public List<String> getSeatLabelList() {
        return List.of(seatLabels.split(SEAT_LABEL_SEPARATOR));
    }

    /** Cancelled by the customer (or an admin for them). Its seats are released separately, under their row locks. */
    public void cancelByCustomer(LocalDateTime now) {
        markCancelled(now, CancelledBy.CUSTOMER, null);
    }

    /** Cancelled because the cinema cancelled the show. Its seats are released separately, under the show's lock. */
    public void cancelByCinema(LocalDateTime now, String reason) {
        markCancelled(now, CancelledBy.CINEMA, reason);
    }

    private void markCancelled(LocalDateTime now, CancelledBy by, String reason) {
        this.status = BookingStatus.CANCELLED;
        this.cancelledAt = now;
        this.cancelledBy = by;
        this.cancellationReason = reason;
    }
}
