package com.codeWithSrb.bookyourslot.service;

import com.codeWithSrb.bookyourslot.dto.CreateShowtimeRequestDTO;
import com.codeWithSrb.bookyourslot.exception.ApiException;
import com.codeWithSrb.bookyourslot.model.Movie;
import com.codeWithSrb.bookyourslot.model.Screen;
import com.codeWithSrb.bookyourslot.model.Showtime;
import com.codeWithSrb.bookyourslot.repository.ShowtimeRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;

@Service
@Slf4j
public class ShowtimeService {

    private final ShowtimeRepository showtimeRepository;
    private final MovieService movieService;
    private final ScreenService screenService;
    private final Clock clock;

    public ShowtimeService(ShowtimeRepository showtimeRepository,
                           MovieService movieService,
                           ScreenService screenService,
                           Clock clock) {
        this.showtimeRepository = showtimeRepository;
        this.movieService = movieService;
        this.screenService = screenService;
        this.clock = clock;
    }

    /**
     * Schedules a movie on a screen. Rules: the movie exists and is active, the screen exists,
     * the start time is in the future, and the screen is free for the whole duration of the movie.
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
        log.info("Scheduled '{}' on '{}' at {} (showtime id {})", movie.getTitle(), screen.getName(), start, saved.getId());
        return saved;
    }
}
