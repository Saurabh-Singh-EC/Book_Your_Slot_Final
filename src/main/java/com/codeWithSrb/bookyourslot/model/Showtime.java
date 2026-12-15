package com.codeWithSrb.bookyourslot.model;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** One screening of a movie on a screen. Times are in the cinema's local time (see the Clock bean). */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(
        name = "showtime",
        indexes = {
                @Index(name = "idx_showtime_screen_start", columnList = "fk_screen_id, start_time"),
                @Index(name = "idx_showtime_movie_start", columnList = "fk_movie_id, start_time")
        }
)
public class Showtime {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "fk_movie_id", nullable = false)
    private Movie movie;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "fk_screen_id", nullable = false)
    private Screen screen;

    @Column(name = "start_time", nullable = false)
    private LocalDateTime startTime;

    /** Start time plus the movie's duration; stored so overlap checks are a simple query. */
    @Column(name = "end_time", nullable = false)
    private LocalDateTime endTime;

    /** Price of one seat. */
    @Column(nullable = false, precision = 10, scale = 2)
    private BigDecimal price;

    public Showtime(Movie movie, Screen screen, LocalDateTime startTime, LocalDateTime endTime, BigDecimal price) {
        this.movie = movie;
        this.screen = screen;
        this.startTime = startTime;
        this.endTime = endTime;
        this.price = price;
    }

    public boolean hasStarted(LocalDateTime now) {
        return !startTime.isAfter(now);
    }
}
