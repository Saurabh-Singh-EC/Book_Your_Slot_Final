package com.tdd.bookyourslot.repository;

import com.tdd.bookyourslot.model.Booking;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

public interface BookingRepository extends JpaRepository<Booking, Long> {

    @Query(value = "select b from Booking b join fetch b.showtime s join fetch s.movie join fetch s.screen " +
            "where b.user.id = :userId order by b.createdAt desc, b.id desc",
            countQuery = "select count(b) from Booking b where b.user.id = :userId")
    Page<Booking> findAllByUserIdNewestFirst(@Param("userId") Long userId, Pageable pageable);

    /** The booking, locked until the transaction ends, so two cancellations of it cannot interleave. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select b from Booking b where b.id = :id")
    Optional<Booking> findByIdForUpdate(@Param("id") Long id);

    /** The show's confirmed bookings. Call only while holding the show's exclusive lock, so none can change meanwhile. */
    @Query("select b from Booking b where b.showtime.id = :showtimeId " +
            "and b.status = CONFIRMED order by b.id")
    List<Booking> findConfirmedByShowtimeId(@Param("showtimeId") Long showtimeId);

    /**
     * The user's confirmed bookings of shows starting at or after {@code earliestStart}, ordered by show, so cancelling
     * them one by one takes the shows' locks in a fixed order.
     */
    @Query("select b.id from Booking b where b.user.id = :userId and b.status = CONFIRMED " +
            "and b.showtime.startTime >= :earliestStart order by b.showtime.id, b.id")
    List<Long> findConfirmedIdsOfUserStartingFrom(@Param("userId") Long userId, @Param("earliestStart") LocalDateTime earliestStart);

    /** The booking's showtime id, read without loading the booking (so a later locked read loads it fresh). */
    @Query("select b.showtime.id from Booking b where b.id = :id")
    Optional<Long> findShowtimeIdById(@Param("id") Long id);
}
