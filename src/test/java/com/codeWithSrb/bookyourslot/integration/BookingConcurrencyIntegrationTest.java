package com.codeWithSrb.bookyourslot.integration;

import com.codeWithSrb.bookyourslot.dto.CreateMovieRequestDTO;
import com.codeWithSrb.bookyourslot.dto.CreateScreenRequestDTO;
import com.codeWithSrb.bookyourslot.dto.CreateShowtimeRequestDTO;
import com.codeWithSrb.bookyourslot.integration.support.AbstractIntegrationTest;
import com.codeWithSrb.bookyourslot.model.Movie;
import com.codeWithSrb.bookyourslot.model.Screen;
import com.codeWithSrb.bookyourslot.model.Seat;
import com.codeWithSrb.bookyourslot.model.Showtime;
import com.codeWithSrb.bookyourslot.repository.SeatRepository;
import com.codeWithSrb.bookyourslot.service.MovieService;
import com.codeWithSrb.bookyourslot.service.ScreenService;
import com.codeWithSrb.bookyourslot.service.ShowtimeService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.*;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Many requests at the same moment, over HTTP, against the real database. Each test releases all its
 * requests together with a start gate, then checks the responses and the rows left in the database.
 */
class BookingConcurrencyIntegrationTest extends AbstractIntegrationTest {

    private static final int USERS = 20;

    @Autowired private MovieService movieService;
    @Autowired private ScreenService screenService;
    @Autowired private ShowtimeService showtimeService;
    @Autowired private SeatRepository seatRepository;
    @Autowired private Clock clock;

    private List<Seat> seats;   // one row: A1..A8
    private Showtime showtime;

    @BeforeEach
    void setUp() {
        Screen screen = screenService.createScreen(CreateScreenRequestDTO.builder()
                .name("Race screen " + UUID.randomUUID()).rows(1).seatsPerRow(8).build());
        seats = seatRepository.findByScreenIdOrderByRowLabelAscSeatNumberAsc(screen.getId());
        Movie movie = movieService.createMovie(CreateMovieRequestDTO.builder()
                .title("Race movie " + UUID.randomUUID()).durationMinutes(120).build());
        showtime = showtimeService.scheduleShowtime(CreateShowtimeRequestDTO.builder()
                .movieId(movie.getId()).screenId(screen.getId())
                .startTime(LocalDateTime.now(clock).plusDays(2).truncatedTo(ChronoUnit.HOURS))
                .price(new BigDecimal("200.00")).build());
    }

    @RepeatedTest(3)
    void exactlyOneOfManyUsersGetsTheSameSeat() throws Exception {
        List<String> tokens = newUsers(USERS);
        Long seat = seats.get(0).getId();

        List<ApiResponse> responses = runAtTheSameTime(tokens.stream()
                .<Callable<ApiResponse>>map(token -> () -> book(token, seat))
                .toList());

        assertThat(statuses(responses)).containsOnly(201, 409);
        assertThat(count(responses, 201)).isEqualTo(1);
        assertThat(count(responses, 409)).isEqualTo(USERS - 1);
        assertThat(heldBy(seat)).isEqualTo(1);
        assertThat(confirmedBookings()).isEqualTo(1);
    }

    @RepeatedTest(3)
    void overlappingRequestsNeverDoubleSellOrPartlyBook() throws Exception {
        List<String> tokens = newUsers(USERS);
        // Users ask for overlapping pairs: A1+A2, A2+A3, … A7+A8, then again from A1.
        List<Callable<ApiResponse>> requests = new ArrayList<>();
        for (int i = 0; i < USERS; i++) {
            String token = tokens.get(i);
            Long first = seats.get(i % 7).getId();
            Long second = seats.get(i % 7 + 1).getId();
            requests.add(() -> book(token, first, second));
        }

        List<ApiResponse> responses = runAtTheSameTime(requests);

        // 409 covers both "already booked" and a lost database lock race; never a 500.
        assertThat(statuses(responses)).containsOnly(201, 409);
        int confirmed = count(responses, 201);
        assertThat(confirmed).isBetween(1, 4); // 8 seats in pairs: at most 4 bookings fit
        assertThat(confirmedBookings()).isEqualTo(confirmed);
        // Every confirmed booking holds both of its seats; failed ones hold none.
        assertThat(heldSeats()).isEqualTo(2 * confirmed);
        assertThat(jdbcTemplate.queryForObject("""
                select count(*) from booking b where b.fk_showtime_id = ? and b.status = 'CONFIRMED'
                and (select count(*) from booked_seat bs where bs.fk_booking_id = b.id) <> 2""",
                Long.class, showtime.getId())).isZero();
        // No seat is held twice (the unique key guarantees it; this proves it held under load).
        assertThat(jdbcTemplate.queryForObject("""
                select count(*) from (select fk_seat_id from booked_seat where fk_showtime_id = ?
                group by fk_seat_id having count(*) > 1) duplicates""", Long.class, showtime.getId())).isZero();
    }

