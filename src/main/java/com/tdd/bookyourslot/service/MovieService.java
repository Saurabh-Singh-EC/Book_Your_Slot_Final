package com.tdd.bookyourslot.service;

import com.tdd.bookyourslot.dto.catalog.CreateMovieRequestDTO;
import com.tdd.bookyourslot.dto.catalog.MovieResponseDTO;
import com.tdd.bookyourslot.exception.ApiException;
import com.tdd.bookyourslot.model.Movie;
import com.tdd.bookyourslot.repository.MovieRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import static com.tdd.bookyourslot.exception.ErrorMessages.MOVIE_NOT_FOUND;

@Service
@Slf4j
public class MovieService {

    private final MovieRepository movieRepository;

    public MovieService(MovieRepository movieRepository) {
        this.movieRepository = movieRepository;
    }

    @Transactional
    public MovieResponseDTO createMovie(CreateMovieRequestDTO request) {
        String title = request.getTitle().trim();
        if (movieRepository.existsByTitle(title)) {
            throw ApiException.conflict("A movie titled '" + title + "' already exists.");
        }

        Movie movie = new Movie();
        movie.setTitle(title);
        movie.setDescription(request.getDescription());
        movie.setDurationMinutes(request.getDurationMinutes());
        movie.setLanguage(request.getLanguage());
        movie.setCertificate(request.getCertificate());
        movie.setPosterUrl(request.getPosterUrl());
        movie.setActive(true);

        Movie saved = movieRepository.save(movie);
        log.info("Created movie '{}' (id {})", saved.getTitle(), saved.getId());
        return MovieResponseDTO.from(saved);
    }

    /** The movie entity, for other services that work with it. */
    @Transactional(readOnly = true)
    public Movie getMovie(Long movieId) {
        return movieRepository.findById(movieId)
                .orElseThrow(() -> ApiException.notFound(MOVIE_NOT_FOUND));
    }
}
