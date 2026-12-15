package com.codeWithSrb.bookyourslot.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** Input for adding a screen with a rectangular seat layout: rows A, B, C… each with seats 1..seatsPerRow. */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CreateScreenRequestDTO {

    public static final int MAX_ROWS = 26;
    public static final int MAX_SEATS_PER_ROW = 50;

    @NotBlank(message = "Screen name is required")
    @Size(max = 100, message = "Screen name must be at most 100 characters")
    private String name;

    @Min(value = 1, message = "A screen needs at least 1 row")
    @Max(value = MAX_ROWS, message = "A screen can have at most 26 rows (A-Z)")
    private int rows;

    @Min(value = 1, message = "A row needs at least 1 seat")
    @Max(value = MAX_SEATS_PER_ROW, message = "A row can have at most 50 seats")
    private int seatsPerRow;
}
