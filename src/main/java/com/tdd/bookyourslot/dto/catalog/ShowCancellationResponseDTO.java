package com.tdd.bookyourslot.dto.catalog;

import java.time.LocalDateTime;

public record ShowCancellationResponseDTO(
        Long showtimeId,
        LocalDateTime cancelledAt,
        String reason,
        int cancelledBookings,
        int releasedSeats) {
}
