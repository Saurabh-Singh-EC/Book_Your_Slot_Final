package com.codeWithSrb.bookyourslot.model;

import com.codeWithSrb.bookyourslot.enumeration.BookingStatus;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Collectors;

/**
 * A user's booking of one or more seats for a showtime.
 *
 * <p>While CONFIRMED, its seats are held as {@link BookedSeat} rows. Cancelling deletes those rows, which
 * frees the seats, and keeps the booking itself (with its seat labels and price) as history.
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

    /** Labels of the booked seats, e.g. "C7,C8". Kept after cancelling, when the seat rows are gone. */
    @Column(name = "seat_labels", nullable = false, length = 200)
    private String seatLabels;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    @Column(name = "cancelled_at")
    private LocalDateTime cancelledAt;

    @OneToMany(mappedBy = "booking", cascade = CascadeType.ALL, orphanRemoval = true)
    private List<BookedSeat> seats = new ArrayList<>();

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
        seats.forEach(seat -> this.seats.add(new BookedSeat(this, showtime, seat)));
    }

    public boolean isCancelled() {
        return status == BookingStatus.CANCELLED;
    }

    public List<String> getSeatLabelList() {
        return List.of(seatLabels.split(SEAT_LABEL_SEPARATOR));
    }

    /** Marks the booking cancelled and releases its seats. */
    public void cancel(LocalDateTime now) {
        this.status = BookingStatus.CANCELLED;
        this.cancelledAt = now;
        this.seats.clear();
    }
}
