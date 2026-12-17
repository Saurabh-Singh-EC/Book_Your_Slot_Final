package com.tdd.bookyourslot.e2e;

import io.restassured.path.json.JsonPath;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.equalTo;

/** The cinema cancels a show: its bookings are cancelled, seats released and customers notified. */
class ShowCancellationE2E extends E2ESupport {

    private static final String REASON = "Projector failure";

    private long movieId;
    private long screenId;
    private int day = 2;

    @BeforeAll
    void catalogue() {
        movieId = createMovie();
        screenId = createScreen(2, 4);
    }

    private LocalDateTime nextSlot() {
        return daysAhead(day++, 19);
    }

    @Test
    void cancelsEveryBookingAndNotifiesEachCustomer() {
        long show = schedule(movieId, screenId, nextSlot(), "200.00");
        List<Long> seats = seatIds(show);
        Account alice = newUser();
        Account bob = newUser();
        long alicesBooking = bookOk(alice, show, seats.subList(0, 2));
        bookOk(bob, show, seats.subList(2, 3));

        cancelShow(show, REASON).then().statusCode(200)
                .body("data.cancellation.cancelledBookings", equalTo(2))
                .body("data.cancellation.releasedSeats", equalTo(3))
                .body("data.cancellation.reason", equalTo(REASON));

        as(alice.accessToken()).get("/api/v1/booking").then().statusCode(200)
                .body("data.bookings.find { it.id == " + alicesBooking + " }.status", equalTo("CANCELLED"))
                .body("data.bookings.find { it.id == " + alicesBooking + " }.cancelledBy", equalTo("CINEMA"))
                .body("data.bookings.find { it.id == " + alicesBooking + " }.cancellationReason", equalTo(REASON));
        for (Account customer : List.of(alice, bob)) {
            as(customer.accessToken()).get("/api/v1/notifications").then().statusCode(200)
                    .body("data.unreadCount", equalTo(1))
                    .body("data.notifications[0].type", equalTo("SHOW_CANCELLED"))
                    .body("data.notifications[0].message", containsString(REASON));
        }
    }

    @Test
    void aCustomerMarksTheirNotificationReadButNotSomeoneElses() {
        long show = schedule(movieId, screenId, nextSlot(), "200.00");
        Account customer = newUser();
        bookOk(customer, show, seatIds(show).subList(0, 1));
        cancelShow(show, REASON).then().statusCode(200);
        long notification = as(customer.accessToken()).get("/api/v1/notifications")
                .then().extract().jsonPath().getLong("data.notifications[0].id");

        as(newUser().accessToken()).post("/api/v1/notifications/{id}/read", notification).then().statusCode(404);
        as(customer.accessToken()).post("/api/v1/notifications/{id}/read", notification).then().statusCode(200)
                .body("data.notification.read", equalTo(true));
        as(customer.accessToken()).get("/api/v1/notifications").then().body("data.unreadCount", equalTo(0));
    }

    @Test
    void aCancelledShowCanNoLongerBeSeenOrBooked() {
        long show = schedule(movieId, screenId, nextSlot(), "200.00");
        List<Long> seats = seatIds(show);
        cancelShow(show, REASON).then().statusCode(200);

        anonymous().get("/api/v1/showtimes/{id}/seats", show).then().statusCode(404);
        JsonPath movie = anonymous().get("/api/v1/movies/{id}", movieId).then().statusCode(200).extract().jsonPath();
        assertThat(longs(movie.getList("data.showtimes.id"))).doesNotContain(show);
        book(newUser(), show, seats.subList(0, 1)).then().statusCode(400)
                .body("reason", equalTo("This show has been cancelled. Booking is closed."));
    }

    @Test
    void aShowIsCancelledOnlyOnce() {
        long show = schedule(movieId, screenId, nextSlot(), "200.00");
        cancelShow(show, REASON).then().statusCode(200);

        cancelShow(show, REASON).then().statusCode(409);
    }

    @Test
    void cancellingFreesTheScreenForAnotherShow() {
        LocalDateTime start = nextSlot();
        long show = schedule(movieId, screenId, start, "200.00");
        cancelShow(show, REASON).then().statusCode(200);

        schedule(movieId, screenId, start, "220.00");
    }

    @Test
    void onlyAnAdminCanCancelAShow() {
        long show = schedule(movieId, screenId, nextSlot(), "200.00");

        as(newUser().accessToken()).body(Map.of("reason", REASON))
                .post("/api/v1/admin/showtimes/{id}/cancel", show).then().statusCode(403);
    }
}
