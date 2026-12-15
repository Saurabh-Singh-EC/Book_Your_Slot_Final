package com.codeWithSrb.bookyourslot.repository;

import com.codeWithSrb.bookyourslot.model.Showtime;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

@Repository
public interface ShowtimeRepository extends JpaRepository<Showtime, Long> {

    /** True if the screen already has a showtime that overlaps [start, end). */
    @Query("select count(s) > 0 from Showtime s " +
            "where s.screen.id = :screenId and s.startTime < :end and s.endTime > :start")
    boolean existsOverlapping(@Param("screenId") Long screenId,
                              @Param("start") LocalDateTime start,
                              @Param("end") LocalDateTime end);

    boolean existsByScreenIdAndStartTime(Long screenId, LocalDateTime startTime);

    /** The movie's showtimes starting after {@code now}, earliest first, with their screen loaded. */
    @Query("select s from Showtime s join fetch s.screen " +
            "where s.movie.id = :movieId and s.startTime > :now order by s.startTime, s.screen.name")
    List<Showtime> findUpcomingByMovieId(@Param("movieId") Long movieId, @Param("now") LocalDateTime now);

    /** The showtime with its movie and screen loaded. */
    @Query("select s from Showtime s join fetch s.movie join fetch s.screen where s.id = :id")
    Optional<Showtime> findWithMovieAndScreenById(@Param("id") Long id);

    /**
     * The showtime with a shared lock (FOR SHARE) until the transaction ends. Any number of bookings and
     * cancellations can hold it together, so they never block each other here; a change to the showtime
     * itself (which needs an exclusive lock) waits for them, and they wait for it.
     */
    @Lock(LockModeType.PESSIMISTIC_READ)
    @Query("select s from Showtime s where s.id = :id")
    Optional<Showtime> findByIdForShare(@Param("id") Long id);
}
