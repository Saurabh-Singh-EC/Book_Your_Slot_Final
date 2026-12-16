package com.codeWithSrb.bookyourslot.repository;

import com.codeWithSrb.bookyourslot.model.ShowSeat;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Set;

public interface ShowSeatRepository extends JpaRepository<ShowSeat, Long> {

    /**
     * The given seats of the showtime, locked (FOR UPDATE) until the transaction ends. Only these rows are
     * locked: other seats of the same show stay free for other bookings. Rows are locked in seat-id order,
     * the same order every caller uses, so two bookings can never wait on each other in a circle.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select ss from ShowSeat ss where ss.showtime.id = :showtimeId and ss.seat.id in :seatIds order by ss.seat.id")
    List<ShowSeat> lockSeats(@Param("showtimeId") Long showtimeId, @Param("seatIds") Collection<Long> seatIds);

    /** The seats held by the booking, locked in seat-id order. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select ss from ShowSeat ss where ss.booking.id = :bookingId order by ss.seat.id")
    List<ShowSeat> lockSeatsOfBooking(@Param("bookingId") Long bookingId);

    /** Ids of the seats booked for the showtime. A plain read: it never waits for locks. */
    @Query("select ss.seat.id from ShowSeat ss where ss.showtime.id = :showtimeId " +
            "and ss.status = BOOKED")
    Set<Long> findBookedSeatIds(@Param("showtimeId") Long showtimeId);

    /** Frees every booked seat of the showtime. Call only while holding the show's exclusive lock. */
    @Modifying(flushAutomatically = true)
    @Query("update ShowSeat ss set ss.status = AVAILABLE, " +
            "ss.booking = null where ss.showtime.id = :showtimeId " +
            "and ss.status = BOOKED")
    int releaseAllOfShowtime(@Param("showtimeId") Long showtimeId);

    /** Creates an AVAILABLE row for every seat of the showtime's screen, in one statement. */
    @Modifying
    @Query(nativeQuery = true, value = """
            insert into show_seat (fk_showtime_id, fk_seat_id, status)
            select s.id, seat.id, 'AVAILABLE'
            from showtime s join seat on seat.fk_screen_id = s.fk_screen_id
            where s.id = :showtimeId""")
    int createForShowtime(@Param("showtimeId") Long showtimeId);
}
