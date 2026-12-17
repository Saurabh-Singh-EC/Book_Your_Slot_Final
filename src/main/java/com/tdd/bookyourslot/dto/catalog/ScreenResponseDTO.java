package com.tdd.bookyourslot.dto.catalog;

import com.tdd.bookyourslot.model.Screen;

public record ScreenResponseDTO(
        Long id,
        String name,
        Long rows,
        Integer seatsPerRow,
        Long seatCount) {

    public static ScreenResponseDTO of(Screen screen, int rows, int seatsPerRow) {
        return new ScreenResponseDTO(screen.getId(), screen.getName(), (long) rows, seatsPerRow, (long) rows * seatsPerRow);
    }
}
