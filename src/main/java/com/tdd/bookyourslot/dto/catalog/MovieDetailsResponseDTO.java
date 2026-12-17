package com.tdd.bookyourslot.dto.catalog;

import java.util.List;

public record MovieDetailsResponseDTO(MovieResponseDTO movie, List<ShowtimeResponseDTO> showtimes) {
}
