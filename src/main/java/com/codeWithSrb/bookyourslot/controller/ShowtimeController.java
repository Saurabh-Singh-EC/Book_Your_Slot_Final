package com.codeWithSrb.bookyourslot.controller;

import com.codeWithSrb.bookyourslot.model.HttpResponse;
import com.codeWithSrb.bookyourslot.service.BrowseService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

import static com.codeWithSrb.bookyourslot.util.ResponseUtils.ok;

/** Public showtime browsing: no login needed. */
@RestController
@RequestMapping("/api/v1/showtimes")
public class ShowtimeController {

    private final BrowseService browseService;

    public ShowtimeController(BrowseService browseService) {
        this.browseService = browseService;
    }

    /** The seat map of a showtime, with each seat's status. */
    @GetMapping("/{showtimeId}/seats")
    public ResponseEntity<HttpResponse> seatMap(@PathVariable Long showtimeId) {
        return ok("Seat map retrieved", Map.of("seatMap", browseService.getSeatMap(showtimeId)));
    }
}
