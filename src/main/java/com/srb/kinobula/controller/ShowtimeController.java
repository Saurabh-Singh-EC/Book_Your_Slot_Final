package com.srb.kinobula.controller;

import com.srb.kinobula.dto.catalog.SeatMapResponseDTO;
import com.srb.kinobula.service.BrowseService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/showtimes")
public class ShowtimeController {

    private final BrowseService browseService;

    public ShowtimeController(BrowseService browseService) {
        this.browseService = browseService;
    }

    @GetMapping("/{showtimeId}/seats")
    public SeatMapResponseDTO seatMap(@PathVariable Long showtimeId) {
        return browseService.getSeatMap(showtimeId);
    }
}
