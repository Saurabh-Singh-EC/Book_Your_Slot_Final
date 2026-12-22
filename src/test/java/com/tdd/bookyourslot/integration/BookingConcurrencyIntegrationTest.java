package com.tdd.bookyourslot.integration;

import com.tdd.bookyourslot.dto.catalog.CreateMovieRequestDTO;
import com.tdd.bookyourslot.dto.catalog.CreateScreenRequestDTO;
import com.tdd.bookyourslot.dto.catalog.CreateShowtimeRequestDTO;
import com.tdd.bookyourslot.dto.catalog.MovieResponseDTO;
import com.tdd.bookyourslot.dto.catalog.ScreenResponseDTO;
import com.tdd.bookyourslot.dto.catalog.ShowtimeResponseDTO;
import com.tdd.bookyourslot.integration.support.AbstractIntegrationTest;
import com.tdd.bookyourslot.model.Seat;
import com.tdd.bookyourslot.repository.SeatRepository;
import com.tdd.bookyourslot.service.MovieService;
import com.tdd.bookyourslot.service.ScreenService;
import com.tdd.bookyourslot.service.ShowtimeService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.RepetitionInfo;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import javax.sql.DataSource;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.concurrent.*;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

/**
 * Booking and cancelling under concurrency, over HTTP, against the real database.
 *
 * <p>Two kinds of test:
 * <ul>
 *   <li><b>Races</b>: many requests released at the same moment by a start gate; then the responses and
 *       the rows left in the database are checked against the invariants (see {@link #assertConsistent}).</li>
 *   <li><b>Blocking</b>: a {@link HeldLock} holds, on its own connection, exactly the locks a slow booking
 *       (or a future admin change) would hold, and a real request shows whether it waits. A request that
 *       is wrongly blocked runs into the 5-second lock limit and gets 409, so "201 within 3 seconds" means
 *       it was not blocked at all.</li>
 * </ul>
 */
class BookingConcurrencyIntegrationTest extends AbstractIntegrationTest {

    private static final int USERS = 20;
    private static final String ALREADY_BOOKED = "already booked";
    private static final String BUSY = "The booking is being processed by another user. Please try again.";
    private static final Duration NOT_BLOCKED = Duration.ofSeconds(3);

    /** Users are expensive to create (password hashing), so the race users are shared by all tests. */
    private static final List<String> TOKENS = new ArrayList<>();
    private static String adminToken;

    @Autowired private MovieService movieService;
    @Autowired private ScreenService screenService;
    @Autowired private ShowtimeService showtimeService;
    @Autowired private SeatRepository seatRepository;
    @Autowired private DataSource dataSource;
    @Autowired private Clock clock;

    private MovieResponseDTO movie;
    private ScreenResponseDTO screen;
    private List<Seat> seats;   // one row: A1..A8
    private ShowtimeResponseDTO showtime;  // two days ahead
    private ShowtimeResponseDTO otherShow; // same screen and seats, later the same day

    @BeforeEach
    void setUp() throws Exception {
        if (TOKENS.isEmpty()) {
            for (int i = 0; i < USERS; i++) {
                TOKENS.add(registerAndLogin(uniqueEmail()));
            }
            adminToken = registerAdminAndLogin();
        }
        screen = screenService.createScreen(CreateScreenRequestDTO.builder()
                .name("Race screen " + UUID.randomUUID()).rows(1).seatsPerRow(8).build());
        seats = seatRepository.findByScreenIdOrderByRowLabelAscSeatNumberAsc(screen.id());
        movie = movieService.createMovie(CreateMovieRequestDTO.builder()
                .title("Race movie " + UUID.randomUUID()).durationMinutes(120).build());
        LocalDateTime start = LocalDateTime.now(clock).plusDays(2).truncatedTo(ChronoUnit.DAYS).withHour(10);
        showtime = schedule(start);
        otherShow = schedule(start.plusHours(4));
    }

    // ==== races on the same show ====================================================================

    @Nested
    class SameShowRaces {

