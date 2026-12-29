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
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;

/**
 * Deleting one's account erases the person and keeps the anonymous booking history: future bookings that can still be
 * cancelled are cancelled, those within the cancellation cutoff stay.
 */
class AccountDeletionIntegrationTest extends AbstractIntegrationTest {

    private static final String DELETED_SUBJECT = "Your BookYourSlot account was deleted";

    @Autowired private MovieService movieService;
    @Autowired private ScreenService screenService;
    @Autowired private ShowtimeService showtimeService;
    @Autowired private SeatRepository seatRepository;
    @Autowired private Clock clock;

    private MovieResponseDTO movie;
    private ScreenResponseDTO screen;
    private List<Seat> seats; // A1..A4

    @BeforeEach
    void setUp() {
        screen = screenService.createScreen(CreateScreenRequestDTO.builder().name("Deletion screen " + UUID.randomUUID()).rows(1).seatsPerRow(4).build());
        seats = seatRepository.findByScreenIdOrderByRowLabelAscSeatNumberAsc(screen.id());
        movie = movieService.createMovie(CreateMovieRequestDTO.builder().title("Deletion film " + UUID.randomUUID()).durationMinutes(100).build());
    }

    @Test
    void deletingErasesThePersonSignsOutEverywhereAndFreesTheEmail() throws Exception {
        String email = uniqueEmail();
        String token = registerAndLogin(email);
        long id = userId(email);

        deleteAccount(token, PASSWORD).assertStatus(204);

        Map<String, Object> row = jdbcTemplate.queryForMap(
                "select email, first_name, last_name, address, deleted_at from user_info where id = ?", id);
        assertThat(row.get("email")).isEqualTo("deleted-" + id + "@invalid");
        assertThat(row.get("first_name")).isEqualTo("Deleted");
        assertThat(row.get("last_name")).isEqualTo("user");
        assertThat(row.get("address")).isEqualTo("");
        assertThat(row.get("deleted_at")).isNotNull();
        getAs(token, "/users/me").assertStatus(401);
        login(email, PASSWORD).assertStatus(400);
        assertThat(mailbox().latestTo(email, DELETED_SUBJECT).text()).contains("were deleted");
        // The address is free again.
        register(email).assertStatus(201);
    }

    @Test
    void futureBookingsAreCancelledButThoseWithinTheCutoffStay() throws Exception {
        ShowtimeResponseDTO later = schedule(LocalDateTime.now(clock).plusDays(3).truncatedTo(ChronoUnit.DAYS).withHour(18));
        ShowtimeResponseDTO soon = schedule(LocalDateTime.now(clock).plusHours(2).truncatedTo(ChronoUnit.MINUTES));
        String token = registerAndLogin(uniqueEmail());
        long laterBooking = book(token, later, "A1", "A2");
        long soonBooking = book(token, soon, "A3");

        deleteAccount(token, PASSWORD).assertStatus(204);

        assertThat(status(laterBooking)).isEqualTo("CANCELLED");
        assertThat(seatsTaken(later.id())).isZero();
        // Within 12 hours of the show it can no longer be cancelled: the booking stays, now anonymous.
        assertThat(status(soonBooking)).isEqualTo("CONFIRMED");
        assertThat(seatsTaken(soon.id())).isOne();
    }

    @Test
    void notificationsAndEmailLinksAreRemoved() throws Exception {
        String email = uniqueEmail();
        register(email).assertStatus(201);
        verifyEmail(email);
        String token = login(email, PASSWORD).assertStatus(200).json().at("/access_token").asString();
        postPublic("/auth/password-reset", Map.of("email", email)).assertStatus(202);
        ShowtimeResponseDTO show = schedule(LocalDateTime.now(clock).plusDays(4).truncatedTo(ChronoUnit.DAYS).withHour(18));
        book(token, show, "A4");
        postUrl(registerAdminAndLogin(), "/api/v1/admin/showtimes/" + show.id() + "/cancel", Map.of("reason", "Projector failure"))
                .assertStatus(200);
        long id = userId(email);
        assertThat(count("notification", id)).isOne();

        deleteAccount(token, PASSWORD).assertStatus(204);

        assertThat(count("notification", id)).isZero();
        assertThat(count("email_verification", id)).isZero();
        assertThat(jdbcTemplate.queryForObject("select count(*) from reset_password where email = ?", Long.class, email)).isZero();
    }

    @Test
    void aWrongPasswordChangesNothing() throws Exception {
        String email = uniqueEmail();
        String token = registerAndLogin(email);

        assertThat(deleteAccount(token, "Wrong-passw0rd!").assertStatus(400).text()).isEqualTo("The password is incorrect. Please try again.");

        getAs(token, "/users/me").assertStatus(200);
        login(email, PASSWORD).assertStatus(200);
        Thread.sleep(1000); // a notice would be sent right after the commit
        assertThat(mailbox().find(email, DELETED_SUBJECT)).isEmpty();
    }

    @Test
    void anAdminCannotDeleteTheirOwnAccount() throws Exception {
        String admin = registerAdminAndLogin();

        assertThat(deleteAccount(admin, PASSWORD).assertStatus(409).text()).isEqualTo("An admin account cannot be deleted.");

        getAs(admin, "/users/me").assertStatus(200);
    }

    @Test
    void thePasswordIsRequiredAndALoginToo() throws Exception {
        String token = registerAndLogin(uniqueEmail());

        assertThat(send(delete(BASE + "/users/me"), token, Map.of()).assertStatus(400).text()).contains("Password is required");
        deleteAccount(null, PASSWORD).assertStatus(401);
    }

    private ApiResponse deleteAccount(String token, String password) throws Exception {
        return send(delete(BASE + "/users/me"), token, Map.of("password", password));
    }

    private ShowtimeResponseDTO schedule(LocalDateTime start) {
        return showtimeService.scheduleShowtime(CreateShowtimeRequestDTO.builder()
                .movieId(movie.id()).screenId(screen.id()).startTime(start).price(new BigDecimal("200.00")).build()).showtime();
    }

    private long book(String token, ShowtimeResponseDTO show, String... labels) throws Exception {
        List<Long> ids = List.of(labels).stream()
                .map(label -> seats.stream().filter(seat -> seat.getLabel().equals(label)).findFirst().orElseThrow().getId())
                .toList();
        return postAs(token, "/bookings", Map.of("showtimeId", show.id(), "seatIds", ids)).assertStatus(201).json().at("/id").asLong();
    }

    private long userId(String email) {
        return jdbcTemplate.queryForObject("select id from user_info where email = ?", Long.class, email);
    }

    private String status(long bookingId) {
        return jdbcTemplate.queryForObject("select status from booking where id = ?", String.class, bookingId);
    }

    private long seatsTaken(long showtimeId) {
        return jdbcTemplate.queryForObject("select count(*) from show_seat where fk_showtime_id = ? and status <> 'AVAILABLE'",
                Long.class, showtimeId);
    }

    private long count(String table, long userId) {
        return jdbcTemplate.queryForObject("select count(*) from " + table + " where fk_user_id = ?", Long.class, userId);
    }
}
