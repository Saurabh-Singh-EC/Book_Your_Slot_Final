package com.codeWithSrb.bookyourslot.repository;

import com.codeWithSrb.bookyourslot.dto.admin.AdminShowtimeResponseDTO;
import com.codeWithSrb.bookyourslot.model.Showtime;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

public interface ShowtimeRepository extends JpaRepository<Showtime, Long> {

    /** True if the screen already has a scheduled (not cancelled) showtime that overlaps [start, end). */
    @Query("select count(s) > 0 from Showtime s " +
            "where s.screen.id = :screenId and s.startTime < :end and s.endTime > :start " +
            "and s.status = SCHEDULED")
    boolean existsOverlapping(@Param("screenId") Long screenId,
                              @Param("start") LocalDateTime start,
                              @Param("end") LocalDateTime end);

    boolean existsByScreenIdAndStartTime(Long screenId, LocalDateTime startTime);

    /** The movie's scheduled showtimes starting after {@code now}, earliest first, with their screen loaded. */
    @Query("select s from Showtime s join fetch s.screen " +
            "where s.movie.id = :movieId and s.startTime > :now " +
            "and s.status = SCHEDULED " +
            "order by s.startTime, s.screen.name")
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

    /**
     * The showtime with an exclusive lock (FOR UPDATE) until the transaction ends, for changing the show itself.
     * It waits for the bookings and cancellations in progress (they hold the shared lock), and new ones wait for it.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from Showtime s where s.id = :id")
    Optional<Showtime> findByIdForUpdate(@Param("id") Long id);

    /** Showtimes starting after {@code now}, scheduled or cancelled, with seat counts, earliest first. */
    @Query("""
            select new com.codeWithSrb.bookyourslot.dto.admin.AdminShowtimeResponseDTO(
                s.id, m.id, m.title, sc.id, sc.name, s.startTime, s.endTime, s.price, s.status, s.cancellationReason,
                count(ss),
                sum(case when ss.status = BOOKED then 1 else 0 end))
            from Showtime s join s.movie m join s.screen sc left join ShowSeat ss on ss.showtime = s
            where s.startTime > :now
            group by s.id, m.id, m.title, sc.id, sc.name, s.startTime, s.endTime, s.price, s.status, s.cancellationReason
            order by s.startTime, sc.name""")
    List<AdminShowtimeResponseDTO> findUpcomingWithSeatCounts(@Param("now") LocalDateTime now);
}