        @RepeatedTest(3)
        void exactlyOneOfManyUsersGetsTheSameSeat() throws Exception {
            List<ApiResponse> responses = runAtTheSameTime(TOKENS.stream()
                    .<Callable<ApiResponse>>map(token -> () -> book(token, showtime, "A1"))
                    .toList());

            assertThat(count(responses, 201)).isEqualTo(1);
            assertAllConflictsAreAlreadyBooked(responses, USERS - 1);
            assertThat(seatStatus(showtime, "A1")).isEqualTo("BOOKED");
            assertConsistent(showtime, responses);
        }

        @RepeatedTest(3)
        void overlappingPairsNeverDoubleSellPartlyBookOrDeadlock() throws Exception {
            // A1+A2, A2+A3, … A7+A8, then again from A1.
            List<Callable<ApiResponse>> requests = new ArrayList<>();
            for (int i = 0; i < USERS; i++) {
                String token = TOKENS.get(i);
                String first = "A" + (i % 7 + 1), second = "A" + (i % 7 + 2);
                requests.add(() -> book(token, showtime, first, second));
            }

            List<ApiResponse> responses = runAtTheSameTime(requests);

            int confirmed = count(responses, 201);
            assertThat(confirmed).isBetween(1, 4); // 8 seats in pairs: at most 4 bookings fit
            assertAllConflictsAreAlreadyBooked(responses, USERS - confirmed);
            assertConsistent(showtime, responses);
        }

        @RepeatedTest(3)
        void randomOverlappingSelectionsStayConsistent(RepetitionInfo repetition) throws Exception {
            Random random = new Random(42 + repetition.getCurrentRepetition());
            List<Callable<ApiResponse>> requests = new ArrayList<>();
            for (String token : TOKENS) {
                List<String> labels = randomSeats(random, 1 + random.nextInt(3));
                requests.add(() -> book(token, showtime, labels.toArray(String[]::new)));
            }

            List<ApiResponse> responses = runAtTheSameTime(requests);

            assertThat(count(responses, 201)).isPositive();
            assertAllConflictsAreAlreadyBooked(responses, USERS - count(responses, 201));
            assertConsistent(showtime, responses);
        }

        @Test
        void differentSeatsOfTheSameShowAllSucceedTogether() throws Exception {
            List<Callable<ApiResponse>> requests = new ArrayList<>();
            for (int i = 0; i < 8; i++) {
                String token = TOKENS.get(i), seat = "A" + (i + 1);
                requests.add(() -> book(token, showtime, seat));
            }

            List<ApiResponse> responses = runAtTheSameTime(requests);

            assertThat(statuses(responses)).containsOnly(201);
            assertThat(seatMap(showtime).path("availableSeats").asInt()).isZero();
            assertConsistent(showtime, responses);
        }

        @Test
        void theSameUserCanBookDifferentSeatsAtTheSameTime() throws Exception {
            String token = TOKENS.get(0);

            List<ApiResponse> responses = runAtTheSameTime(List.of(
                    () -> book(token, showtime, "A1", "A2"), () -> book(token, showtime, "A3"), () -> book(token, showtime, "A4", "A5")));

            assertThat(statuses(responses)).containsOnly(201);
            assertConsistent(showtime, responses);
        }
    }

    // ==== different shows ===========================================================================

    @Nested
    class DifferentShows {

        @Test
        void theSameSeatInTwoShowsHasOneWinnerPerShow() throws Exception {
            List<Callable<ApiResponse>> requests = new ArrayList<>();
            for (int i = 0; i < USERS; i++) {
                String token = TOKENS.get(i);
                ShowtimeResponseDTO show = i % 2 == 0 ? showtime : otherShow;
                requests.add(() -> book(token, show, "A1"));
            }

            List<ApiResponse> responses = runAtTheSameTime(requests);

            assertThat(count(responses, 201)).isEqualTo(2);
            assertAllConflictsAreAlreadyBooked(responses, USERS - 2);
            assertThat(seatStatus(showtime, "A1")).isEqualTo("BOOKED");
            assertThat(seatStatus(otherShow, "A1")).isEqualTo("BOOKED");
            assertConsistent(showtime, responses);
            assertConsistent(otherShow, responses);
        }

        @Test
        void aSeatLockedInOneShowDoesNotBlockTheSameSeatInAnotherShow() throws Exception {
            try (HeldLock ignored = HeldLock.bookingInProgress(dataSource, showtime, seatId("A1"))) {
                Timed booked = timed(() -> book(TOKENS.get(0), otherShow, "A1"));

                assertThat(booked.response().status()).isEqualTo(201);
                assertThat(booked.took()).isLessThan(NOT_BLOCKED);
            }
        }
    }

