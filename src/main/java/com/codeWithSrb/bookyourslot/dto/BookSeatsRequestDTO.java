package com.codeWithSrb.bookyourslot.dto;

import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/** Seats to book for one showtime. Seat ids come from the showtime's seat map. */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class BookSeatsRequestDTO {

    public static final int MAX_SEATS_PER_BOOKING = 10;

    @NotNull(message = "Showtime is required")
    private Long showtimeId;

    @NotEmpty(message = "Select at least one seat")
    @Size(max = MAX_SEATS_PER_BOOKING, message = "You can book at most " + MAX_SEATS_PER_BOOKING + " seats at a time")
    private List<@NotNull(message = "Seat id cannot be empty") Long> seatIds;
}
