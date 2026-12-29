package com.tdd.bookyourslot.service;

import com.tdd.bookyourslot.dto.catalog.AdminShowtimeResponseDTO;
import com.tdd.bookyourslot.dto.catalog.CreateShowtimeRequestDTO;
import com.tdd.bookyourslot.dto.catalog.ScheduledShowtimeResponseDTO;
import com.tdd.bookyourslot.exception.ApiException;
import com.tdd.bookyourslot.model.Movie;
import com.tdd.bookyourslot.model.Screen;
import com.tdd.bookyourslot.model.Showtime;
import com.tdd.bookyourslot.repository.ShowSeatRepository;
import com.tdd.bookyourslot.repository.ShowtimeRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;

import static com.tdd.bookyourslot.service.Paging.withoutSort;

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
     * Concurrent schedulings on one screen wait for each other on the screen's lock; READ COMMITTED lets the
     * overlap check see a show that was saved while waiting.
     */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public ScheduledShowtimeResponseDTO scheduleShowtime(CreateShowtimeRequestDTO request) {
        Movie movie = movieService.getMovie(request.movieId());
        if (!movie.isActive()) {
            throw ApiException.badRequest("Cannot schedule '" + movie.getTitle() + "' because the movie is not active.");
        }
        Screen screen = screenService.lockScreen(request.screenId());

        LocalDateTime start = request.startTime();
        if (!start.isAfter(LocalDateTime.now(clock))) {
            throw ApiException.badRequest("Start time must be in the future.");
        }
        LocalDateTime end = start.plusMinutes(movie.getDurationMinutes());

        if (showtimeRepository.existsOverlapping(screen.getId(), start, end)) {
            throw ApiException.conflict("Screen '" + screen.getName() + "' is not free between " + start + " and " + end + ": another showtime overlaps.");
        }

        Showtime saved = showtimeRepository.save(new Showtime(movie, screen, start, end, request.price()));
        int seats = showSeatRepository.createForShowtime(saved.getId());
        log.info("Scheduled '{}' on '{}' at {} (showtime id {}, {} seats)", movie.getTitle(), screen.getName(), start, saved.getId(), seats);
        return ScheduledShowtimeResponseDTO.from(saved);
    }

    @Transactional(readOnly = true)
    public Page<AdminShowtimeResponseDTO> getUpcomingForAdmin(Pageable pageable) {
        return showtimeRepository.findUpcomingWithSeatCounts(LocalDateTime.now(clock), withoutSort(pageable));
    }
}
