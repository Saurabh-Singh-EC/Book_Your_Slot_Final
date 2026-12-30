package com.srb.kinobula.service;

import com.srb.kinobula.dto.catalog.MovieDetailsResponseDTO;
import com.srb.kinobula.dto.catalog.MovieResponseDTO;
import com.srb.kinobula.dto.catalog.SeatMapResponseDTO.Row;
import com.srb.kinobula.dto.catalog.SeatMapResponseDTO.SeatStatus;
import com.srb.kinobula.dto.catalog.SeatMapResponseDTO.SeatView;
import com.srb.kinobula.dto.catalog.SeatMapResponseDTO;
import com.srb.kinobula.dto.catalog.ShowtimeResponseDTO;
import com.srb.kinobula.dto.catalog.UpcomingMovieResponseDTO;
import com.srb.kinobula.exception.ApiException;
import com.srb.kinobula.model.Movie;
import com.srb.kinobula.model.Seat;
import com.srb.kinobula.model.Showtime;
import com.srb.kinobula.repository.MovieRepository;
import com.srb.kinobula.repository.SeatRepository;
import com.srb.kinobula.repository.ShowSeatRepository;
import com.srb.kinobula.repository.ShowtimeRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static com.srb.kinobula.service.Paging.withoutSort;
import static com.srb.kinobula.exception.ErrorMessages.SHOWTIME_NOT_FOUND;
import static com.srb.kinobula.exception.ErrorMessages.MOVIE_NOT_FOUND;
import static java.util.stream.Collectors.groupingBy;
import static java.util.stream.Collectors.mapping;
import static java.util.stream.Collectors.toList;

/** Inactive movies, their showtimes and cancelled showtimes are hidden (not found), as if they did not exist. */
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

    public Page<MovieResponseDTO> getNowShowing(Pageable pageable) {
        return movieRepository.findShowingAfter(now(), withoutSort(pageable)).map(MovieResponseDTO::from);
    }

    /** Movies whose first show is on a later day than today (cinema time); a movie shown today is now showing. */
    public Page<UpcomingMovieResponseDTO> getUpcoming(Pageable pageable) {
        LocalDateTime startOfTomorrow = LocalDate.now(clock).plusDays(1).atStartOfDay();
        return movieRepository.findUpcoming(startOfTomorrow, withoutSort(pageable));
    }

    /** The movies with a show on that day (cinema time), each with that day's shows; shows already started are left out. */
    public List<MovieDetailsResponseDTO> getProgramme(LocalDate date) {
        List<Showtime> showtimes = showtimeRepository.findScheduledOnDay(
                date.atStartOfDay(), date.plusDays(1).atStartOfDay(), now());

        // Shows arrive grouped by movie in title order; LinkedHashMap keeps that order.
        Map<Movie, List<ShowtimeResponseDTO>> byMovie = showtimes.stream().collect(groupingBy(Showtime::getMovie,
                LinkedHashMap::new, mapping(ShowtimeResponseDTO::from, toList())));
        return byMovie.entrySet().stream()
                .map(entry -> new MovieDetailsResponseDTO(MovieResponseDTO.from(entry.getKey()), entry.getValue()))
                .toList();
    }

    public MovieDetailsResponseDTO getMovieDetails(Long movieId) {
        Movie movie = movieRepository.findByIdAndActiveTrue(movieId)
                .orElseThrow(() -> ApiException.notFound(MOVIE_NOT_FOUND));
        List<ShowtimeResponseDTO> showtimes = showtimeRepository.findUpcomingByMovieId(movieId, now()).stream()
                .map(ShowtimeResponseDTO::from)
                .toList();
        return new MovieDetailsResponseDTO(MovieResponseDTO.from(movie), showtimes);
    }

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
