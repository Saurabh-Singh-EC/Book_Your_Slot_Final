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
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.BeforeEach;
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

import static org.assertj.core.api.Assertions.assertThat;

/** The cinema cancelling a show: bookings, seats, browsing and the customers' notifications. */
class ShowCancellationIntegrationTest extends AbstractIntegrationTest {

    private static final String REASON = "Projector failure";

    @Autowired private MovieService movieService;
    @Autowired private ScreenService screenService;
    @Autowired private ShowtimeService showtimeService;
    @Autowired private SeatRepository seatRepository;
    @Autowired private Clock clock;

    private Movie movie;
    private Screen screen;
    private List<Seat> seats; // A1..A4
    private String admin;

    @BeforeEach
    void setUp() throws Exception {
        screen = screenService.createScreen(CreateScreenRequestDTO.builder().name("Cancel screen " + UUID.randomUUID()).rows(1).seatsPerRow(4).build());
        seats = seatRepository.findByScreenIdOrderByRowLabelAscSeatNumberAsc(screen.getId());
        movie = movieService.createMovie(CreateMovieRequestDTO.builder().title("Cancel film " + UUID.randomUUID()).durationMinutes(100).build());
        admin = registerAdminAndLogin();
    }

    @Test
    void cancellingAShowCancelsItsBookingsFreesTheSeatsAndNotifiesEachCustomer() throws Exception {
        Showtime show = schedule(daysAhead(3, 18));
        String alice = registerAndLogin(uniqueEmail()), bob = registerAndLogin(uniqueEmail()), carol = registerAndLogin(uniqueEmail());
        long aliceBooking = bookingId(book(alice, show, "A1", "A2"));
        long bobBooking = bookingId(book(bob, show, "A3"));
        long carolBooking = bookingId(book(carol, show, "A4"));
        postAs(carol, "/cancel", Map.of("bookingId", carolBooking)).assertStatus(200); // Carol cancelled herself earlier

        JsonNode result = cancelShow(admin, show.getId(), "  " + REASON + " ").assertStatus(200).json().at("/data/cancellation");

        assertThat(result.path("cancelledBookings").asInt()).isEqualTo(2);
        assertThat(result.path("releasedSeats").asInt()).isEqualTo(3);
        assertThat(result.path("reason").asText()).isEqualTo(REASON);
        assertThat(jdbcTemplate.queryForObject("select count(*) from show_seat where fk_showtime_id = ? and (status <> 'AVAILABLE' or fk_booking_id is not null)",
                Long.class, show.getId())).isZero();

        JsonNode aliceView = bookingOf(alice, aliceBooking);
        assertThat(aliceView.path("status").asText()).isEqualTo("CANCELLED");
        assertThat(aliceView.path("cancelledBy").asText()).isEqualTo("CINEMA");
        assertThat(aliceView.path("cancellationReason").asText()).isEqualTo(REASON);
        assertThat(aliceView.path("seats")).extracting(JsonNode::asText).containsExactly("A1", "A2");
        assertThat(bookingOf(bob, bobBooking).path("cancelledBy").asText()).isEqualTo("CINEMA");
        // Carol's own cancellation is kept as hers.
        assertThat(bookingOf(carol, carolBooking).path("cancelledBy").asText()).isEqualTo("CUSTOMER");
        assertThat(bookingOf(carol, carolBooking).path("cancellationReason").isNull()).isTrue();

        JsonNode aliceNotifications = notifications(alice);
        assertThat(aliceNotifications.path("unreadCount").asInt()).isEqualTo(1);
        JsonNode notice = aliceNotifications.at("/notifications/0");
        assertThat(notice.path("type").asText()).isEqualTo("SHOW_CANCELLED");
        assertThat(notice.path("bookingId").asLong()).isEqualTo(aliceBooking);
        assertThat(notice.path("read").asBoolean()).isFalse();
        assertThat(notice.path("message").asText())
                .contains(movie.getTitle(), "at 18:00", "seats A1, A2", "Reason: " + REASON);
        assertThat(notifications(bob).path("notifications")).hasSize(1);
        assertThat(notifications(carol).path("notifications")).as("Carol had nothing left to cancel").isEmpty();

        // Cancelling again changes nothing and sends nothing.
        assertThat(cancelShow(admin, show.getId(), "Again").assertStatus(409).text()).isEqualTo("This show is already cancelled.");
        assertThat(notifications(alice).path("notifications")).hasSize(1);
        // Alice cannot cancel what the cinema already cancelled.
        postAs(alice, "/cancel", Map.of("bookingId", aliceBooking)).assertStatus(409);
    }

