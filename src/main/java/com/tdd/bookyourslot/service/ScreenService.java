package com.tdd.bookyourslot.service;

import com.tdd.bookyourslot.dto.catalog.CreateScreenRequestDTO;
import com.tdd.bookyourslot.dto.catalog.ScreenResponseDTO;
import com.tdd.bookyourslot.exception.ApiException;
import com.tdd.bookyourslot.model.Screen;
import com.tdd.bookyourslot.model.Seat;
import com.tdd.bookyourslot.repository.ScreenRepository;
import com.tdd.bookyourslot.repository.SeatRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;

import static com.tdd.bookyourslot.dto.catalog.CreateScreenRequestDTO.MAX_ROWS;
import static com.tdd.bookyourslot.dto.catalog.CreateScreenRequestDTO.MAX_SEATS_PER_ROW;

@Service
@Slf4j
public class ScreenService {

    private static final String SCREEN_NOT_FOUND_MESSAGE = "Screen not found.";

    private final ScreenRepository screenRepository;
    private final SeatRepository seatRepository;

    public ScreenService(ScreenRepository screenRepository, SeatRepository seatRepository) {
        this.screenRepository = screenRepository;
        this.seatRepository = seatRepository;
    }

    /** Creates the screen and all its seats: rows A, B, C… each numbered 1..seatsPerRow. */
    @Transactional
    public ScreenResponseDTO createScreen(CreateScreenRequestDTO request) {
        String name = request.getName().trim();
        validateLayout(request.getRows(), request.getSeatsPerRow());
        if (screenRepository.existsByName(name)) {
            throw ApiException.conflict("A screen named '" + name + "' already exists.");
        }

        Screen screen = screenRepository.save(new Screen(name));
        seatRepository.saveAll(buildSeats(screen, request.getRows(), request.getSeatsPerRow()));

        log.info("Created screen '{}' (id {}) with {} seats", screen.getName(), screen.getId(), request.getRows() * request.getSeatsPerRow());
        return ScreenResponseDTO.of(screen, request.getRows(), request.getSeatsPerRow());
    }

    /** The screen entity, for other services that work with it. */
    @Transactional(readOnly = true)
    public Screen getScreen(Long screenId) {
        return screenRepository.findById(screenId)
                .orElseThrow(() -> ApiException.notFound(SCREEN_NOT_FOUND_MESSAGE));
    }

    @Transactional(readOnly = true)
    public List<ScreenResponseDTO> listScreens() {
        return screenRepository.findAllWithLayout();
    }

    private static void validateLayout(int rows, int seatsPerRow) {
        if (rows < 1 || rows > MAX_ROWS) {
            throw ApiException.badRequest("A screen must have between 1 and " + MAX_ROWS + " rows.");
        }
        if (seatsPerRow < 1 || seatsPerRow > MAX_SEATS_PER_ROW) {
            throw ApiException.badRequest("A row must have between 1 and " + MAX_SEATS_PER_ROW + " seats.");
        }
    }

    private static List<Seat> buildSeats(Screen screen, int rows, int seatsPerRow) {
        List<Seat> seats = new ArrayList<>(rows * seatsPerRow);
        for (int row = 0; row < rows; row++) {
            String rowLabel = String.valueOf((char) ('A' + row));
            for (int number = 1; number <= seatsPerRow; number++) {
                seats.add(new Seat(screen, rowLabel, number));
            }
        }
        return seats;
    }
}
