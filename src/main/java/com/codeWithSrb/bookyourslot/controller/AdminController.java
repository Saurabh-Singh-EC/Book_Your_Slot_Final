package com.codeWithSrb.bookyourslot.controller;

import com.codeWithSrb.bookyourslot.dto.CreateMovieRequestDTO;
import com.codeWithSrb.bookyourslot.dto.CreateScreenRequestDTO;
import com.codeWithSrb.bookyourslot.dto.CreateShowtimeRequestDTO;
import com.codeWithSrb.bookyourslot.dto.admin.CancelShowtimeRequestDTO;
import com.codeWithSrb.bookyourslot.dto.admin.ScreenResponseDTO;
import com.codeWithSrb.bookyourslot.dto.browse.MovieResponseDTO;
import com.codeWithSrb.bookyourslot.dto.browse.ShowtimeResponseDTO;
import com.codeWithSrb.bookyourslot.model.HttpResponse;
import com.codeWithSrb.bookyourslot.model.Screen;
import com.codeWithSrb.bookyourslot.model.Showtime;
import com.codeWithSrb.bookyourslot.service.MovieService;
import com.codeWithSrb.bookyourslot.service.ScreenService;
import com.codeWithSrb.bookyourslot.service.ShowCancellationService;
import com.codeWithSrb.bookyourslot.service.ShowtimeService;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

import static com.codeWithSrb.bookyourslot.util.ResponseUtils.created;
import static com.codeWithSrb.bookyourslot.util.ResponseUtils.ok;

/**
 * Managing the catalogue: movies, screens and showtimes, and cancelling shows. Admins only (see SecurityConfiguration).
 * Showtimes cannot be edited: a show either takes place as scheduled or is cancelled.
 */
@RestController
@RequestMapping("/api/v1/admin")
public class AdminController {

    private final MovieService movieService;
    private final ScreenService screenService;
    private final ShowtimeService showtimeService;
    private final ShowCancellationService showCancellationService;

    public AdminController(MovieService movieService,
                           ScreenService screenService,
                           ShowtimeService showtimeService,
                           ShowCancellationService showCancellationService) {
        this.movieService = movieService;
        this.screenService = screenService;
        this.showtimeService = showtimeService;
        this.showCancellationService = showCancellationService;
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

    /** Upcoming showtimes, scheduled or cancelled, with how many seats are booked. */
    @GetMapping("/showtimes")
    public ResponseEntity<HttpResponse> listShowtimes() {
        return ok("Showtimes retrieved", Map.of("showtimes", showtimeService.getUpcomingForAdmin()));
    }

    /** Schedules a movie on a screen; its seats open for booking straight away. */
    @PostMapping("/showtimes")
    public ResponseEntity<HttpResponse> scheduleShowtime(@RequestBody @Valid CreateShowtimeRequestDTO request) {
        Showtime showtime = showtimeService.scheduleShowtime(request);
        return created("Showtime scheduled", Map.of(
                "showtime", ShowtimeResponseDTO.from(showtime),
                "movie", MovieResponseDTO.from(showtime.getMovie())));
    }

    /** Cancels the show and all its bookings; each customer is notified with the reason. */
    @PostMapping("/showtimes/{showtimeId}/cancel")
    public ResponseEntity<HttpResponse> cancelShowtime(@PathVariable Long showtimeId,
                                                       @RequestBody @Valid CancelShowtimeRequestDTO request) {
        return ok("Showtime cancelled", Map.of("cancellation", showCancellationService.cancelShowtime(showtimeId, request.getReason())));
    }
}
