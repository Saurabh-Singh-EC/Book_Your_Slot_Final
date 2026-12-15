package com.codeWithSrb.bookyourslot.service;

import com.codeWithSrb.bookyourslot.dto.CreateMovieRequestDTO;
import com.codeWithSrb.bookyourslot.exception.ApiException;
import com.codeWithSrb.bookyourslot.model.Movie;
import com.codeWithSrb.bookyourslot.repository.MovieRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class MovieServiceTest {

    @Mock private MovieRepository movieRepository;
    @InjectMocks private MovieService service;

    @Test
    void createsAnActiveMovieWithTrimmedTitle() {
        when(movieRepository.save(any())).thenAnswer(call -> call.getArgument(0));

        Movie movie = service.createMovie(CreateMovieRequestDTO.builder()
                .title("  Kite Season ").durationMinutes(110).language("Hindi").certificate("U").build());

        assertThat(movie.getTitle()).isEqualTo("Kite Season");
        assertThat(movie.getDurationMinutes()).isEqualTo(110);
        assertThat(movie.isActive()).isTrue();
    }

    @Test
    void rejectsDuplicateTitle() {
        when(movieRepository.existsByTitle("Kite Season")).thenReturn(true);

        assertThatThrownBy(() -> service.createMovie(CreateMovieRequestDTO.builder().title("Kite Season").durationMinutes(90).build()))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.getStatus()).isEqualTo(HttpStatus.CONFLICT));
        verify(movieRepository, never()).save(any());
    }

    @Test
    void unknownMovieIsNotFound() {
        when(movieRepository.findById(99L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.getMovie(99L))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.getStatus()).isEqualTo(HttpStatus.NOT_FOUND));
    }
}