    // ==== who waits for whom =========================================================================

    @Nested
    class Blocking {

        @Test
        void aBookingInProgressDoesNotBlockOtherSeatsOfTheSameShow() throws Exception {
            try (HeldLock ignored = HeldLock.bookingInProgress(dataSource, showtime, seatId("A1"))) {
                Timed booked = timed(() -> book(TOKENS.get(0), showtime, "A2", "A3"));

                assertThat(booked.response().status()).isEqualTo(201);
                assertThat(booked.took()).isLessThan(NOT_BLOCKED);
            }
        }

        @Test
        void aBookingInProgressMakesABookingOfTheSameSeatWaitThenDecide() throws Exception {
            ExecutorService pool = Executors.newSingleThreadExecutor();
            try {
                Future<ApiResponse> waiting;
                try (HeldLock ignored = HeldLock.bookingInProgress(dataSource, showtime, seatId("A1"))) {
                    waiting = pool.submit(() -> book(TOKENS.get(0), showtime, "A1"));
                    Thread.sleep(1500);
                    assertThat(waiting.isDone()).as("booking of a locked seat must wait").isFalse();
                } // released without booking the seat
                assertThat(waiting.get(10, TimeUnit.SECONDS).status()).isEqualTo(201);
            } finally {
                pool.shutdownNow();
            }
        }

        @Test
        void aLockHeldTooLongEndsIn409AndWritesNothing() throws Exception {
            try (HeldLock ignored = HeldLock.bookingInProgress(dataSource, showtime, seatId("A1"))) {
                Timed booked = timed(() -> book(TOKENS.get(0), showtime, "A1", "A2"));

                assertThat(booked.response().status()).isEqualTo(409);
                assertThat(booked.response().text()).isEqualTo(BUSY);
                // MySQL gives up after innodb_lock_wait_timeout (5 s, set in application.yml), not 50 s.
                assertThat(booked.took()).isBetween(Duration.ofMillis(4500), Duration.ofSeconds(9));
            }
            assertThat(seatStatus(showtime, "A2")).as("all or nothing").isEqualTo("AVAILABLE");
            assertThat(confirmedBookings(showtime)).isZero();
        }

        @Test
        void otherBookingsOfTheShowDoNotBlockEachOtherAtTheShowLevel() throws Exception {
            // Another booking in progress holds the shared lock on the show (and nothing else).
            try (HeldLock ignored = HeldLock.of(dataSource, "select id from showtime where id = ? for share", showtime.id())) {
                Timed booked = timed(() -> book(TOKENS.get(0), showtime, "A1"));

                assertThat(booked.response().status()).isEqualTo(201);
                assertThat(booked.took()).isLessThan(NOT_BLOCKED);
            }
        }

        @Test
        void aChangeToTheShowItselfMakesNewBookingsWait() throws Exception {
            ExecutorService pool = Executors.newSingleThreadExecutor();
            try {
                Future<ApiResponse> waiting;
                // What a future admin change (move, cancel, deactivate) will hold: an exclusive lock on the show.
                try (HeldLock ignored = HeldLock.of(dataSource, "select id from showtime where id = ? for update", showtime.id())) {
                    waiting = pool.submit(() -> book(TOKENS.get(0), showtime, "A1"));
                    Thread.sleep(1500);
                    assertThat(waiting.isDone()).as("booking must wait for the change to the show").isFalse();
                }
                assertThat(waiting.get(10, TimeUnit.SECONDS).status()).isEqualTo(201);
            } finally {
                pool.shutdownNow();
            }
        }

        @Test
        void aBookingWaitingForAShowChangeChecksTheRulesAgainstTheChangedShow() throws Exception {
            ExecutorService pool = Executors.newSingleThreadExecutor();
            try {
                Future<ApiResponse> waiting;
                // A change to the show (e.g. an admin moving it) commits while the booking waits for the show lock.
                try (HeldLock change = HeldLock.of(dataSource, "select id from showtime where id = ? for update", showtime.id())) {
                    waiting = pool.submit(() -> book(TOKENS.get(0), showtime, "A1"));
                    Thread.sleep(1500);
                    change.execute("update showtime set start_time = ? where id = ?",
                            LocalDateTime.now(clock).minusMinutes(5), showtime.id());
                    change.commitOnClose();
                }
                // The booking checked "has the show started?" only after it got the lock, so it sees the move.
                ApiResponse response = waiting.get(10, TimeUnit.SECONDS);
                assertThat(response.status()).isEqualTo(400);
                assertThat(response.text()).isEqualTo("This show has already started. Booking is closed.");
                assertThat(confirmedBookings(showtime)).isZero();
            } finally {
                pool.shutdownNow();
            }
        }

