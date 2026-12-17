package com.tdd.bookyourslot.dto.catalog;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/** Seats grouped by row, so a UI can draw the map directly. {@code bookable} is false once the show has started. */
public record SeatMapResponseDTO(
        Long showtimeId,
        Long movieId,
        String movieTitle,
        String screenName,
        LocalDateTime startTime,
        LocalDateTime endTime,
        BigDecimal price,
        boolean bookable,
        int totalSeats,
        int availableSeats,
        List<Row> rows) {

    public record Row(String row, List<SeatView> seats) {
    }

    /** {@code id} is what a booking request sends; {@code label} (e.g. "C7") is what users see. */
    public record SeatView(Long id, int number, String label, SeatStatus status) {
    }

    public enum SeatStatus {
        AVAILABLE,
        BOOKED
    }
}
