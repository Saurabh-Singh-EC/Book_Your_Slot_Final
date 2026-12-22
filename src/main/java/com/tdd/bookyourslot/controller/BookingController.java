package com.tdd.bookyourslot.controller;

import com.tdd.bookyourslot.dto.HttpResponse;
import com.tdd.bookyourslot.dto.booking.BookSeatsRequestDTO;
import com.tdd.bookyourslot.security.UserDetailsImpl;
import com.tdd.bookyourslot.service.BookingService;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

import static com.tdd.bookyourslot.util.ResponseUtils.created;
import static com.tdd.bookyourslot.util.ResponseUtils.ok;

@RestController
@RequestMapping("/api/v1/bookings")
public class BookingController {

    private final BookingService bookingService;

    public BookingController(BookingService bookingService) {
        this.bookingService = bookingService;
    }

    @PostMapping
    public ResponseEntity<HttpResponse> bookSeats(@RequestBody @Valid BookSeatsRequestDTO request, Authentication authentication) {
        UserDetailsImpl user = (UserDetailsImpl) authentication.getPrincipal();
        return created("Booking confirmed", Map.of("booking", bookingService.bookSeats(request, user.getUserInfo())));
    }

    @GetMapping
    public ResponseEntity<HttpResponse> userBookings(Authentication authentication) {
        UserDetailsImpl user = (UserDetailsImpl) authentication.getPrincipal();
        return ok("Bookings retrieved", Map.of("bookings", bookingService.getUserBookings(user.getUserInfo())));
    }

    @PostMapping("/{bookingId}/cancel")
    public ResponseEntity<HttpResponse> cancelBooking(@PathVariable Long bookingId, Authentication authentication) {
        UserDetailsImpl user = (UserDetailsImpl) authentication.getPrincipal();
        return ok("Booking cancelled", Map.of("booking",
                bookingService.cancelBooking(bookingId, user.getUserInfo(), user.getRole())));
    }
}
