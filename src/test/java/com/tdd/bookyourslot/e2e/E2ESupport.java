package com.tdd.bookyourslot.e2e;

import io.restassured.RestAssured;
import io.restassured.http.ContentType;
import io.restassured.path.json.JsonPath;
import io.restassured.response.Response;
import io.restassured.specification.RequestSpecification;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.TestInstance;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

import static io.restassured.RestAssured.given;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * Base for end-to-end tests: they call a running deployment over HTTP, exactly like a client would.
 * <p>
 * Settings (system properties, e.g. {@code -De2e.baseUrl=https://dev.example.com}):
 * <ul>
 *     <li>{@code e2e.baseUrl}: the deployment to test (default http://localhost:9080, the docker compose app);</li>
 *     <li>{@code e2e.adminEmail}, {@code e2e.adminPassword}: an existing admin account of that deployment.</li>
 * </ul>
 * Every run creates its own users, movies and screens with unique names, so the suite can run repeatedly against
 * an environment that already has data. Each test class schedules shows on its own screen, so they never overlap,
 * and the shows it scheduled are cancelled afterwards. Times are based on the server's clock, read from a response.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
abstract class E2ESupport {

    static final String BASE_URL = System.getProperty("e2e.baseUrl", "http://localhost:9080");
    // Show times are the cinema's local times (the app's CINEMA_TIME_ZONE).
    static final ZoneId CINEMA_ZONE = ZoneId.of(System.getProperty("e2e.cinemaZone", "Europe/Zurich"));
    static final String ADMIN_EMAIL = System.getProperty("e2e.adminEmail", "e2e-admin@bookyourslot.local");
    static final String ADMIN_PASSWORD = System.getProperty("e2e.adminPassword", "E2e-admin-password1");
    static final String PASSWORD = "E2e-user-password1";

    private static final String RUN_ID = UUID.randomUUID().toString().substring(0, 8);
    private static final AtomicInteger COUNTER = new AtomicInteger();
    private static String adminToken;

    static {
        RestAssured.enableLoggingOfRequestAndResponseIfValidationFails();
    }

    private final List<Long> scheduledShowtimes = new ArrayList<>();

    static RequestSpecification anonymous() {
        return given().baseUri(BASE_URL).contentType(ContentType.JSON).accept(ContentType.JSON);
    }

    static RequestSpecification as(String accessToken) {
        return anonymous().header("Authorization", "Bearer " + accessToken);
    }

    static String unique(String prefix) {
        return prefix + " " + RUN_ID + "-" + COUNTER.incrementAndGet();
    }

    /** The current time at the cinema, from the server's HTTP Date header (every response carries it). */
    static LocalDateTime serverNow() {
        String date = anonymous().get("/api/v1/movies").then().extract().header("Date");
        return ZonedDateTime.parse(date, DateTimeFormatter.RFC_1123_DATE_TIME).withZoneSameInstant(CINEMA_ZONE).toLocalDateTime();
    }

    /**
     * Every item of a paged list, read page by page (a shared environment's lists can span pages). A new request per
     * page: query parameters added to a reused one would pile up (page=0&page=1…).
     */
    static List<Map<String, Object>> allPages(Supplier<RequestSpecification> request, String path) {
        List<Map<String, Object>> items = new ArrayList<>();
        for (int page = 0; ; page++) {
            JsonPath body = request.get().queryParam("size", 100).queryParam("page", page).get(path)
                    .then().statusCode(200).extract().jsonPath();
            items.addAll(body.getList("content"));
            if (page + 1 >= body.getInt("page.totalPages")) {
                return items;
            }
        }
    }

    static List<Long> longs(List<?> values) {
        return values.stream().map(value -> ((Number) value).longValue()).toList();
    }

    record Account(long id, String email, String password, String accessToken, String refreshToken) {
    }

    static String newEmail() {
        return "e2e-" + RUN_ID + "-" + COUNTER.incrementAndGet() + "@bookyourslot.local";
    }

    static Response register(String email, String password) {
        return anonymous().body(Map.of(
                        "firstName", "E2E", "lastName", "User", "email", email,
                        "password", password, "address", "1 Test Street"))
                .post("/api/v1/auth/register");
    }

    static Response loginResponse(String email, String password) {
        return anonymous().body(Map.of("email", email, "password", password)).post("/api/v1/auth/login");
    }

    static Account login(String email, String password) {
        JsonPath body = loginResponse(email, password).then().statusCode(200).extract().jsonPath();
        return new Account(body.getLong("user.id"), email, password,
                body.getString("access_token"), body.getString("refresh_token"));
    }

    static Account newUser() {
        String email = newEmail();
        register(email, PASSWORD).then().statusCode(201);
        return login(email, PASSWORD);
    }

    /**
     * An access token of the configured admin. The account must already exist and be an admin; on a fresh local
     * deployment it is registered here, and the failure message says how to make it an admin.
     */
    static synchronized String adminToken() {
        if (adminToken != null) {
            return adminToken;
        }
        Response login = loginResponse(ADMIN_EMAIL, ADMIN_PASSWORD);
        if (login.statusCode() != 200 && register(ADMIN_EMAIL, ADMIN_PASSWORD).statusCode() == 201) {
            throw new IllegalStateException("Registered the e2e admin account " + ADMIN_EMAIL + ". Make it an admin: "
                    + "restart the app with ADMIN_EMAIL=" + ADMIN_EMAIL + ", then run the tests again.");
        }
        JsonPath body = login.then().statusCode(200).extract().jsonPath();
        if (!"ADMIN".equals(body.getString("user.roleName"))) {
            throw new IllegalStateException(ADMIN_EMAIL + " is not an admin. Restart the app with ADMIN_EMAIL="
                    + ADMIN_EMAIL + " (it promotes that registered account at startup), then log in again.");
        }
        adminToken = body.getString("access_token");
        return adminToken;
    }

    static RequestSpecification asAdmin() {
        return as(adminToken());
    }

    static long createMovie(String title, int durationMinutes) {
        return asAdmin().body(Map.of("title", title, "durationMinutes", durationMinutes,
                        "language", "English", "certificate", "UA", "description", "Created by the e2e tests."))
                .post("/api/v1/admin/movies")
                .then().statusCode(201).extract().jsonPath().getLong("id");
    }

    static long createMovie() {
        return createMovie(unique("E2E Movie"), 120);
    }

    static long createScreen(int rows, int seatsPerRow) {
        return asAdmin().body(Map.of("name", unique("E2E Screen"), "rows", rows, "seatsPerRow", seatsPerRow))
                .post("/api/v1/admin/screens")
                .then().statusCode(201).extract().jsonPath().getLong("id");
    }

    static Response scheduleResponse(long movieId, long screenId, LocalDateTime start, String price) {
        return asAdmin().body(Map.of("movieId", movieId, "screenId", screenId,
                        "startTime", start.toString(), "price", new BigDecimal(price)))
                .post("/api/v1/admin/showtimes");
    }

    long schedule(long movieId, long screenId, LocalDateTime start, String price) {
        long id = scheduleResponse(movieId, screenId, start, price)
                .then().statusCode(201).extract().jsonPath().getLong("showtime.id");
        scheduledShowtimes.add(id);
        return id;
    }

    /** A start time {@code days} days from now, on the hour: far enough ahead to allow cancelling bookings. */
    static LocalDateTime daysAhead(int days, int hour) {
        return serverNow().plusDays(days).truncatedTo(ChronoUnit.DAYS).withHour(hour);
    }

    static JsonPath seatMap(long showtimeId) {
        return anonymous().get("/api/v1/showtimes/{id}/seats", showtimeId).then().statusCode(200).extract().jsonPath();
    }

    static List<Long> seatIds(long showtimeId) {
        return longs(seatMap(showtimeId).getList("rows.seats.flatten().id"));
    }

    static Response book(Account user, long showtimeId, List<Long> seatIds) {
        return as(user.accessToken()).body(Map.of("showtimeId", showtimeId, "seatIds", seatIds))
                .post("/api/v1/bookings");
    }

    static long bookOk(Account user, long showtimeId, List<Long> seatIds) {
        return book(user, showtimeId, seatIds).then().statusCode(201).extract().jsonPath().getLong("id");
    }

    static Response cancelShow(long showtimeId, String reason) {
        return asAdmin().body(Map.of("reason", reason)).post("/api/v1/admin/showtimes/{id}/cancel", showtimeId);
    }

    @AfterAll
    void cancelScheduledShows() {
        // Keeps repeated runs from filling a shared environment with upcoming shows. Shows a test already cancelled
        // answer 409, which is fine here.
        for (long id : scheduledShowtimes) {
            int status = cancelShow(id, "Clean-up after the e2e tests.").statusCode();
            assertThat(status).as("clean-up of showtime %d", id).isIn(200, 409);
        }
    }
}
