package com.srb.kinobula.service;

import com.srb.kinobula.dto.catalog.CreateMovieRequestDTO;
import com.srb.kinobula.dto.catalog.MovieResponseDTO;
import com.srb.kinobula.exception.ApiException;
import com.srb.kinobula.model.Movie;
import com.srb.kinobula.repository.MovieRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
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

        MovieResponseDTO created = service.createMovie(CreateMovieRequestDTO.builder()
                .title("  Kite Season ").durationMinutes(110).language("Hindi").certificate("U").build());

        ArgumentCaptor<Movie> saved = ArgumentCaptor.forClass(Movie.class);
        verify(movieRepository).save(saved.capture());
        assertThat(saved.getValue().getTitle()).isEqualTo("Kite Season");
        assertThat(saved.getValue().getDurationMinutes()).isEqualTo(110);
        assertThat(saved.getValue().isActive()).isTrue();
        assertThat(created.title()).isEqualTo("Kite Season");
        assertThat(created.language()).isEqualTo("Hindi");
    }

    @Test
    void keepsThePosterAndBannerAddresses() {
        when(movieRepository.save(any())).thenAnswer(call -> call.getArgument(0));

        MovieResponseDTO created = service.createMovie(CreateMovieRequestDTO.builder().title("Kite Season").durationMinutes(110)
                .posterUrl("/posters/kite.jpg").bannerUrl("/banners/kite.jpg").build());
        MovieResponseDTO withoutPictures = service.createMovie(CreateMovieRequestDTO.builder()
                .title("Lantern Bay").durationMinutes(90).build());

        assertThat(created.posterUrl()).isEqualTo("/posters/kite.jpg");
        assertThat(created.bannerUrl()).isEqualTo("/banners/kite.jpg");
        assertThat(withoutPictures.bannerUrl()).isNull();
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
