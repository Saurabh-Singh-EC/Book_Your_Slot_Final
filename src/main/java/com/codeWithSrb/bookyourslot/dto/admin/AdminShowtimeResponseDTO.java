package com.codeWithSrb.bookyourslot.dto.admin;

import com.codeWithSrb.bookyourslot.enumeration.ShowtimeStatus;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** An upcoming showtime as admins see it, with how many of its seats are booked. */
public record AdminShowtimeResponseDTO(
        Long id,
        Long movieId,
        String movieTitle,
        Long screenId,
        String screenName,
        LocalDateTime startTime,
        LocalDateTime endTime,
        BigDecimal price,
        ShowtimeStatus status,
        String cancellationReason,
        Long totalSeats,
        Long bookedSeats) {
}
