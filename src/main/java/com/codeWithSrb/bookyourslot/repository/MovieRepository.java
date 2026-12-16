package com.codeWithSrb.bookyourslot.repository;

import com.codeWithSrb.bookyourslot.model.Movie;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

public interface MovieRepository extends JpaRepository<Movie, Long> {

    Optional<Movie> findByTitle(String title);

    boolean existsByTitle(String title);

    Optional<Movie> findByIdAndActiveTrue(Long id);

    /** Active movies with at least one scheduled showtime starting after {@code now}, by title. */
    @Query("select m from Movie m where m.active = true " +
            "and exists (select s.id from Showtime s where s.movie = m and s.startTime > :now " +
            "and s.status = SCHEDULED) " +
            "order by m.title")
    List<Movie> findShowingAfter(@Param("now") LocalDateTime now);
}
