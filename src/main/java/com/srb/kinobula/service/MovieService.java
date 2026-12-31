package com.srb.kinobula.service;

import com.srb.kinobula.dto.catalog.CreateMovieRequestDTO;
import com.srb.kinobula.dto.catalog.MovieResponseDTO;
import com.srb.kinobula.exception.ApiException;
import com.srb.kinobula.model.Movie;
import com.srb.kinobula.repository.MovieRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import static com.srb.kinobula.exception.ErrorMessages.MOVIE_NOT_FOUND;

@Service
@Slf4j
public class MovieService {

    private final MovieRepository movieRepository;

    public MovieService(MovieRepository movieRepository) {
        this.movieRepository = movieRepository;
    }

    @Transactional
    public MovieResponseDTO createMovie(CreateMovieRequestDTO request) {
        String title = request.title().trim();
        if (movieRepository.existsByTitle(title)) {
            throw ApiException.conflict("A movie titled '" + title + "' already exists.");
        }

        Movie movie = new Movie();
        movie.setTitle(title);
        movie.setDescription(request.description());
        movie.setDurationMinutes(request.durationMinutes());
        movie.setLanguage(request.language());
        movie.setCertificate(request.certificate());
        movie.setPosterUrl(request.posterUrl());
        movie.setBannerUrl(request.bannerUrl());
        movie.setActive(true);

        Movie saved = movieRepository.save(movie);
        log.info("Created movie '{}' (id {})", saved.getTitle(), saved.getId());
        return MovieResponseDTO.from(saved);
    }

    @Transactional(readOnly = true)
    public Movie getMovie(Long movieId) {
        return movieRepository.findById(movieId)
                .orElseThrow(() -> ApiException.notFound(MOVIE_NOT_FOUND));
    }
}
