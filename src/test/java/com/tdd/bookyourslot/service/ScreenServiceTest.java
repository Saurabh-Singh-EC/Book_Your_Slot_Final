package com.tdd.bookyourslot.service;

import com.tdd.bookyourslot.dto.catalog.CreateScreenRequestDTO;
import com.tdd.bookyourslot.dto.catalog.ScreenResponseDTO;
import com.tdd.bookyourslot.exception.ApiException;
import com.tdd.bookyourslot.model.Screen;
import com.tdd.bookyourslot.model.Seat;
import com.tdd.bookyourslot.repository.ScreenRepository;
import com.tdd.bookyourslot.repository.SeatRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Captor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class ScreenServiceTest {

    @Mock private ScreenRepository screenRepository;
    @Mock private SeatRepository seatRepository;
    @InjectMocks private ScreenService service;
    @Captor private ArgumentCaptor<List<Seat>> seatsCaptor;

    @Test
    void createsEverySeatOfTheLayout() {
        when(screenRepository.save(any())).thenAnswer(call -> call.getArgument(0));

        ScreenResponseDTO created = service.createScreen(CreateScreenRequestDTO.builder().name(" Screen 9 ").rows(3).seatsPerRow(4).build());

        assertThat(created.name()).isEqualTo("Screen 9");
        assertThat(created.rows()).isEqualTo(3);
        assertThat(created.seatsPerRow()).isEqualTo(4);
        assertThat(created.seatCount()).isEqualTo(12);
        ArgumentCaptor<Screen> savedScreen = ArgumentCaptor.forClass(Screen.class);
        verify(screenRepository).save(savedScreen.capture());
        verify(seatRepository).saveAll(seatsCaptor.capture());
        List<Seat> seats = seatsCaptor.getValue();
        assertThat(seats).hasSize(12).allSatisfy(seat -> assertThat(seat.getScreen()).isSameAs(savedScreen.getValue()));
        assertThat(seats).extracting(Seat::getLabel)
                .containsExactly("A1", "A2", "A3", "A4", "B1", "B2", "B3", "B4", "C1", "C2", "C3", "C4");
    }

    @Test
    void rejectsDuplicateName() {
        when(screenRepository.existsByName("Screen 1")).thenReturn(true);

        assertThatThrownBy(() -> service.createScreen(CreateScreenRequestDTO.builder().name("Screen 1").rows(1).seatsPerRow(1).build()))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.getStatus()).isEqualTo(HttpStatus.CONFLICT));
        verifyNoInteractions(seatRepository);
    }

    @ParameterizedTest(name = "{0} rows x {1} seats is rejected")
    @CsvSource({"0,5", "27,5", "5,0", "5,51"})
    void rejectsInvalidLayout(int rows, int seatsPerRow) {
        assertThatThrownBy(() -> service.createScreen(CreateScreenRequestDTO.builder().name("X").rows(rows).seatsPerRow(seatsPerRow).build()))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST));
        verifyNoInteractions(seatRepository);
        verify(screenRepository, never()).save(any());
    }
}
