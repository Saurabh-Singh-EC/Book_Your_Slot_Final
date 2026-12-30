package com.srb.kinobula.dto.booking;

import com.srb.kinobula.model.BookingStatus;
import com.srb.kinobula.model.CancelledBy;
import com.srb.kinobula.model.Booking;
import com.srb.kinobula.model.Showtime;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/** The booking's showtime must have its movie and screen loaded. */
public record BookingResponseDTO(
        Long id,
        BookingStatus status,
        Long showtimeId,
        Long movieId,
        String movieTitle,
        String screenName,
        LocalDateTime startTime,
        List<String> seats,
        BigDecimal totalPrice,
        LocalDateTime createdAt,
        LocalDateTime cancelledAt,
        CancelledBy cancelledBy,
        String cancellationReason) {

    public static BookingResponseDTO from(Booking booking) {
        Showtime showtime = booking.getShowtime();
        return new BookingResponseDTO(booking.getId(), booking.getStatus(), showtime.getId(),
                showtime.getMovie().getId(), showtime.getMovie().getTitle(), showtime.getScreen().getName(),
                showtime.getStartTime(), booking.getSeatLabelList(), booking.getTotalPrice(),
                booking.getCreatedAt(), booking.getCancelledAt(), booking.getCancelledBy(), booking.getCancellationReason());
    }
}
