package com.codeWithSrb.bookyourslot.service;

import com.codeWithSrb.bookyourslot.dto.browse.MovieDetailsResponseDTO;
import com.codeWithSrb.bookyourslot.dto.browse.MovieResponseDTO;
import com.codeWithSrb.bookyourslot.dto.browse.SeatMapResponseDTO;
import com.codeWithSrb.bookyourslot.dto.browse.SeatMapResponseDTO.Row;
import com.codeWithSrb.bookyourslot.dto.browse.SeatMapResponseDTO.SeatStatus;
import com.codeWithSrb.bookyourslot.dto.browse.SeatMapResponseDTO.SeatView;
import com.codeWithSrb.bookyourslot.dto.browse.ShowtimeResponseDTO;
import com.codeWithSrb.bookyourslot.exception.ApiException;
import com.codeWithSrb.bookyourslot.model.Movie;
import com.codeWithSrb.bookyourslot.model.Seat;
import com.codeWithSrb.bookyourslot.model.Showtime;
import com.codeWithSrb.bookyourslot.repository.MovieRepository;
import com.codeWithSrb.bookyourslot.repository.SeatRepository;
import com.codeWithSrb.bookyourslot.repository.ShowSeatRepository;
import com.codeWithSrb.bookyourslot.repository.ShowtimeRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static com.codeWithSrb.bookyourslot.exception.ErrorMessages.SHOWTIME_NOT_FOUND;
import static com.codeWithSrb.bookyourslot.exception.ErrorMessages.MOVIE_NOT_FOUND;
import static java.util.stream.Collectors.groupingBy;
import static java.util.stream.Collectors.toList;

/**
 * Read-only queries behind the browsing screens: what's showing, a movie's showtimes, and a showtime's
 * seat map. Inactive movies, their showtimes and cancelled showtimes are hidden (not found), as if they did not exist.
 */
@Service
@Transactional(readOnly = true)
public class BrowseService {

    private final MovieRepository movieRepository;
    private final ShowtimeRepository showtimeRepository;
    private final SeatRepository seatRepository;
    private final ShowSeatRepository showSeatRepository;
    private final Clock clock;

    public BrowseService(MovieRepository movieRepository,
                         ShowtimeRepository showtimeRepository,
                         SeatRepository seatRepository,
                         ShowSeatRepository showSeatRepository,
                         Clock clock) {
        this.movieRepository = movieRepository;
        this.showtimeRepository = showtimeRepository;
        this.seatRepository = seatRepository;
        this.showSeatRepository = showSeatRepository;
        this.clock = clock;
    }

    /** Active movies that still have a showtime to book, by title. */
    public List<MovieResponseDTO> getNowShowing() {
        return movieRepository.findShowingAfter(now()).stream()
                .map(MovieResponseDTO::from)
                .toList();
    }

    /** The movie and its showtimes that have not started yet, earliest first. */
    public MovieDetailsResponseDTO getMovieDetails(Long movieId) {
        Movie movie = movieRepository.findByIdAndActiveTrue(movieId)
                .orElseThrow(() -> ApiException.notFound(MOVIE_NOT_FOUND));
        List<ShowtimeResponseDTO> showtimes = showtimeRepository.findUpcomingByMovieId(movieId, now()).stream()
                .map(ShowtimeResponseDTO::from)
                .toList();
        return new MovieDetailsResponseDTO(MovieResponseDTO.from(movie), showtimes);
    }

    /** Every seat of the showtime's screen with its status, grouped by row. */
    public SeatMapResponseDTO getSeatMap(Long showtimeId) {
        Showtime showtime = showtimeRepository.findWithMovieAndScreenById(showtimeId)
                .filter(found -> found.getMovie().isActive() && !found.isCancelled())
                .orElseThrow(() -> ApiException.notFound(SHOWTIME_NOT_FOUND));

        List<Seat> seats = seatRepository.findByScreenIdOrderByRowLabelAscSeatNumberAsc(showtime.getScreen().getId());
        Set<Long> bookedSeatIds = showSeatRepository.findBookedSeatIds(showtime.getId());

        // Seats arrive ordered by row then number; LinkedHashMap keeps that order.
        Map<String, List<Seat>> seatsByRow = seats.stream()
                .collect(groupingBy(Seat::getRowLabel, LinkedHashMap::new, toList()));
        List<Row> rows = seatsByRow.entrySet().stream()
                .map(entry -> new Row(entry.getKey(), entry.getValue().stream()
                        .map(seat -> toSeatView(seat, bookedSeatIds))
                        .toList()))
                .toList();

        int available = (int) seats.stream().filter(seat -> !bookedSeatIds.contains(seat.getId())).count();
        return new SeatMapResponseDTO(showtime.getId(), showtime.getMovie().getId(), showtime.getMovie().getTitle(),
                showtime.getScreen().getName(), showtime.getStartTime(), showtime.getEndTime(), showtime.getPrice(),
                !showtime.hasStarted(now()), seats.size(), available, rows);
    }

    private static SeatView toSeatView(Seat seat, Set<Long> bookedSeatIds) {
        SeatStatus status = bookedSeatIds.contains(seat.getId()) ? SeatStatus.BOOKED : SeatStatus.AVAILABLE;
        return new SeatView(seat.getId(), seat.getSeatNumber(), seat.getLabel(), status);
    }

    private LocalDateTime now() {
        return LocalDateTime.now(clock);
    }
}