        @Test
        void seatMapAndBookingListNeverWaitForLocks() throws Exception {
            String token = TOKENS.get(0);
            book(token, showtime, "A2").assertStatus(201);
            try (HeldLock ignored = HeldLock.bookingInProgress(dataSource, showtime, seatId("A1"), seatId("A2"))) {
                Timed map = timed(() -> call(get("/api/v1/showtimes/" + showtime.id() + "/seats")));
                Timed mine = timed(() -> getAs(token, "/bookings"));

                assertThat(map.response().status()).isEqualTo(200);
                assertThat(mine.response().status()).isEqualTo(200);
                assertThat(map.took()).isLessThan(NOT_BLOCKED);
                assertThat(mine.took()).isLessThan(NOT_BLOCKED);
            }
        }
    }

    // ==== cancelling ================================================================================

    @Nested
    class Cancelling {

        @Test
        void theSameBookingIsCancelledOnlyOnce() throws Exception {
            String owner = TOKENS.get(0);
            long bookingId = bookingId(book(owner, showtime, "A1", "A2"));

            List<ApiResponse> responses = runAtTheSameTime(List.of(
                    () -> cancel(owner, bookingId), () -> cancel(adminToken, bookingId),
                    () -> cancel(owner, bookingId), () -> cancel(adminToken, bookingId)));

            assertThat(count(responses, 200)).isEqualTo(1);
            assertThat(responses).filteredOn(r -> r.status() != 200)
                    .allSatisfy(r -> assertThat(r.text()).isEqualTo("This booking is already cancelled."));
            assertThat(seatStatus(showtime, "A1")).isEqualTo("AVAILABLE");
            assertThat(jdbcTemplate.queryForObject("select status from booking where id = ?", String.class, bookingId)).isEqualTo("CANCELLED");
            assertConsistent(showtime, List.of());
        }

        @RepeatedTest(3)
        void cancelAndRebookOfTheSameSeatStayConsistent() throws Exception {
            String alice = TOKENS.get(0), bob = TOKENS.get(1);
            long aliceBooking = bookingId(book(alice, showtime, "A1"));

            List<ApiResponse> responses = runAtTheSameTime(List.of(() -> cancel(alice, aliceBooking), () -> book(bob, showtime, "A1")));

            assertThat(responses.get(0).status()).isEqualTo(200);
            // Bob wins only if he got the seat lock after the cancel committed; either way the data agrees.
            assertThat(responses.get(1).status()).isIn(201, 409);
            if (responses.get(1).status() == 409) {
                assertThat(responses.get(1).text()).contains(ALREADY_BOOKED);
            }
            assertThat(seatStatus(showtime, "A1")).isEqualTo(responses.get(1).status() == 201 ? "BOOKED" : "AVAILABLE");
            assertConsistent(showtime, responses);
        }

        @Test
        void cancellingDoesNotBlockBookingsOfOtherSeats() throws Exception {
            String alice = TOKENS.get(0);
            long aliceBooking = bookingId(book(alice, showtime, "A1", "A2"));
            List<Callable<ApiResponse>> requests = new ArrayList<>();
            requests.add(() -> cancel(alice, aliceBooking));
            for (int i = 3; i <= 8; i++) {
                String token = TOKENS.get(i), seat = "A" + i;
                requests.add(() -> book(token, showtime, seat));
            }

            List<ApiResponse> responses = runAtTheSameTime(requests);

            assertThat(statuses(responses)).containsExactly(200, 201, 201, 201, 201, 201, 201);
            assertThat(seatStatus(showtime, "A1")).isEqualTo("AVAILABLE");
            assertThat(seatStatus(showtime, "A8")).isEqualTo("BOOKED");
            assertConsistent(showtime, responses);
        }

