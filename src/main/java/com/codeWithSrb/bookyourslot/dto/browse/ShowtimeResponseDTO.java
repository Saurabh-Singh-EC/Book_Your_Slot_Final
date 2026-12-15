package com.codeWithSrb.bookyourslot.dto.browse;

import com.codeWithSrb.bookyourslot.model.Showtime;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** One upcoming screening of a movie. The showtime must have its screen loaded. */
public record ShowtimeResponseDTO(
        Long id,
        LocalDateTime startTime,
        LocalDateTime endTime,
        Long screenId,
        String screenName,
        BigDecimal price) {

    public static ShowtimeResponseDTO from(Showtime showtime) {
        return new ShowtimeResponseDTO(showtime.getId(), showtime.getStartTime(), showtime.getEndTime(),
                showtime.getScreen().getId(), showtime.getScreen().getName(), showtime.getPrice());
    }
}
