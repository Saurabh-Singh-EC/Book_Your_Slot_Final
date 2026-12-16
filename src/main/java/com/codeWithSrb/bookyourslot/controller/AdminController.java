package com.codeWithSrb.bookyourslot.controller;

import com.codeWithSrb.bookyourslot.dto.CreateMovieRequestDTO;
import com.codeWithSrb.bookyourslot.dto.CreateScreenRequestDTO;
import com.codeWithSrb.bookyourslot.dto.CreateShowtimeRequestDTO;
import com.codeWithSrb.bookyourslot.dto.admin.ScreenResponseDTO;
import com.codeWithSrb.bookyourslot.dto.browse.MovieResponseDTO;
import com.codeWithSrb.bookyourslot.dto.browse.ShowtimeResponseDTO;
import com.codeWithSrb.bookyourslot.model.HttpResponse;
import com.codeWithSrb.bookyourslot.model.Screen;
import com.codeWithSrb.bookyourslot.model.Showtime;
import com.codeWithSrb.bookyourslot.service.MovieService;
import com.codeWithSrb.bookyourslot.service.ScreenService;
import com.codeWithSrb.bookyourslot.service.ShowtimeService;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

import static com.codeWithSrb.bookyourslot.util.ResponseUtils.created;
import static com.codeWithSrb.bookyourslot.util.ResponseUtils.ok;

/**
 * Managing the catalogue: movies, screens and showtimes. Admins only (see SecurityConfiguration).
 * Showtimes cannot be edited: a show either takes place as scheduled or is cancelled.
 */
@RestController
@RequestMapping("/api/v1/admin")
public class AdminController {

    private final MovieService movieService;
    private final ScreenService screenService;
    private final ShowtimeService showtimeService;

    public AdminController(MovieService movieService, ScreenService screenService, ShowtimeService showtimeService) {
        this.movieService = movieService;
        this.screenService = screenService;
        this.showtimeService = showtimeService;
    }

    @PostMapping("/movies")
    public ResponseEntity<HttpResponse> createMovie(@RequestBody @Valid CreateMovieRequestDTO request) {
        return created("Movie created", Map.of("movie", MovieResponseDTO.from(movieService.createMovie(request))));
    }

    /** Creates the screen with all its seats. */
    @PostMapping("/screens")
    public ResponseEntity<HttpResponse> createScreen(@RequestBody @Valid CreateScreenRequestDTO request) {
        Screen screen = screenService.createScreen(request);
        return created("Screen created", Map.of("screen", ScreenResponseDTO.of(screen, request.getRows(), request.getSeatsPerRow())));
    }

    @GetMapping("/screens")
    public ResponseEntity<HttpResponse> listScreens() {
        return ok("Screens retrieved", Map.of("screens", screenService.listScreens()));
    }

    /** Schedules a movie on a screen; its seats open for booking straight away. */
    @PostMapping("/showtimes")
    public ResponseEntity<HttpResponse> scheduleShowtime(@RequestBody @Valid CreateShowtimeRequestDTO request) {
        Showtime showtime = showtimeService.scheduleShowtime(request);
        return created("Showtime scheduled", Map.of(
                "showtime", ShowtimeResponseDTO.from(showtime),
                "movie", MovieResponseDTO.from(showtime.getMovie())));
    }
}
