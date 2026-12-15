package com.codeWithSrb.bookyourslot.model;

import com.codeWithSrb.bookyourslot.enumeration.ShowSeatStatus;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * One seat for one showtime: the unit that is booked and locked.
 *
 * <p>Every showtime gets one row per seat of its screen when it is scheduled. Booking locks only the
 * rows of the chosen seats ({@code SELECT … FOR UPDATE}), so people booking different seats of the
 * same show never wait for each other. The unique key keeps exactly one row per (showtime, seat).
 *
 * <p>Change a row only while holding its lock (see {@code ShowSeatRepository.lockSeats} and
 * {@code lockSeatsOfBooking}): the lock is the only thing that keeps two bookings from taking the same seat.
 */
@Getter
@NoArgsConstructor
@Entity
@Table(
        name = "show_seat",
        uniqueConstraints = @UniqueConstraint(name = "uk_show_seat_showtime_seat", columnNames = {"fk_showtime_id", "fk_seat_id"}),
        indexes = @Index(name = "idx_show_seat_booking", columnList = "fk_booking_id")
)
public class ShowSeat {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "fk_showtime_id", nullable = false)
    private Showtime showtime;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "fk_seat_id", nullable = false)
    private Seat seat;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private ShowSeatStatus status = ShowSeatStatus.AVAILABLE;

    /** The confirmed booking holding this seat; null while the seat is available. */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "fk_booking_id")
    private Booking booking;

    public ShowSeat(Showtime showtime, Seat seat) {
        this.showtime = showtime;
        this.seat = seat;
    }

    public boolean isAvailable() {
        return status == ShowSeatStatus.AVAILABLE;
    }

    public void book(Booking booking) {
        if (!isAvailable()) {
            throw new IllegalStateException("Seat " + seat.getLabel() + " is not available.");
        }
        this.status = ShowSeatStatus.BOOKED;
        this.booking = booking;
    }

    public void release() {
        this.status = ShowSeatStatus.AVAILABLE;
        this.booking = null;
    }
}
