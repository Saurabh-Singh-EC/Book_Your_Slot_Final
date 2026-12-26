package com.tdd.bookyourslot.repository;

import com.tdd.bookyourslot.model.Movie;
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
}