        @RepeatedTest(3)
        void stormOfBookingsAndCancellationsStaysConsistent(RepetitionInfo repetition) throws Exception {
            // Four existing bookings; their owners cancel while everyone else grabs random seats.
            List<Callable<ApiResponse>> requests = new ArrayList<>();
            for (int i = 0; i < 4; i++) {
                String owner = TOKENS.get(i);
                long id = bookingId(book(owner, showtime, "A" + (2 * i + 1), "A" + (2 * i + 2)));
                requests.add(() -> cancel(owner, id));
            }
            Random random = new Random(7 + repetition.getCurrentRepetition());
            for (int i = 4; i < USERS; i++) {
                String token = TOKENS.get(i);
                List<String> labels = randomSeats(random, 1 + random.nextInt(2));
                requests.add(() -> book(token, showtime, labels.toArray(String[]::new)));
            }

            List<ApiResponse> responses = runAtTheSameTime(requests);

            assertThat(responses.subList(0, 4)).allSatisfy(r -> assertThat(r.status()).isEqualTo(200));
            List<ApiResponse> bookings = responses.subList(4, responses.size());
            assertAllConflictsAreAlreadyBooked(bookings, bookings.size() - count(bookings, 201));
            assertConsistent(showtime, responses);
        }
    }

    // ==== the cinema cancelling the show ==============================================================

    @Nested
    class ShowCancellation {

        private static final String SHOW_CANCELLED = "This show has been cancelled. Booking is closed.";

        @RepeatedTest(3)
        void cancellingDuringARushOfBookingsLeavesNothingBookedAndNotifiesEveryCancelledBooking(RepetitionInfo repetition) throws Exception {
            bookingId(book(TOKENS.get(0), showtime, "A1"));
            bookingId(book(TOKENS.get(1), showtime, "A2"));
            List<Callable<ApiResponse>> requests = new ArrayList<>();
            requests.add(() -> cancelShow(showtime));
            Random random = new Random(11 + repetition.getCurrentRepetition());
            for (int i = 2; i < USERS; i++) {
                String token = TOKENS.get(i);
                List<String> labels = randomSeats(random, 1 + random.nextInt(2));
                requests.add(() -> book(token, showtime, labels.toArray(String[]::new)));
            }

            List<ApiResponse> responses = runAtTheSameTime(requests);

            ApiResponse cancelled = responses.get(0).assertStatus(200);
            List<ApiResponse> bookings = responses.subList(1, responses.size());
            // Before the cancellation: booked or already booked. After it: refused because the show is cancelled.
            assertThat(statuses(bookings)).as("never 500 or a lock timeout").isSubsetOf(201, 400, 409);
            bookings.stream().filter(r -> r.status() == 400).forEach(r -> assertThat(r.text()).isEqualTo(SHOW_CANCELLED));
            bookings.stream().filter(r -> r.status() == 409).forEach(r -> assertThat(r.text()).contains(ALREADY_BOOKED));

            int booked = 2 + count(bookings, 201);
            assertThat(cancelled.json().at("/data/cancellation/cancelledBookings").asInt()).isEqualTo(booked);
            assertCancelledByTheCinema(showtime, booked);
            assertConsistent(showtime, responses);
        }

        @RepeatedTest(3)
        void aCustomerCancellingWhileTheCinemaCancelsEndsWithExactlyOneOfThem() throws Exception {
            long booking = bookingId(book(TOKENS.get(0), showtime, "A1", "A2"));

            List<ApiResponse> responses = runAtTheSameTime(List.of(
                    () -> cancel(TOKENS.get(0), booking),
                    () -> cancelShow(showtime)));

            responses.get(1).assertStatus(200);
            String cancelledBy = jdbcTemplate.queryForObject("select cancelled_by from booking where id = ?", String.class, booking);
            if (responses.get(0).status() == 200) {
                // The customer was first: the cinema found nothing to cancel and notified nobody.
                assertThat(cancelledBy).isEqualTo("CUSTOMER");
                assertThat(responses.get(1).json().at("/data/cancellation/cancelledBookings").asInt()).isZero();
                assertThat(notificationsFor(showtime)).isZero();
            } else {
                assertThat(responses.get(0).status()).isEqualTo(409);
                assertThat(responses.get(0).text()).isEqualTo("This booking is already cancelled.");
                assertCancelledByTheCinema(showtime, 1);
            }
            assertConsistent(showtime, responses);
        }

