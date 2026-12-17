package com.tdd.bookyourslot.dto.catalog;

import com.tdd.bookyourslot.enumeration.ShowtimeStatus;

import java.math.BigDecimal;
import java.time.LocalDateTime;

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
