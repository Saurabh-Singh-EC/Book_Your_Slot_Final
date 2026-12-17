package com.tdd.bookyourslot.dto.booking;

import java.time.LocalDateTime;

public record ShowCancellationResponseDTO(
        Long showtimeId,
        LocalDateTime cancelledAt,
        String reason,
        int cancelledBookings,
        int releasedSeats) {
}
