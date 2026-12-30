package com.srb.kinobula.dto.catalog;

import com.srb.kinobula.model.Showtime;

/** The showtime must have its movie and screen loaded. */
public record ScheduledShowtimeResponseDTO(ShowtimeResponseDTO showtime, MovieResponseDTO movie) {

    public static ScheduledShowtimeResponseDTO from(Showtime showtime) {
        return new ScheduledShowtimeResponseDTO(ShowtimeResponseDTO.from(showtime), MovieResponseDTO.from(showtime.getMovie()));
    }
}
