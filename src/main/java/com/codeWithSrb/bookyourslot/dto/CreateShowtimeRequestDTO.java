package com.codeWithSrb.bookyourslot.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Future;
import jakarta.validation.constraints.NotNull;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** Input for scheduling a movie on a screen. The end time is worked out from the movie's duration. */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CreateShowtimeRequestDTO {

    @NotNull(message = "Movie is required")
    private Long movieId;

    @NotNull(message = "Screen is required")
    private Long screenId;

    @NotNull(message = "Start time is required")
    @Future(message = "Start time must be in the future")
    private LocalDateTime startTime;

    @NotNull(message = "Price is required")
    @DecimalMin(value = "0.00", message = "Price cannot be negative")
    private BigDecimal price;
}