        @Test
        void theCancellationWaitsForABookingInProgressAndThenCancelsItToo() throws Exception {
            ExecutorService pool = Executors.newSingleThreadExecutor();
            try {
                Future<ApiResponse> waiting;
                try (HeldLock booking = HeldLock.bookingInProgress(dataSource, showtime, seatId("A1"))) {
                    waiting = pool.submit(() -> cancelShow(showtime));
                    Thread.sleep(1500);
                    assertThat(waiting.isDone()).as("the cancellation must wait for the booking in progress").isFalse();
                    // The booking completes while the cancellation waits.
                    booking.execute("""
                            insert into booking (fk_user_id, fk_showtime_id, status, total_price, seat_labels, created_at)
                            select ur.fk_user_id, ?, 'CONFIRMED', 200.00, 'A1', now() from user_role ur limit 1""", showtime.id());
                    booking.execute("update show_seat set status = 'BOOKED', fk_booking_id = last_insert_id() where fk_showtime_id = ? and fk_seat_id = ?",
                            showtime.id(), seatId("A1"));
                    booking.commitOnClose();
                }
                ApiResponse response = waiting.get(10, TimeUnit.SECONDS).assertStatus(200);
                assertThat(response.json().at("/data/cancellation/cancelledBookings").asInt()).isEqualTo(1);
                assertCancelledByTheCinema(showtime, 1);
            } finally {
                pool.shutdownNow();
            }
        }

        @Test
        void aBookingThatWaitedForTheCancellationIsRefused() throws Exception {
            ExecutorService pool = Executors.newSingleThreadExecutor();
            try {
                Future<ApiResponse> waiting;
                // A cancellation in progress holds the show's exclusive lock, then commits.
                try (HeldLock cancellation = HeldLock.of(dataSource, "select id from showtime where id = ? for update", showtime.id())) {
                    waiting = pool.submit(() -> book(TOKENS.get(0), showtime, "A1"));
                    Thread.sleep(1500);
                    assertThat(waiting.isDone()).as("the booking must wait for the cancellation").isFalse();
                    cancellation.execute("update showtime set status = 'CANCELLED', cancelled_at = now(), cancellation_reason = 'x' where id = ?",
                            showtime.id());
                    cancellation.commitOnClose();
                }
                ApiResponse response = waiting.get(10, TimeUnit.SECONDS);
                assertThat(response.status()).isEqualTo(400);
                assertThat(response.text()).isEqualTo(SHOW_CANCELLED);
                assertThat(confirmedBookings(showtime)).isZero();
            } finally {
                pool.shutdownNow();
            }
        }

        @Test
        void cancellingOneShowDoesNotBlockBookingsOfAnotherShow() throws Exception {
            try (HeldLock ignored = HeldLock.of(dataSource, "select id from showtime where id = ? for update", showtime.id())) {
                Timed booked = timed(() -> book(TOKENS.get(0), otherShow, "A1"));

                assertThat(booked.response().status()).isEqualTo(201);
                assertThat(booked.took()).isLessThan(NOT_BLOCKED);
            }
        }

        /** Nothing of the show is booked, and exactly the expected bookings were cancelled by the cinema, one notification each. */
        private void assertCancelledByTheCinema(ShowtimeResponseDTO show, int expectedBookings) {
            assertThat(confirmedBookings(show)).isZero();
            assertThat(jdbcTemplate.queryForObject("select count(*) from show_seat where fk_showtime_id = ? and status = 'BOOKED'",
                    Long.class, show.id())).isZero();
            assertThat(jdbcTemplate.queryForObject("select count(*) from booking where fk_showtime_id = ? and cancelled_by = 'CINEMA'",
                    Long.class, show.id())).isEqualTo(expectedBookings);
            assertThat(jdbcTemplate.queryForObject("""
                    select count(*) from booking b where b.fk_showtime_id = ? and b.cancelled_by = 'CINEMA'
                      and (select count(*) from notification n where n.fk_booking_id = b.id and n.fk_user_id = b.fk_user_id) <> 1""",
                    Long.class, show.id())).as("cinema-cancelled bookings without exactly one notification to their owner").isZero();
            assertThat(notificationsFor(show)).isEqualTo(expectedBookings);
        }

