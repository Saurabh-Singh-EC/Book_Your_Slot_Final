package com.srb.kinobula.dto.catalog;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Builder;

@Builder
public record CreateMovieRequestDTO(
        @NotBlank(message = "Title is required")
        @Size(max = 200, message = "Title must be at most 200 characters")
        String title,

        @Size(max = 2000, message = "Description must be at most 2000 characters")
        String description,

        @Min(value = 1, message = "Duration must be at least 1 minute")
        @Max(value = 600, message = "Duration must be at most 600 minutes")
        int durationMinutes,

        @Size(max = 50, message = "Language must be at most 50 characters")
        String language,

        @Size(max = 10, message = "Certificate must be at most 10 characters")
        String certificate,

        @Size(max = 500, message = "Poster URL must be at most 500 characters")
        String posterUrl,

        @Size(max = 500, message = "Banner URL must be at most 500 characters")
        String bannerUrl) {
}
