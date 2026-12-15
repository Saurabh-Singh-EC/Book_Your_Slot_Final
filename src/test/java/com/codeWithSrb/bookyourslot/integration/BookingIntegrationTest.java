package com.codeWithSrb.bookyourslot.integration;

import com.codeWithSrb.bookyourslot.dto.CreateMovieRequestDTO;
import com.codeWithSrb.bookyourslot.dto.CreateScreenRequestDTO;
import com.codeWithSrb.bookyourslot.dto.CreateShowtimeRequestDTO;
import com.codeWithSrb.bookyourslot.integration.support.AbstractIntegrationTest;
import com.codeWithSrb.bookyourslot.model.Movie;
import com.codeWithSrb.bookyourslot.model.Screen;
import com.codeWithSrb.bookyourslot.model.Seat;
import com.codeWithSrb.bookyourslot.model.Showtime;
import com.codeWithSrb.bookyourslot.repository.MovieRepository;
import com.codeWithSrb.bookyourslot.repository.SeatRepository;
import com.codeWithSrb.bookyourslot.service.MovieService;
import com.codeWithSrb.bookyourslot.service.ScreenService;
import com.codeWithSrb.bookyourslot.service.ShowtimeService;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.LongStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

/** Booking, listing and cancelling seats over HTTP, against the real database. */
class BookingIntegrationTest extends AbstractIntegrationTest {

    @Autowired private MovieService movieService;
    @Autowired private ScreenService screenService;
    @Autowired private ShowtimeService showtimeService;
    @Autowired private MovieRepository movieRepository;
    @Autowired private SeatRepository seatRepository;
    @Autowired private Clock clock;

    private Screen screen;
    private Movie movie;
    private List<Seat> seats;   // A1 A2 A3 A4 B1 B2 B3 B4
    private Showtime showtime;  // two days ahead, so it can still be cancelled

    @BeforeEach
    void setUp() {
        screen = screenService.createScreen(CreateScreenRequestDTO.builder()
                .name("Booking screen " + UUID.randomUUID()).rows(2).seatsPerRow(4).build());
        seats = seatRepository.findByScreenIdOrderByRowLabelAscSeatNumberAsc(screen.getId());
        movie = movieService.createMovie(CreateMovieRequestDTO.builder()
                .title("Booking movie " + UUID.randomUUID()).durationMinutes(120).build());
        showtime = schedule(LocalDateTime.now(clock).plusDays(2).truncatedTo(ChronoUnit.HOURS));
    }

    @Test
    void bookThenSeeItInMyBookingsAndOnTheSeatMap() throws Exception {
        String alice = registerAndLogin(uniqueEmail());

        JsonNode booking = book(alice, showtime, seat("A2"), seat("A1")).assertStatus(201).json().at("/data/booking");

        assertThat(booking.path("status").asText()).isEqualTo("CONFIRMED");
        assertThat(texts(booking.path("seats"))).containsExactly("A1", "A2");
        assertThat(booking.path("totalPrice").decimalValue()).isEqualByComparingTo("400.00");
        assertThat(booking.path("movieTitle").asText()).isEqualTo(movie.getTitle());
        assertThat(booking.path("showtimeId").asLong()).isEqualTo(showtime.getId());

        JsonNode mine = getAs(alice, "").assertStatus(200).json().at("/data/bookings");
        assertThat(mine).hasSize(1);
        assertThat(mine.get(0).path("id").asLong()).isEqualTo(booking.path("id").asLong());

        JsonNode map = seatMap(showtime);
        assertThat(map.path("availableSeats").asInt()).isEqualTo(6);
        assertThat(statusOf(map, "A1")).isEqualTo("BOOKED");
        assertThat(statusOf(map, "A3")).isEqualTo("AVAILABLE");
    }

