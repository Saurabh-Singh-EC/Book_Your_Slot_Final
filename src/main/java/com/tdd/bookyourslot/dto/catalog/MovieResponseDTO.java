package com.tdd.bookyourslot.dto.catalog;

import com.tdd.bookyourslot.model.Movie;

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
