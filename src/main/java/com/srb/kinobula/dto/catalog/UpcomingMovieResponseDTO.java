package com.srb.kinobula.dto.catalog;

import com.srb.kinobula.model.Movie;

import java.time.LocalDate;
import java.time.LocalDateTime;

/** A movie that has not been shown yet, and the day of its first show. */
public record UpcomingMovieResponseDTO(MovieResponseDTO movie, LocalDate opensOn) {

    /** Used by the query in MovieRepository. */
    public UpcomingMovieResponseDTO(Movie movie, LocalDateTime firstShow) {
        this(MovieResponseDTO.from(movie), firstShow.toLocalDate());
    }
}
