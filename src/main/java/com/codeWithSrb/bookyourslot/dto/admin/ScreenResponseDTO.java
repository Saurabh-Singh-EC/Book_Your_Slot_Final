package com.codeWithSrb.bookyourslot.dto.admin;

import com.codeWithSrb.bookyourslot.model.Screen;

/** A screen and its seat layout, as admins see it when scheduling shows. */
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
