package com.codeWithSrb.bookyourslot.dto;

import jakarta.validation.constraints.*;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** Input for adding a movie. Used by the sample data loader now, and by admin endpoints later. */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CreateMovieRequestDTO {

    @NotBlank(message = "Title is required")
    @Size(max = 200, message = "Title must be at most 200 characters")
    private String title;

    @Size(max = 2000, message = "Description must be at most 2000 characters")
    private String description;

    @Min(value = 1, message = "Duration must be at least 1 minute")
    @Max(value = 600, message = "Duration must be at most 600 minutes")
    private int durationMinutes;

    @Size(max = 50, message = "Language must be at most 50 characters")
    private String language;

    @Size(max = 10, message = "Certificate must be at most 10 characters")
    private String certificate;

    @Size(max = 500, message = "Poster URL must be at most 500 characters")
    private String posterUrl;
}
