package com.codeWithSrb.bookyourslot.service;

import com.codeWithSrb.bookyourslot.dto.CreateShowtimeRequestDTO;
import com.codeWithSrb.bookyourslot.dto.admin.AdminShowtimeResponseDTO;
import com.codeWithSrb.bookyourslot.exception.ApiException;
import com.codeWithSrb.bookyourslot.model.Movie;
import com.codeWithSrb.bookyourslot.model.Screen;
import com.codeWithSrb.bookyourslot.model.Showtime;
import com.codeWithSrb.bookyourslot.repository.ShowSeatRepository;
import com.codeWithSrb.bookyourslot.repository.ShowtimeRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;

@Service
@Slf4j
public class ShowtimeService {

    private final ShowtimeRepository showtimeRepository;
    private final ShowSeatRepository showSeatRepository;
    private final MovieService movieService;
    private final ScreenService screenService;
    private final Clock clock;

    public ShowtimeService(ShowtimeRepository showtimeRepository,
                           ShowSeatRepository showSeatRepository,
                           MovieService movieService,
                           ScreenService screenService,
                           Clock clock) {
        this.showtimeRepository = showtimeRepository;
        this.showSeatRepository = showSeatRepository;
        this.movieService = movieService;
        this.screenService = screenService;
        this.clock = clock;
    }

    /**
     * Schedules a movie on a screen. Rules: the movie exists and is active, the screen exists,
     * the start time is in the future, and the screen is free for the whole duration of the movie.
     * Also creates the showtime's seats (one {@code show_seat} row per seat of the screen), which bookings lock.
     */
    @Transactional
    public Showtime scheduleShowtime(CreateShowtimeRequestDTO request) {
        Movie movie = movieService.getMovie(request.getMovieId());
        if (!movie.isActive()) {
            throw ApiException.badRequest("Cannot schedule '" + movie.getTitle() + "' because the movie is not active.");
        }
        Screen screen = screenService.getScreen(request.getScreenId());

        LocalDateTime start = request.getStartTime();
        if (!start.isAfter(LocalDateTime.now(clock))) {
            throw ApiException.badRequest("Start time must be in the future.");
        }
        LocalDateTime end = start.plusMinutes(movie.getDurationMinutes());

        if (showtimeRepository.existsOverlapping(screen.getId(), start, end)) {
            throw ApiException.conflict("Screen '" + screen.getName() + "' is not free between " + start + " and " + end + ": another showtime overlaps.");
        }

        Showtime saved = showtimeRepository.save(new Showtime(movie, screen, start, end, request.getPrice()));
        int seats = showSeatRepository.createForShowtime(saved.getId());
        log.info("Scheduled '{}' on '{}' at {} (showtime id {}, {} seats)", movie.getTitle(), screen.getName(), start, saved.getId(), seats);
        return saved;
    }

    /** Showtimes that have not started yet, scheduled or cancelled, with seat counts: the admin's view. */
    @Transactional(readOnly = true)
    public List<AdminShowtimeResponseDTO> getUpcomingForAdmin() {
        return showtimeRepository.findUpcomingWithSeatCounts(LocalDateTime.now(clock));
    }
}
