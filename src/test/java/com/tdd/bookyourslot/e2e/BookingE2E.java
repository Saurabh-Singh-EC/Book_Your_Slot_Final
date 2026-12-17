package com.tdd.bookyourslot.e2e;

import io.restassured.path.json.JsonPath;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.equalTo;

/** Booking seats, the booking rules, viewing and cancelling bookings, and simultaneous bookings. */
class BookingE2E extends E2ESupport {

    private long movieId;
    private long screenId;
    private long otherScreenId;
    private int hour = 8;

    @BeforeAll
    void catalogue() {
        movieId = createMovie();
        screenId = createScreen(3, 5);
        otherScreenId = createScreen(1, 2);
    }

    /** A new show two days ahead, a few hours after the previous one, so every test has its own seats. */
    private long newShow() {
        hour += 3;
        return schedule(movieId, screenId, daysAhead(2, 0).plusHours(hour), "150.00");
    }

    @Test
    void booksSeatsAndChargesForEach() {
        long show = newShow();
        List<Long> seats = seatIds(show).subList(0, 2);

        JsonPath booking = book(newUser(), show, seats).then().statusCode(201).extract().jsonPath();

        assertThat(booking.getString("data.booking.status")).isEqualTo("CONFIRMED");
        assertThat(booking.getList("data.booking.seats")).containsExactly("A1", "A2");
        assertThat(booking.getDouble("data.booking.totalPrice")).isEqualTo(300.0);
    }

    @Test
    void refusesASeatThatIsAlreadyBooked() {
        long show = newShow();
        List<Long> seats = seatIds(show);
        bookOk(newUser(), show, seats.subList(0, 1));

        book(newUser(), show, seats.subList(0, 2)).then().statusCode(409);
    }

    @Test
    void refusesInvalidSeatSelections() {
        long show = newShow();
        List<Long> seats = seatIds(show);
        Account user = newUser();

        book(user, show, List.of(seats.get(0), seats.get(0))).then().statusCode(400)
                .body("reason", equalTo("Each seat can only be selected once."));
        book(user, show, seats.subList(0, 11)).then().statusCode(400)
                .body("reason", equalTo("You can book at most 10 seats at a time"));
        long otherShow = schedule(movieId, otherScreenId, daysAhead(2, 12), "150.00");
        book(user, show, seatIds(otherShow).subList(0, 1)).then().statusCode(400);
        book(user, Long.MAX_VALUE, seats.subList(0, 1)).then().statusCode(404);
    }

    @Test
    void listsOnlyTheUsersOwnBookings() {
        long show = newShow();
        List<Long> seats = seatIds(show);
        Account alice = newUser();
        Account bob = newUser();
        long alicesBooking = bookOk(alice, show, seats.subList(0, 1));

        assertThat(longs(as(alice.accessToken()).get("/api/v1/booking").then().statusCode(200)
                .extract().jsonPath().getList("data.bookings.id"))).containsExactly(alicesBooking);
        assertThat(as(bob.accessToken()).get("/api/v1/booking").then().statusCode(200)
                .extract().jsonPath().getList("data.bookings")).isEmpty();
    }

    @Test
    void cancellingABookingFreesItsSeats() {
        long show = newShow();
        Account user = newUser();
        long booking = bookOk(user, show, seatIds(show).subList(0, 3));

        as(user.accessToken()).body(Map.of("bookingId", booking)).post("/api/v1/booking/cancel")
                .then().statusCode(200)
                .body("data.booking.status", equalTo("CANCELLED"))
                .body("data.booking.cancelledBy", equalTo("CUSTOMER"));

        assertThat(seatMap(show).getInt("data.seatMap.availableSeats")).isEqualTo(15);
        as(user.accessToken()).body(Map.of("bookingId", booking)).post("/api/v1/booking/cancel")
                .then().statusCode(409);
    }

    @Test
    void aUserCannotCancelSomeoneElsesBooking() {
        long show = newShow();
        long booking = bookOk(newUser(), show, seatIds(show).subList(0, 1));

        as(newUser().accessToken()).body(Map.of("bookingId", booking)).post("/api/v1/booking/cancel")
                .then().statusCode(404);
    }

    @Test
    void refusesToCancelWithinTwelveHoursOfTheShow() {
        long soon = schedule(movieId, otherScreenId, serverNow().plusHours(3).withNano(0), "150.00");
        Account user = newUser();
        long booking = bookOk(user, soon, seatIds(soon).subList(0, 1));

        as(user.accessToken()).body(Map.of("bookingId", booking)).post("/api/v1/booking/cancel")
                .then().statusCode(400);
    }

    @Test
    void whenManyUsersBookTheSameSeatAtOnceExactlyOneSucceeds() throws Exception {
        long show = newShow();
        List<Long> seat = seatIds(show).subList(0, 1);
        int users = 8;
        List<Account> accounts = new ArrayList<>();
        for (int i = 0; i < users; i++) {
            accounts.add(newUser());
        }
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(users);
        try {
            List<Future<Integer>> results = new ArrayList<>();
            for (Account account : accounts) {
                Callable<Integer> attempt = () -> {
                    start.await();
                    return book(account, show, seat).statusCode();
                };
                results.add(pool.submit(attempt));
            }
            start.countDown();
            List<Integer> statuses = new ArrayList<>();
            for (Future<Integer> result : results) {
                statuses.add(result.get());
            }

            assertThat(statuses).filteredOn(status -> status == 201).hasSize(1);
            assertThat(statuses).filteredOn(status -> status != 201).containsOnly(409);
        } finally {
            pool.shutdownNow();
        }
        assertThat(seatMap(show).getInt("data.seatMap.availableSeats")).isEqualTo(14);
    }
}
