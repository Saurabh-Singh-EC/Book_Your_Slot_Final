package com.srb.kinobula.repository;

import com.srb.kinobula.dto.catalog.UpcomingMovieResponseDTO;
import com.srb.kinobula.model.Movie;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.Optional;

public interface MovieRepository extends JpaRepository<Movie, Long> {

    boolean existsByTitle(String title);

    Optional<Movie> findByIdAndActiveTrue(Long id);

    @Query("select m from Movie m where m.active = true " +
            "and exists (select s.id from Showtime s where s.movie = m and s.startTime > :now " +
            "and s.status = SCHEDULED) " +
            "order by m.title, m.id")
    Page<Movie> findShowingAfter(@Param("now") LocalDateTime now, Pageable pageable);

    /** Movies whose first scheduled show, of all time, starts at or after {@code from}: one already shown is not upcoming. */
    @Query(value = """
            select new com.srb.kinobula.dto.catalog.UpcomingMovieResponseDTO(m, min(s.startTime))
            from Movie m join Showtime s on s.movie = m
            where m.active = true and s.status = SCHEDULED
            group by m
            having min(s.startTime) >= :from
            order by min(s.startTime), m.title, m.id""",
            countQuery = """
            select count(m) from Movie m
            where m.active = true
            and (select min(s.startTime) from Showtime s where s.movie = m and s.status = SCHEDULED) >= :from""")
    Page<UpcomingMovieResponseDTO> findUpcoming(@Param("from") LocalDateTime from, Pageable pageable);
}