        private long notificationsFor(ShowtimeResponseDTO show) {
            return jdbcTemplate.queryForObject("select count(*) from notification n join booking b on b.id = n.fk_booking_id where b.fk_showtime_id = ?",
                    Long.class, show.id());
        }
    }

    // ==== invariants ================================================================================

    /**
     * What must hold for a show however the requests interleaved:
     * <ol>
     *   <li>a seat is BOOKED exactly when it points to a booking, and that booking is CONFIRMED;</li>
     *   <li>every CONFIRMED booking holds exactly the seats in its labels (nothing partly booked);</li>
     *   <li>every 201 response for this show is a CONFIRMED booking holding the seats it reported.</li>
     * </ol>
     */
    private void assertConsistent(ShowtimeResponseDTO show, List<ApiResponse> responses) {
        assertThat(jdbcTemplate.queryForObject("""
                select count(*) from show_seat ss left join booking b on b.id = ss.fk_booking_id
                where ss.fk_showtime_id = ?
                  and not ((ss.status = 'AVAILABLE' and ss.fk_booking_id is null)
                        or (ss.status = 'BOOKED' and b.status = 'CONFIRMED'))""", Long.class, show.id()))
                .as("seats whose status disagrees with their booking").isZero();

        Map<Long, String> heldSeats = new HashMap<>();
        jdbcTemplate.query("""
                select ss.fk_booking_id, group_concat(concat(seat.row_label, seat.seat_number) order by seat.id) labels
                from show_seat ss join seat on seat.id = ss.fk_seat_id
                where ss.fk_showtime_id = ? and ss.fk_booking_id is not null group by ss.fk_booking_id""",
                rs -> { heldSeats.put(rs.getLong(1), rs.getString(2)); }, show.id());
        Map<Long, String> confirmed = new HashMap<>();
        jdbcTemplate.query("select id, seat_labels from booking where fk_showtime_id = ? and status = 'CONFIRMED'",
                rs -> { confirmed.put(rs.getLong(1), rs.getString(2)); }, show.id());
        assertThat(heldSeats).as("seats held by each confirmed booking").isEqualTo(confirmed);

        for (ApiResponse response : responses) {
            if (response.status() == 201 && response.json().at("/data/booking/showtimeId").asLong() == show.id()) {
                long id = response.json().at("/data/booking/id").asLong();
                List<String> reported = new ArrayList<>();
                response.json().at("/data/booking/seats").forEach(node -> reported.add(node.asString()));
                // A booking that was later cancelled in the same race no longer holds seats.
                if (confirmed.containsKey(id)) {
                    assertThat(confirmed.get(id)).isEqualTo(String.join(",", reported));
                }
            }
        }
    }

    private static void assertAllConflictsAreAlreadyBooked(List<ApiResponse> responses, int expectedConflicts) {
        // isSubsetOf, not containsOnly: all requests losing (no 201) is a valid outcome when every seat was taken.
        assertThat(statuses(responses)).as("only 201 and 409, never 500").isSubsetOf(201, 409);
        List<ApiResponse> conflicts = responses.stream().filter(r -> r.status() == 409).toList();
        assertThat(conflicts).hasSize(expectedConflicts);
        // A deadlock or lock timeout would show the "being processed" message instead.
        assertThat(conflicts).allSatisfy(r -> assertThat(r.text()).contains(ALREADY_BOOKED));
    }

    // ==== helpers ===================================================================================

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

    private record Timed(ApiResponse response, Duration took) {}

    private static Timed timed(Callable<ApiResponse> request) throws Exception {
        long start = System.nanoTime();
        ApiResponse response = request.call();
        return new Timed(response, Duration.ofNanos(System.nanoTime() - start));
    }

    /**
     * Locks held on a separate database connection until closed (then rolled back, changing nothing, unless
     * {@link #commitOnClose()} was called). Stands in for another transaction that is in the middle of its work.
     */
    private static final class HeldLock implements AutoCloseable {

        private final Connection connection;
        private boolean commit;

        private HeldLock(Connection connection) {
            this.connection = connection;
        }