    @Test
    void cancelledShowDisappearsFromBrowsingCannotBeBookedAndFreesTheScreen() throws Exception {
        LocalDateTime start = daysAhead(4, 10);
        Showtime cancelled = schedule(start);
        Showtime other = schedule(start.plusHours(4));
        cancelShow(admin, cancelled.getId(), REASON).assertStatus(200);

        JsonNode showtimes = getUrl(null, "/api/v1/movies/" + movie.getId()).assertStatus(200).json().at("/data/showtimes");
        assertThat(showtimes).extracting(s -> s.path("id").asLong()).containsExactly(other.getId());
        assertThat(getUrl(null, "/api/v1/showtimes/" + cancelled.getId() + "/seats").assertStatus(404).text()).isEqualTo("Showtime not found.");
        assertThat(book(registerAndLogin(uniqueEmail()), cancelled, "A1").assertStatus(400).text())
                .isEqualTo("This show has been cancelled. Booking is closed.");

        // The slot is free again: a replacement can be scheduled at the same time on the same screen.
        Map<String, Object> replacement = Map.of("movieId", movie.getId(), "screenId", screen.getId(),
                "startTime", start.toString(), "price", "200.00");
        postUrl(admin, "/api/v1/admin/showtimes", replacement).assertStatus(201);

        // A movie whose only show was cancelled is no longer "now showing".
        Movie lonely = movieService.createMovie(CreateMovieRequestDTO.builder().title("Lonely film " + UUID.randomUUID()).durationMinutes(90).build());
        Showtime onlyShow = showtimeService.scheduleShowtime(CreateShowtimeRequestDTO.builder()
                .movieId(lonely.getId()).screenId(screen.getId()).startTime(daysAhead(5, 22)).price(new BigDecimal("150.00")).build());
        assertThat(nowShowingIds()).contains(lonely.getId());
        cancelShow(admin, onlyShow.getId(), REASON).assertStatus(200);
        assertThat(nowShowingIds()).doesNotContain(lonely.getId());
    }

    @Test
    void theCinemaCanCancelInsideTheTwelveHourWindowButNotAfterTheStart() throws Exception {
        Showtime soon = schedule(LocalDateTime.now(clock).plusHours(2).truncatedTo(ChronoUnit.MINUTES));
        String alice = registerAndLogin(uniqueEmail());
        long booking = bookingId(book(alice, soon, "A1"));
        postAs(alice, "/cancel", Map.of("bookingId", booking)).assertStatus(400); // too late for the customer

        cancelShow(admin, soon.getId(), REASON).assertStatus(200);
        assertThat(bookingOf(alice, booking).path("cancelledBy").asText()).isEqualTo("CINEMA");

        Showtime started = schedule(daysAhead(6, 12));
        jdbcTemplate.update("update showtime set start_time = ? where id = ?", LocalDateTime.now(clock).minusMinutes(1), started.getId());
        assertThat(cancelShow(admin, started.getId(), REASON).assertStatus(400).text())
                .isEqualTo("This show has already started and can no longer be cancelled.");
    }

    @Test
    void cancelRequestsAreValidatedAndAdminOnly() throws Exception {
        Showtime show = schedule(daysAhead(7, 15));
        String user = registerAndLogin(uniqueEmail());

        assertThat(cancelShow(admin, show.getId(), " ").assertStatus(400).text()).isEqualTo("Reason is required");
        assertThat(cancelShow(admin, show.getId(), "x".repeat(501)).assertStatus(400).text()).isEqualTo("Reason must be at most 500 characters");
        assertThat(cancelShow(admin, 999_999_999L, REASON).assertStatus(404).text()).isEqualTo("Showtime not found.");
        cancelShow(user, show.getId(), REASON).assertStatus(403);
        cancelShow(null, show.getId(), REASON).assertStatus(401);
        getUrl(user, "/api/v1/admin/showtimes").assertStatus(403);
        assertThat(jdbcTemplate.queryForObject("select status from showtime where id = ?", String.class, show.getId())).isEqualTo("SCHEDULED");
    }

