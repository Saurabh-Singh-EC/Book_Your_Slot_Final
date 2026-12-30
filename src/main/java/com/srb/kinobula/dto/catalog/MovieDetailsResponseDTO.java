package com.srb.kinobula.dto.catalog;

import java.util.List;

public record MovieDetailsResponseDTO(MovieResponseDTO movie, List<ShowtimeResponseDTO> showtimes) {
}
