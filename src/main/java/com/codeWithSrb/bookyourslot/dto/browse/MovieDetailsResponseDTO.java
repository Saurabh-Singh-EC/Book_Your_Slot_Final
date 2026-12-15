package com.codeWithSrb.bookyourslot.dto.browse;

import java.util.List;

/** A movie and its upcoming showtimes, earliest first. */
public record MovieDetailsResponseDTO(MovieResponseDTO movie, List<ShowtimeResponseDTO> showtimes) {
}
