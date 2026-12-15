package com.codeWithSrb.bookyourslot.model;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * A seat held by a confirmed booking for one showtime.
 *
 * <p>The unique key on (showtime, seat) is what guarantees a seat is never sold twice, even when two
 * requests arrive at the same moment: the database rejects the second insert. The showtime is stored
 * here (and not only on the booking) so that key can exist.
 */
@Getter
@NoArgsConstructor
@Entity
@Table(
        name = "booked_seat",
        uniqueConstraints = @UniqueConstraint(name = "uk_booked_seat_showtime_seat", columnNames = {"fk_showtime_id", "fk_seat_id"})
)
public class BookedSeat {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "fk_booking_id", nullable = false)
    private Booking booking;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "fk_showtime_id", nullable = false)
    private Showtime showtime;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "fk_seat_id", nullable = false)
    private Seat seat;

    BookedSeat(Booking booking, Showtime showtime, Seat seat) {
        this.booking = booking;
        this.showtime = showtime;
        this.seat = seat;
    }
}
