package com.tdd.bookyourslot.dto.admin;

import com.tdd.bookyourslot.dto.browse.MovieResponseDTO;
import com.tdd.bookyourslot.dto.browse.ShowtimeResponseDTO;
import com.tdd.bookyourslot.model.Showtime;

/** A newly scheduled showtime and its movie. The showtime must have its movie and screen loaded. */
public record ScheduledShowtimeResponseDTO(ShowtimeResponseDTO showtime, MovieResponseDTO movie) {

    public static ScheduledShowtimeResponseDTO from(Showtime showtime) {
        return new ScheduledShowtimeResponseDTO(ShowtimeResponseDTO.from(showtime), MovieResponseDTO.from(showtime.getMovie()));
    }
}
