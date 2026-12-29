package com.tdd.bookyourslot.integration;

import com.tdd.bookyourslot.dto.catalog.CreateMovieRequestDTO;
import com.tdd.bookyourslot.dto.catalog.CreateScreenRequestDTO;
import com.tdd.bookyourslot.integration.support.AbstractIntegrationTest;
import com.tdd.bookyourslot.service.MovieService;
import com.tdd.bookyourslot.service.ScreenService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Scheduling shows at the same moment, over HTTP, against the real database: two shows must never overlap on one
 * screen, also when the requests race (two admins, or one double-click).
 */
class SchedulingConcurrencyIntegrationTest extends AbstractIntegrationTest {

    private static final int REQUESTS = 10;

    private static String adminToken;

    @Autowired private MovieService movieService;
    @Autowired private ScreenService screenService;
    @Autowired private Clock clock;

    private long movieId;
    private LocalDateTime start;

    @BeforeEach
    void setUp() throws Exception {
        if (adminToken == null) {
            adminToken = registerAdminAndLogin();
        }
        movieId = movieService.createMovie(CreateMovieRequestDTO.builder()
                .title("Scheduling race " + UUID.randomUUID()).durationMinutes(120).build()).id();
        start = LocalDateTime.now(clock).plusDays(3).truncatedTo(ChronoUnit.DAYS).withHour(18);
    }

    @RepeatedTest(3)
    void onlyOneOfManyOverlappingShowsGetsTheScreen() throws Exception {
        long screenId = newScreen();
        List<Callable<ApiResponse>> requests = new ArrayList<>();
        for (int i = 0; i < REQUESTS; i++) {
            LocalDateTime overlapping = start.plusMinutes(10L * i);   // 18:00, 18:10 … all within one 2-hour show
            requests.add(() -> schedule(screenId, overlapping));
        }

        List<ApiResponse> responses = runAtTheSameTime(requests);

        assertThat(statuses(responses, 201)).isEqualTo(1);
        assertThat(statuses(responses, 409)).isEqualTo(REQUESTS - 1);
        assertThat(responses).filteredOn(r -> r.status() == 409)
                .allSatisfy(r -> assertThat(r.json().at("/detail").asString()).contains("is not free"));
        assertThat(showsOn(screenId)).isEqualTo(1);
    }

    @Test
    void aDoubleSubmitCreatesTheShowOnce() throws Exception {
        long screenId = newScreen();

        List<ApiResponse> responses = runAtTheSameTime(List.of(
                () -> schedule(screenId, start), () -> schedule(screenId, start), () -> schedule(screenId, start)));

        assertThat(statuses(responses, 201)).isEqualTo(1);
        assertThat(statuses(responses, 409)).isEqualTo(2);
        assertThat(showsOn(screenId)).isEqualTo(1);
    }

    @Test
    void differentScreensAreScheduledInParallel() throws Exception {
        List<Callable<ApiResponse>> requests = new ArrayList<>();
        List<Long> screens = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            long screenId = newScreen();
            screens.add(screenId);
            requests.add(() -> schedule(screenId, start));
        }

        List<ApiResponse> responses = runAtTheSameTime(requests);

        assertThat(statuses(responses, 201)).isEqualTo(5);
        assertThat(screens).allSatisfy(screenId -> assertThat(showsOn(screenId)).isEqualTo(1));
    }

    private long newScreen() {
        return screenService.createScreen(CreateScreenRequestDTO.builder()
                .name("Race screen " + UUID.randomUUID()).rows(1).seatsPerRow(4).build()).id();
    }

    private ApiResponse schedule(long screenId, LocalDateTime startTime) throws Exception {
        return postAs(adminToken, "/admin/showtimes",
                Map.of("movieId", movieId, "screenId", screenId, "startTime", startTime.toString(), "price", "12.50"));
    }

    private int showsOn(long screenId) {
        return jdbcTemplate.queryForObject(
                "select count(*) from showtime where fk_screen_id = ? and status = 'SCHEDULED'", Integer.class, screenId);
    }

    private static long statuses(List<ApiResponse> responses, int status) {
        return responses.stream().filter(response -> response.status() == status).count();
    }

    /** Releases all requests at once from a start gate, so their transactions really overlap. */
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
                responses.add(future.get());
            }
            return responses;
        } finally {
            pool.shutdownNow();
        }
    }
}
