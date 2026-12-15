package com.codeWithSrb.bookyourslot.dto.browse;

import com.codeWithSrb.bookyourslot.model.Movie;

/** A movie as users see it in listings and on its details page. */
public record MovieResponseDTO(
        Long id,
        String title,
        String description,
        int durationMinutes,
        String language,
        String certificate,
        String posterUrl) {

    public static MovieResponseDTO from(Movie movie) {
        return new MovieResponseDTO(movie.getId(), movie.getTitle(), movie.getDescription(), movie.getDurationMinutes(),
                movie.getLanguage(), movie.getCertificate(), movie.getPosterUrl());
    }
}
