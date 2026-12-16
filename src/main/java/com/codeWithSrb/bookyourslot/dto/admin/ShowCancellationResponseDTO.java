package com.codeWithSrb.bookyourslot.dto.admin;

import java.time.LocalDateTime;

/** The result of cancelling a show: how many bookings were cancelled (one notification each) and seats freed. */
public record ShowCancellationResponseDTO(
        Long showtimeId,
        LocalDateTime cancelledAt,
        String reason,
        int cancelledBookings,
        int releasedSeats) {
}
