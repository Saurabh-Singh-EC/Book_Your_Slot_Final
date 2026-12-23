package com.tdd.bookyourslot.controller;

import com.tdd.bookyourslot.dto.catalog.MovieDetailsResponseDTO;
import com.tdd.bookyourslot.dto.catalog.MovieResponseDTO;
import com.tdd.bookyourslot.service.BrowseService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/v1/movies")
public class MovieController {

    private final BrowseService browseService;

    public MovieController(BrowseService browseService) {
        this.browseService = browseService;
    }

    @GetMapping
    public List<MovieResponseDTO> nowShowing() {
        return browseService.getNowShowing();
    }

    @GetMapping("/{movieId}")
    public MovieDetailsResponseDTO movieDetails(@PathVariable Long movieId) {
        return browseService.getMovieDetails(movieId);
    }
}
