package com.srb.kinobula.dto.catalog;

import com.srb.kinobula.model.Movie;

public record MovieResponseDTO(
        Long id,
        String title,
        String description,
        int durationMinutes,
        String language,
        String certificate,
        String posterUrl,
        String bannerUrl) {

    public static MovieResponseDTO from(Movie movie) {
        return new MovieResponseDTO(movie.getId(), movie.getTitle(), movie.getDescription(), movie.getDurationMinutes(),
                movie.getLanguage(), movie.getCertificate(), movie.getPosterUrl(),
                movie.getBannerUrl());
    }
}
