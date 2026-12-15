package com.codeWithSrb.bookyourslot.repository;

import com.codeWithSrb.bookyourslot.model.BookedSeat;
import com.codeWithSrb.bookyourslot.model.Seat;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;
import java.util.Set;

@Repository
public interface BookedSeatRepository extends JpaRepository<BookedSeat, Long> {

    /** Ids of every seat taken for the showtime. */
    @Query("select bs.seat.id from BookedSeat bs where bs.showtime.id = :showtimeId")
    Set<Long> findSeatIdsByShowtimeId(@Param("showtimeId") Long showtimeId);

    /** Which of the given seats are already taken for the showtime. */
    @Query("select bs.seat from BookedSeat bs where bs.showtime.id = :showtimeId and bs.seat.id in :seatIds " +
            "order by bs.seat.rowLabel, bs.seat.seatNumber")
    List<Seat> findTakenSeats(@Param("showtimeId") Long showtimeId, @Param("seatIds") Collection<Long> seatIds);
}
