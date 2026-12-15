package com.codeWithSrb.bookyourslot.service;

import com.codeWithSrb.bookyourslot.dto.CreateMovieRequestDTO;
import com.codeWithSrb.bookyourslot.exception.ApiException;
import com.codeWithSrb.bookyourslot.model.Movie;
import com.codeWithSrb.bookyourslot.repository.MovieRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Slf4j
public class MovieService {

    private static final String MOVIE_NOT_FOUND_MESSAGE = "Movie not found.";

    private final MovieRepository movieRepository;

    public MovieService(MovieRepository movieRepository) {
        this.movieRepository = movieRepository;
    }

    @Transactional
    public Movie createMovie(CreateMovieRequestDTO request) {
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
        return saved;
    }

    @Transactional(readOnly = true)
    public Movie getMovie(Long movieId) {
        return movieRepository.findById(movieId)
                .orElseThrow(() -> ApiException.notFound(MOVIE_NOT_FOUND_MESSAGE));
    }
}
