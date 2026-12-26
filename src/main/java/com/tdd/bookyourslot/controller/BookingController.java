package com.tdd.bookyourslot.controller;

import com.tdd.bookyourslot.dto.booking.BookSeatsRequestDTO;
import com.tdd.bookyourslot.dto.booking.BookingResponseDTO;
import com.tdd.bookyourslot.security.UserDetailsImpl;
import com.tdd.bookyourslot.service.BookingService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PagedModel;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/bookings")
public class BookingController {

    private final BookingService bookingService;

    public BookingController(BookingService bookingService) {
        this.bookingService = bookingService;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public BookingResponseDTO bookSeats(@RequestBody @Valid BookSeatsRequestDTO request, Authentication authentication) {
        UserDetailsImpl user = (UserDetailsImpl) authentication.getPrincipal();
        return bookingService.bookSeats(request, user.getUserInfo());
    }

    @GetMapping
    public PagedModel<BookingResponseDTO> userBookings(Authentication authentication, Pageable pageable) {
        UserDetailsImpl user = (UserDetailsImpl) authentication.getPrincipal();
        return new PagedModel<>(bookingService.getUserBookings(user.getUserInfo(), pageable));
    }

    @PostMapping("/{bookingId}/cancel")
    public BookingResponseDTO cancelBooking(@PathVariable Long bookingId, Authentication authentication) {
        UserDetailsImpl user = (UserDetailsImpl) authentication.getPrincipal();
        return bookingService.cancelBooking(bookingId, user.getUserInfo(), user.getRole());
    }
}
