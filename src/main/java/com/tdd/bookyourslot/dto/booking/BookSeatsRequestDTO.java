package com.tdd.bookyourslot.dto.booking;

import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Builder;

import java.util.List;

@Builder
public record BookSeatsRequestDTO(
        @NotNull(message = "Showtime is required")
        Long showtimeId,

        @NotEmpty(message = "Select at least one seat")
        @Size(max = BookSeatsRequestDTO.MAX_SEATS_PER_BOOKING,
                message = "You can book at most " + BookSeatsRequestDTO.MAX_SEATS_PER_BOOKING + " seats at a time")
        List<@NotNull(message = "Seat id cannot be empty") Long> seatIds) {

    public static final int MAX_SEATS_PER_BOOKING = 10;
}