        void execute(String sql, Object... params) throws SQLException {
            try (PreparedStatement statement = connection.prepareStatement(sql)) {
                for (int i = 0; i < params.length; i++) {
                    statement.setObject(i + 1, params[i]);
                }
                statement.execute();
            }
        }

        /** Commit the work done on this connection when closing, instead of rolling it back. */
        void commitOnClose() {
            this.commit = true;
        }

        static HeldLock of(DataSource dataSource, String sql, Object... params) throws SQLException {
            Connection connection = dataSource.getConnection();
            connection.setAutoCommit(false);
            connection.setTransactionIsolation(Connection.TRANSACTION_READ_COMMITTED);
            try (PreparedStatement statement = connection.prepareStatement(sql)) {
                for (int i = 0; i < params.length; i++) {
                    statement.setObject(i + 1, params[i]);
                }
                statement.executeQuery().close();
            }
            return new HeldLock(connection);
        }

        /** The locks a booking holds while it works: the show (shared) and its seats (exclusive). */
        static HeldLock bookingInProgress(DataSource dataSource, ShowtimeResponseDTO show, Long... seatIds) throws SQLException {
            HeldLock lock = of(dataSource, "select id from showtime where id = ? for share", show.id());
            for (Long seatId : seatIds) {
                try (PreparedStatement statement = lock.connection.prepareStatement(
                        "select id from show_seat where fk_showtime_id = ? and fk_seat_id = ? for update")) {
                    statement.setLong(1, show.id());
                    statement.setLong(2, seatId);
                    statement.executeQuery().close();
                }
            }
            return lock;
        }

        @Override
        public void close() throws SQLException {
            try {
                if (commit) {
                    connection.commit();
                } else {
                    connection.rollback();
                }
            } finally {
                connection.close();
            }
        }
    }

    private ShowtimeResponseDTO schedule(LocalDateTime start) {
        return showtimeService.scheduleShowtime(CreateShowtimeRequestDTO.builder()
                .movieId(movie.id()).screenId(screen.id()).startTime(start).price(new BigDecimal("200.00")).build()).showtime();
    }

    private ApiResponse book(String token, ShowtimeResponseDTO show, String... labels) throws Exception {
        List<Long> ids = Arrays.stream(labels).map(this::seatId).toList();
        return postAs(token, "/bookings", Map.of("showtimeId", show.id(), "seatIds", ids));
    }

    private ApiResponse cancel(String token, long bookingId) throws Exception {
        return postAs(token, "/bookings/" + bookingId + "/cancel", null);
    }

    private ApiResponse cancelShow(ShowtimeResponseDTO show) throws Exception {
        return postUrl(adminToken, "/api/v1/admin/showtimes/" + show.id() + "/cancel", Map.of("reason", "Power cut"));
    }

    private static long bookingId(ApiResponse response) {
        return response.assertStatus(201).json().at("/data/booking/id").asLong();
    }

    private Long seatId(String label) {
        return seats.stream().filter(seat -> seat.getLabel().equals(label)).findFirst().orElseThrow().getId();
    }

    private static List<String> randomSeats(Random random, int count) {
        List<String> all = new ArrayList<>(List.of("A1", "A2", "A3", "A4", "A5", "A6", "A7", "A8"));
        Collections.shuffle(all, random);
        return all.subList(0, count).stream().sorted().collect(Collectors.toList());
    }

    private String seatStatus(ShowtimeResponseDTO show, String label) {
        return jdbcTemplate.queryForObject("select status from show_seat where fk_showtime_id = ? and fk_seat_id = ?",
                String.class, show.id(), seatId(label));
    }

    private long confirmedBookings(ShowtimeResponseDTO show) {
        return jdbcTemplate.queryForObject("select count(*) from booking where fk_showtime_id = ? and status = 'CONFIRMED'",
                Long.class, show.id());
    }

    private tools.jackson.databind.JsonNode seatMap(ShowtimeResponseDTO show) throws Exception {
        return call(get("/api/v1/showtimes/" + show.id() + "/seats")).assertStatus(200).json().at("/data/seatMap");
    }

    private static List<Integer> statuses(List<ApiResponse> responses) {
        return responses.stream().map(ApiResponse::status).toList();
    }

    private static int count(List<ApiResponse> responses, int status) {
        return (int) responses.stream().filter(response -> response.status() == status).count();
    }
}
