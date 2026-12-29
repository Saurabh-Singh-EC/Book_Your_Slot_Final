package com.tdd.bookyourslot.integration;

import com.tdd.bookyourslot.dto.catalog.CreateMovieRequestDTO;
import com.tdd.bookyourslot.dto.catalog.CreateScreenRequestDTO;
import com.tdd.bookyourslot.dto.catalog.CreateShowtimeRequestDTO;
import com.tdd.bookyourslot.integration.support.AbstractIntegrationTest;
import com.tdd.bookyourslot.repository.SeatRepository;
import com.tdd.bookyourslot.service.MovieService;
import com.tdd.bookyourslot.service.ScreenService;
import com.tdd.bookyourslot.service.ShowtimeService;
import com.tdd.bookyourslot.service.UnverifiedAccountCleanup;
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

/** Accounts never verified are removed 7 days after their last verification email; nothing else is. */
class UnverifiedAccountCleanupIntegrationTest extends AbstractIntegrationTest {

    @Autowired private UnverifiedAccountCleanup cleanup;
    @Autowired private MovieService movieService;
    @Autowired private ScreenService screenService;
    @Autowired private ShowtimeService showtimeService;
    @Autowired private SeatRepository seatRepository;
    @Autowired private Clock clock;

    @Test
    void anAccountNotVerifiedSevenDaysAfterItsLastEmailIsRemovedWithItsLinks() throws Exception {
        String old = uniqueEmail();
        String recent = uniqueEmail();
        String withoutLink = uniqueEmail();
        register(old).assertStatus(201);
        postPublic("/auth/password-reset", Map.of("email", old)).assertStatus(202);
        register(recent).assertStatus(201);
        register(withoutLink).assertStatus(201);
        lastEmailSentDaysAgo(old, 8);
        lastEmailSentDaysAgo(recent, 6);
        // As for an account registered on the version before email verification.
        jdbcTemplate.update("delete from email_verification where fk_user_id = ?", userId(withoutLink));
        long oldId = userId(old);

        cleanup.removeUnverifiedAccounts();

        assertThat(exists(old)).isFalse();
        assertThat(exists(withoutLink)).isFalse();
        assertThat(jdbcTemplate.queryForObject("select count(*) from email_verification where fk_user_id = ?", Long.class, oldId)).isZero();
        assertThat(jdbcTemplate.queryForObject("select count(*) from reset_password where email = ?", Long.class, old)).isZero();
        assertThat(exists(recent)).isTrue();
        // The address is free again.
        register(old).assertStatus(201);
    }

    @Test
    void verifiedAccountsAdminsAndAccountsWithBookingsStay() throws Exception {
        String verified = uniqueEmail();
        registerVerified(verified);
        String admin = uniqueEmail();
        register(admin).assertStatus(201);
        makeAdmin(admin);
        String customer = uniqueEmail();
        bookAShow(registerAndLogin(customer));
        // Unverified accounts could log in for a short time before login was refused for them.
        jdbcTemplate.update("update user_info set email_verified_at = null where email = ?", customer);
        for (String email : List.of(verified, admin, customer)) {
            lastEmailSentDaysAgo(email, 30);
        }

        cleanup.removeUnverifiedAccounts();

        assertThat(List.of(verified, admin, customer)).allSatisfy(email -> assertThat(exists(email)).as(email).isTrue());
    }

    private void bookAShow(String token) throws Exception {
        var screen = screenService.createScreen(CreateScreenRequestDTO.builder().name("Cleanup screen " + UUID.randomUUID()).rows(1).seatsPerRow(2).build());
        var movie = movieService.createMovie(CreateMovieRequestDTO.builder().title("Cleanup film " + UUID.randomUUID()).durationMinutes(90).build());
        var show = showtimeService.scheduleShowtime(CreateShowtimeRequestDTO.builder().movieId(movie.id()).screenId(screen.id())
                .startTime(LocalDateTime.now(clock).plusDays(2).truncatedTo(ChronoUnit.DAYS).withHour(18))
                .price(new BigDecimal("150.00")).build()).showtime();
        long seat = seatRepository.findByScreenIdOrderByRowLabelAscSeatNumberAsc(screen.id()).getFirst().getId();
        postAs(token, "/bookings", Map.of("showtimeId", show.id(), "seatIds", List.of(seat))).assertStatus(201);
    }

    /** Uses the application's clock, not the database's, so the test works whatever the time zones are. */
    private void lastEmailSentDaysAgo(String email, int days) {
        jdbcTemplate.update("update email_verification set created_at = ? where fk_user_id = ?",
                LocalDateTime.now(clock).minusDays(days), userId(email));
    }

    private long userId(String email) {
        return jdbcTemplate.queryForObject("select id from user_info where email = ?", Long.class, email);
    }

    private boolean exists(String email) {
        return jdbcTemplate.queryForObject("select count(*) from user_info where email = ?", Long.class, email) == 1;
    }
}
