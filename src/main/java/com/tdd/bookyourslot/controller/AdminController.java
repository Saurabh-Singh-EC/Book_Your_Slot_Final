package com.tdd.bookyourslot.controller;

import com.tdd.bookyourslot.dto.booking.CancelShowtimeRequestDTO;
import com.tdd.bookyourslot.dto.booking.ShowCancellationResponseDTO;
import com.tdd.bookyourslot.dto.catalog.AdminShowtimeResponseDTO;
import com.tdd.bookyourslot.dto.catalog.CreateMovieRequestDTO;
import com.tdd.bookyourslot.dto.catalog.CreateScreenRequestDTO;
import com.tdd.bookyourslot.dto.catalog.CreateShowtimeRequestDTO;
import com.tdd.bookyourslot.dto.catalog.MovieResponseDTO;
import com.tdd.bookyourslot.dto.catalog.ScheduledShowtimeResponseDTO;
import com.tdd.bookyourslot.dto.catalog.ScreenResponseDTO;
import com.tdd.bookyourslot.service.MovieService;
import com.tdd.bookyourslot.service.ScreenService;
import com.tdd.bookyourslot.service.ShowCancellationService;
import com.tdd.bookyourslot.service.ShowtimeService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PagedModel;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/** Admins only. A showtime is never edited: it runs as scheduled or is cancelled. */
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
    @ResponseStatus(HttpStatus.CREATED)
    public MovieResponseDTO createMovie(@RequestBody @Valid CreateMovieRequestDTO request) {
        return movieService.createMovie(request);
    }

    @PostMapping("/screens")
    @ResponseStatus(HttpStatus.CREATED)
    public ScreenResponseDTO createScreen(@RequestBody @Valid CreateScreenRequestDTO request) {
        return screenService.createScreen(request);
    }

    @GetMapping("/screens")
    public List<ScreenResponseDTO> listScreens() {
        return screenService.listScreens();
    }

    @GetMapping("/showtimes")
    public PagedModel<AdminShowtimeResponseDTO> listShowtimes(Pageable pageable) {
        return new PagedModel<>(showtimeService.getUpcomingForAdmin(pageable));
    }

    @PostMapping("/showtimes")
    @ResponseStatus(HttpStatus.CREATED)
    public ScheduledShowtimeResponseDTO scheduleShowtime(@RequestBody @Valid CreateShowtimeRequestDTO request) {
        return showtimeService.scheduleShowtime(request);
    }

    @PostMapping("/showtimes/{showtimeId}/cancel")
    public ShowCancellationResponseDTO cancelShowtime(@PathVariable Long showtimeId,
                                                      @RequestBody @Valid CancelShowtimeRequestDTO request) {
        return showCancellationService.cancelShowtime(showtimeId, request.getReason());
    }
}
