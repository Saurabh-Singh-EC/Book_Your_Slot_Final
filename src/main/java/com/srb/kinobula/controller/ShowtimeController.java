package com.srb.kinobula.controller;

import com.srb.kinobula.dto.catalog.MovieDetailsResponseDTO;
import com.srb.kinobula.dto.catalog.SeatMapResponseDTO;
import com.srb.kinobula.service.BrowseService;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.List;

@RestController
@RequestMapping("/api/v1/showtimes")
public class ShowtimeController {

    private final BrowseService browseService;

    public ShowtimeController(BrowseService browseService) {
        this.browseService = browseService;
    }

    /** A day's programme, not paged: one day's movies are few. */
    @GetMapping
    public List<MovieDetailsResponseDTO> programme(@RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        return browseService.getProgramme(date);
    }

    @GetMapping("/{showtimeId}/seats")
    public SeatMapResponseDTO seatMap(@PathVariable Long showtimeId) {
        return browseService.getSeatMap(showtimeId);
    }
}
