package com.tdd.bookyourslot.dto.catalog;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Builder;

@Builder
public record CreateScreenRequestDTO(
        @NotBlank(message = "Screen name is required")
        @Size(max = 100, message = "Screen name must be at most 100 characters")
        String name,

        @Min(value = 1, message = "A screen needs at least 1 row")
        @Max(value = CreateScreenRequestDTO.MAX_ROWS, message = "A screen can have at most 26 rows (A-Z)")
        int rows,

        @Min(value = 1, message = "A row needs at least 1 seat")
        @Max(value = CreateScreenRequestDTO.MAX_SEATS_PER_ROW, message = "A row can have at most 50 seats")
        int seatsPerRow) {

    public static final int MAX_ROWS = 26;
    public static final int MAX_SEATS_PER_ROW = 50;
}