    @Test
    void overlappingBookingIsRefusedAndNothingIsPartlyBooked() throws Exception {
        String alice = registerAndLogin(uniqueEmail());
        String bob = registerAndLogin(uniqueEmail());
        book(alice, showtime, seat("B2")).assertStatus(201);

        ApiResponse refused = book(bob, showtime, seat("B1"), seat("B2"), seat("B3")).assertStatus(409);

        assertThat(refused.text()).isEqualTo("Seat B2 is already booked. Please choose other seats.");
        assertThat(statusOf(seatMap(showtime), "B1")).isEqualTo("AVAILABLE");
        assertThat(statusOf(seatMap(showtime), "B3")).isEqualTo("AVAILABLE");
        assertThat(getAs(bob, "").json().at("/data/bookings")).isEmpty();
    }

    @Test
    void sameSeatCanBeBookedForADifferentShowtime() throws Exception {
        String alice = registerAndLogin(uniqueEmail());
        Showtime later = schedule(showtime.getEndTime());

        book(alice, showtime, seat("A1")).assertStatus(201);
        book(alice, later, seat("A1")).assertStatus(201);
    }

    @Test
    void eachShowHasExactlyOneRowPerSeat() {
        // Booking locks and updates these rows; the unique key guarantees there is never a second copy of a seat.
        assertThat(jdbcTemplate.queryForObject("select count(*) from show_seat where fk_showtime_id = ?",
                Long.class, showtime.getId())).isEqualTo(8);
        assertThatThrownBy(() -> jdbcTemplate.update(
                "insert into show_seat (fk_showtime_id, fk_seat_id, status) values (?, ?, 'AVAILABLE')",
                showtime.getId(), seat("A4")))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void bookedSeatsPointToTheirBookingAndAreReleasedOnCancel() throws Exception {
        String alice = registerAndLogin(uniqueEmail());
        long bookingId = book(alice, showtime, seat("B1"), seat("B2")).assertStatus(201).json().at("/data/booking/id").asLong();

        assertThat(jdbcTemplate.queryForList("select status from show_seat where fk_booking_id = ?", String.class, bookingId))
                .containsExactly("BOOKED", "BOOKED");

        cancel(alice, bookingId).assertStatus(200);
        assertThat(jdbcTemplate.queryForObject("select count(*) from show_seat where fk_booking_id = ?", Long.class, bookingId)).isZero();
        assertThat(jdbcTemplate.queryForObject("select status from show_seat where fk_showtime_id = ? and fk_seat_id = ?",
                String.class, showtime.getId(), seat("B1"))).isEqualTo("AVAILABLE");
    }

    @Test
    void invalidRequestsAreRejected() throws Exception {
        String alice = registerAndLogin(uniqueEmail());

        assertThat(book(alice, showtime).assertStatus(400).text()).isEqualTo("Select at least one seat");
        List<Long> eleven = new ArrayList<>(LongStream.rangeClosed(1, 11).boxed().toList());
        assertThat(postAs(alice, "/book", Map.of("showtimeId", showtime.getId(), "seatIds", eleven)).assertStatus(400).text())
                .isEqualTo("You can book at most 10 seats at a time");
        assertThat(book(alice, showtime, seat("A1"), seat("A1")).assertStatus(400).text()).isEqualTo("Each seat can only be selected once.");
        assertThat(postAs(alice, "/book", Map.of("seatIds", List.of(seat("A1")))).assertStatus(400).text()).isEqualTo("Showtime is required");

        Screen other = screenService.createScreen(CreateScreenRequestDTO.builder()
                .name("Other screen " + UUID.randomUUID()).rows(1).seatsPerRow(1).build());
        Long otherSeat = seatRepository.findByScreenIdOrderByRowLabelAscSeatNumberAsc(other.getId()).get(0).getId();
        book(alice, showtime, otherSeat).assertStatus(400);

        postAs(alice, "/book", Map.of("showtimeId", 999_999_999L, "seatIds", List.of(seat("A1")))).assertStatus(404);
        getAs(null, "").assertStatus(401);
        call(get(BASE)).assertStatus(401);
    }

    @Test
    void inactiveMovieCannotBeBooked() throws Exception {
        String alice = registerAndLogin(uniqueEmail());
        Movie stored = movieRepository.findById(movie.getId()).orElseThrow();
        stored.setActive(false);
        movieRepository.save(stored);

        book(alice, showtime, seat("A1")).assertStatus(404);
    }

    @Test
    void cancelFreesTheSeatsAndKeepsTheBookingAsHistory() throws Exception {
        String alice = registerAndLogin(uniqueEmail());
        long bookingId = book(alice, showtime, seat("A3"), seat("A4")).json().at("/data/booking/id").asLong();

        JsonNode cancelled = cancel(alice, bookingId).assertStatus(200).json().at("/data/booking");

        assertThat(cancelled.path("status").asText()).isEqualTo("CANCELLED");
        assertThat(cancelled.path("cancelledAt").isNull()).isFalse();
        assertThat(statusOf(seatMap(showtime), "A3")).isEqualTo("AVAILABLE");
        JsonNode history = getAs(alice, "").json().at("/data/bookings").get(0);
        assertThat(history.path("status").asText()).isEqualTo("CANCELLED");
        assertThat(texts(history.path("seats"))).containsExactly("A3", "A4");

        assertThat(cancel(alice, bookingId).assertStatus(409).text()).isEqualTo("This booking is already cancelled.");
        // The freed seats can be booked again.
        book(registerAndLogin(uniqueEmail()), showtime, seat("A3")).assertStatus(201);
    }

    @Test
    void onlyOwnerOrAdminCanCancel() throws Exception {
        String alice = registerAndLogin(uniqueEmail());
        String bob = registerAndLogin(uniqueEmail());
        String adminEmail = uniqueEmail();
        register(adminEmail).assertStatus(200);
        makeAdmin(adminEmail);
        String admin = login(adminEmail, PASSWORD).json().at("/data/access_token").asText();

        long aliceBooking = book(alice, showtime, seat("B1")).json().at("/data/booking/id").asLong();
        assertThat(cancel(bob, aliceBooking).assertStatus(404).text()).isEqualTo("Booking not found.");
        assertThat(statusOf(seatMap(showtime), "B1")).isEqualTo("BOOKED");

        cancel(admin, aliceBooking).assertStatus(200);
        cancel(alice, 999_999_999L).assertStatus(404);
    }

    @Test
    void cannotCancelWithinTwelveHoursOfTheShow() throws Exception {
        String alice = registerAndLogin(uniqueEmail());
        Showtime soon = schedule(LocalDateTime.now(clock).plusHours(2).truncatedTo(ChronoUnit.SECONDS));
        long bookingId = book(alice, soon, seat("A1")).assertStatus(201).json().at("/data/booking/id").asLong();

        assertThat(cancel(alice, bookingId).assertStatus(400).text())
                .isEqualTo("Bookings can only be cancelled at least 12 hours before the show starts.");
        assertThat(statusOf(seatMap(soon), "A1")).isEqualTo("BOOKED");
    }

    // ---- helpers ------------------------------------------------------------------------------

    private Showtime schedule(LocalDateTime start) {
        return showtimeService.scheduleShowtime(CreateShowtimeRequestDTO.builder()
                .movieId(movie.getId()).screenId(screen.getId()).startTime(start).price(new BigDecimal("200.00")).build());
    }

    private ApiResponse book(String token, Showtime showtime, Long... seatIds) throws Exception {
        return postAs(token, "/book", Map.of("showtimeId", showtime.getId(), "seatIds", List.of(seatIds)));
    }

    private ApiResponse cancel(String token, long bookingId) throws Exception {
        return postAs(token, "/cancel", Map.of("bookingId", bookingId));
    }

    private Long seat(String label) {
        return seats.stream().filter(seat -> seat.getLabel().equals(label)).findFirst().orElseThrow().getId();
    }

    private JsonNode seatMap(Showtime showtime) throws Exception {
        return call(get("/api/v1/showtimes/" + showtime.getId() + "/seats")).assertStatus(200).json().at("/data/seatMap");
    }

    private static String statusOf(JsonNode seatMap, String label) {
        for (JsonNode row : seatMap.path("rows")) {
            for (JsonNode seat : row.path("seats")) {
                if (seat.path("label").asText().equals(label)) return seat.path("status").asText();
            }
        }
        throw new AssertionError("No seat " + label);
    }

    private static List<String> texts(JsonNode array) {
        List<String> values = new ArrayList<>();
        array.forEach(node -> values.add(node.asText()));
        return values;
    }
}
