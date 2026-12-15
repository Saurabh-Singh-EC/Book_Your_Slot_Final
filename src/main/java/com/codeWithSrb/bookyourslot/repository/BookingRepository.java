package com.codeWithSrb.bookyourslot.repository;

import com.codeWithSrb.bookyourslot.model.Booking;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface BookingRepository extends JpaRepository<Booking, Long> {

    /** The user's bookings, newest first, with showtime, movie and screen loaded. */
    @Query("select b from Booking b join fetch b.showtime s join fetch s.movie join fetch s.screen " +
            "where b.user.id = :userId order by b.createdAt desc, b.id desc")
    List<Booking> findAllByUserIdNewestFirst(@Param("userId") int userId);

    /** The booking, locked until the transaction ends, so two cancellations of it cannot interleave. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select b from Booking b where b.id = :id")
    Optional<Booking> findByIdForUpdate(@Param("id") Long id);

    /** The booking's showtime id, read without loading the booking (so a later locked read loads it fresh). */
    @Query("select b.showtime.id from Booking b where b.id = :id")
    Optional<Long> findShowtimeIdById(@Param("id") Long id);
}
