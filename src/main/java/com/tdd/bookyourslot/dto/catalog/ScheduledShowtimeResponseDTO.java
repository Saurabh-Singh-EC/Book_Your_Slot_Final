package com.tdd.bookyourslot.dto.catalog;

import com.tdd.bookyourslot.model.Showtime;

/** A newly scheduled showtime and its movie. The showtime must have its movie and screen loaded. */
public record ScheduledShowtimeResponseDTO(ShowtimeResponseDTO showtime, MovieResponseDTO movie) {

    public static ScheduledShowtimeResponseDTO from(Showtime showtime) {
        return new ScheduledShowtimeResponseDTO(ShowtimeResponseDTO.from(showtime), MovieResponseDTO.from(showtime.getMovie()));
    }
}
