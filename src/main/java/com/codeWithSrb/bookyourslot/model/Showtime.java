package com.codeWithSrb.bookyourslot.model;

import com.codeWithSrb.bookyourslot.enumeration.ShowtimeStatus;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.ColumnDefault;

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

    /** A show is never moved: it runs as scheduled or is cancelled. The default fills rows created before this column. */
    @Enumerated(EnumType.STRING)
    @ColumnDefault("'SCHEDULED'")
    @Column(nullable = false, length = 20)
    private ShowtimeStatus status = ShowtimeStatus.SCHEDULED;

    @Column(name = "cancelled_at")
    private LocalDateTime cancelledAt;

    /** Why the cinema cancelled the show; shown to the customers whose bookings were cancelled. */
    @Column(name = "cancellation_reason", length = 500)
    private String cancellationReason;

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

    public boolean isCancelled() {
        return status == ShowtimeStatus.CANCELLED;
    }

    /** Marks the show cancelled. Its bookings and seats are released separately, under the show's exclusive lock. */
    public void cancel(LocalDateTime now, String reason) {
        this.status = ShowtimeStatus.CANCELLED;
        this.cancelledAt = now;
        this.cancellationReason = reason;
    }
}