    @Test
    void adminListShowsUpcomingShowsWithBookedSeatsAndCancellations() throws Exception {
        Showtime booked = schedule(daysAhead(8, 10));
        Showtime cancelled = schedule(daysAhead(8, 14));
        book(registerAndLogin(uniqueEmail()), booked, "A1", "A2").assertStatus(201);
        cancelShow(admin, cancelled.getId(), REASON).assertStatus(200);

        JsonNode list = getUrl(admin, "/api/v1/admin/showtimes").assertStatus(200).json().at("/data/showtimes");

        JsonNode first = byId(list, booked.getId());
        assertThat(first.path("status").asText()).isEqualTo("SCHEDULED");
        assertThat(first.path("movieTitle").asText()).isEqualTo(movie.getTitle());
        assertThat(first.path("totalSeats").asInt()).isEqualTo(4);
        assertThat(first.path("bookedSeats").asInt()).isEqualTo(2);
        JsonNode second = byId(list, cancelled.getId());
        assertThat(second.path("status").asText()).isEqualTo("CANCELLED");
        assertThat(second.path("cancellationReason").asText()).isEqualTo(REASON);
        assertThat(second.path("bookedSeats").asInt()).isZero();
    }

    @Test
    void notificationsCanBeMarkedReadOnlyByTheirOwner() throws Exception {
        String alice = registerAndLogin(uniqueEmail()), bob = registerAndLogin(uniqueEmail());
        Showtime first = schedule(daysAhead(9, 10));
        Showtime second = schedule(daysAhead(9, 14));
        book(alice, first, "A1").assertStatus(201);
        book(alice, second, "A1").assertStatus(201);
        cancelShow(admin, first.getId(), "First").assertStatus(200);
        cancelShow(admin, second.getId(), "Second").assertStatus(200);

        JsonNode list = notifications(alice);
        assertThat(list.path("unreadCount").asInt()).isEqualTo(2);
        assertThat(list.path("notifications")).extracting(n -> n.path("message").asText())
                .satisfiesExactly(m -> assertThat(m).endsWith("Reason: Second"), m -> assertThat(m).endsWith("Reason: First"));
        long newest = list.at("/notifications/0/id").asLong();

        postUrl(bob, "/api/v1/notifications/" + newest + "/read", null).assertStatus(404);
        JsonNode read = postUrl(alice, "/api/v1/notifications/" + newest + "/read", null)
                .assertStatus(200).json().at("/data/notification");
        assertThat(read.path("read").asBoolean()).isTrue();
        String readAt = read.path("readAt").asText();
        // Marking it again is harmless and keeps the first time.
        assertThat(postUrl(alice, "/api/v1/notifications/" + newest + "/read", null)
                .assertStatus(200).json().at("/data/notification/readAt").asText()).isEqualTo(readAt);
        assertThat(notifications(alice).path("unreadCount").asInt()).isEqualTo(1);
        getUrl(null, "/api/v1/notifications").assertStatus(401);
    }

    // ---- helpers -----------------------------------------------------------------------------

    private Showtime schedule(LocalDateTime start) {
        return showtimeService.scheduleShowtime(CreateShowtimeRequestDTO.builder()
                .movieId(movie.getId()).screenId(screen.getId()).startTime(start).price(new BigDecimal("200.00")).build());
    }

    private LocalDateTime daysAhead(int days, int hour) {
        return LocalDateTime.now(clock).plusDays(days).truncatedTo(ChronoUnit.DAYS).withHour(hour);
    }

    private ApiResponse book(String token, Showtime show, String... labels) throws Exception {
        List<Long> ids = new ArrayList<>();
        for (String label : labels) {
            ids.add(seats.stream().filter(seat -> seat.getLabel().equals(label)).findFirst().orElseThrow().getId());
        }
        return postAs(token, "/book", Map.of("showtimeId", show.getId(), "seatIds", ids));
    }

    private static long bookingId(ApiResponse response) {
        return response.assertStatus(201).json().at("/data/booking/id").asLong();
    }

    private ApiResponse cancelShow(String token, long showtimeId, String reason) throws Exception {
        return postUrl(token, "/api/v1/admin/showtimes/" + showtimeId + "/cancel", Map.of("reason", reason));
    }

    private JsonNode bookingOf(String token, long bookingId) throws Exception {
        return byId(getAs(token, "").assertStatus(200).json().at("/data/bookings"), bookingId);
    }

    private JsonNode notifications(String token) throws Exception {
        return getUrl(token, "/api/v1/notifications").assertStatus(200).json().at("/data");
    }

    private List<Long> nowShowingIds() throws Exception {
        List<Long> ids = new ArrayList<>();
        getUrl(null, "/api/v1/movies").assertStatus(200).json().at("/data/movies").forEach(m -> ids.add(m.path("id").asLong()));
        return ids;
    }

    private static JsonNode byId(JsonNode items, long id) {
        for (JsonNode item : items) {
            if (item.path("id").asLong() == id) {
                return item;
            }
        }
        throw new AssertionError("No item with id " + id + " in " + items);
    }
}