    @Test
    void theSameBookingIsCancelledOnlyOnce() throws Exception {
        String owner = newUsers(1).get(0);
        String adminEmail = uniqueEmail();
        register(adminEmail).assertStatus(200);
        makeAdmin(adminEmail);
        String admin = login(adminEmail, PASSWORD).json().at("/data/access_token").asText();
        long bookingId = book(owner, seats.get(0).getId(), seats.get(1).getId()).assertStatus(201)
                .json().at("/data/booking/id").asLong();

        List<ApiResponse> responses = runAtTheSameTime(List.of(
                () -> cancel(owner, bookingId), () -> cancel(admin, bookingId),
                () -> cancel(owner, bookingId), () -> cancel(admin, bookingId)));

        assertThat(count(responses, 200)).isEqualTo(1);
        assertThat(count(responses, 409)).isEqualTo(3);
        assertThat(heldSeats()).isZero();
        assertThat(jdbcTemplate.queryForObject("select status from booking where id = ?", String.class, bookingId))
                .isEqualTo("CANCELLED");
    }

    @RepeatedTest(3)
    void cancelAndRebookOfTheSameSeatStayConsistent() throws Exception {
        List<String> tokens = newUsers(2);
        String alice = tokens.get(0);
        String bob = tokens.get(1);
        Long seat = seats.get(0).getId();
        long aliceBooking = book(alice, seat).assertStatus(201).json().at("/data/booking/id").asLong();

        List<ApiResponse> responses = runAtTheSameTime(List.of(() -> cancel(alice, aliceBooking), () -> book(bob, seat)));

        assertThat(responses.get(0).status()).isEqualTo(200);
        // Bob wins only if he arrived after the cancel committed; either way the seat has at most one holder.
        assertThat(responses.get(1).status()).isIn(201, 409);
        int bobGotIt = responses.get(1).status() == 201 ? 1 : 0;
        assertThat(heldBy(seat)).isEqualTo(bobGotIt);
        assertThat(confirmedBookings()).isEqualTo(bobGotIt);
    }

    // ---- helpers ------------------------------------------------------------------------------

    /** Starts every request at once (as close as threads allow) and returns the responses in task order. */
    private static List<ApiResponse> runAtTheSameTime(List<Callable<ApiResponse>> requests) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(requests.size());
        try {
            CountDownLatch ready = new CountDownLatch(requests.size());
            CountDownLatch go = new CountDownLatch(1);
            List<Future<ApiResponse>> futures = new ArrayList<>();
            for (Callable<ApiResponse> request : requests) {
                futures.add(pool.submit(() -> {
                    ready.countDown();
                    go.await();
                    return request.call();
                }));
            }
            ready.await();
            go.countDown();
            List<ApiResponse> responses = new ArrayList<>();
            for (Future<ApiResponse> future : futures) {
                responses.add(future.get(60, TimeUnit.SECONDS));
            }
            return responses;
        } finally {
            pool.shutdownNow();
        }
    }

    private List<String> newUsers(int count) throws Exception {
        List<String> tokens = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            tokens.add(registerAndLogin(uniqueEmail()));
        }
        return tokens;
    }

    private ApiResponse book(String token, Long... seatIds) throws Exception {
        return postAs(token, "/book", Map.of("showtimeId", showtime.getId(), "seatIds", List.of(seatIds)));
    }

    private ApiResponse cancel(String token, long bookingId) throws Exception {
        return postAs(token, "/cancel", Map.of("bookingId", bookingId));
    }

    private long heldBy(Long seatId) {
        return jdbcTemplate.queryForObject("select count(*) from booked_seat where fk_showtime_id = ? and fk_seat_id = ?",
                Long.class, showtime.getId(), seatId);
    }

    private long heldSeats() {
        return jdbcTemplate.queryForObject("select count(*) from booked_seat where fk_showtime_id = ?", Long.class, showtime.getId());
    }

    private long confirmedBookings() {
        return jdbcTemplate.queryForObject("select count(*) from booking where fk_showtime_id = ? and status = 'CONFIRMED'",
                Long.class, showtime.getId());
    }

    private static List<Integer> statuses(List<ApiResponse> responses) {
        return responses.stream().map(ApiResponse::status).toList();
    }

    private static int count(List<ApiResponse> responses, int status) {
        return (int) responses.stream().filter(response -> response.status() == status).count();
    }
}
