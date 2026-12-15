package com.codeWithSrb.bookyourslot.controller;

import com.codeWithSrb.bookyourslot.dto.browse.MovieDetailsResponseDTO;
import com.codeWithSrb.bookyourslot.model.HttpResponse;
import com.codeWithSrb.bookyourslot.service.BrowseService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

import static com.codeWithSrb.bookyourslot.util.ResponseUtils.ok;

/** Public movie browsing: no login needed. */
@RestController
@RequestMapping("/api/v1/movies")
public class MovieController {

    private final BrowseService browseService;

    public MovieController(BrowseService browseService) {
        this.browseService = browseService;
    }

    /** Movies that still have a showtime to book. */
    @GetMapping
    public ResponseEntity<HttpResponse> nowShowing() {
        return ok("Movies retrieved", Map.of("movies", browseService.getNowShowing()));
    }

    /** A movie with its upcoming showtimes. */
    @GetMapping("/{movieId}")
    public ResponseEntity<HttpResponse> movieDetails(@PathVariable Long movieId) {
        MovieDetailsResponseDTO details = browseService.getMovieDetails(movieId);
        return ok("Movie retrieved", Map.of("movie", details.movie(), "showtimes", details.showtimes()));
    }
}
