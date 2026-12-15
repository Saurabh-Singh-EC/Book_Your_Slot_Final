package com.codeWithSrb.bookyourslot.model;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** A physical seat in a screen, e.g. row "C", number 7. */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(
        name = "seat",
        uniqueConstraints = @UniqueConstraint(name = "uk_seat_screen_row_number", columnNames = {"fk_screen_id", "row_label", "seat_number"})
)
public class Seat {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "fk_screen_id", nullable = false)
    private Screen screen;

    @Column(name = "row_label", nullable = false, length = 2)
    private String rowLabel;

    @Column(name = "seat_number", nullable = false)
    private int seatNumber;

    public Seat(Screen screen, String rowLabel, int seatNumber) {
        this.screen = screen;
        this.rowLabel = rowLabel;
        this.seatNumber = seatNumber;
    }

    /** Human-readable label, e.g. "C7". */
    public String getLabel() {
        return rowLabel + seatNumber;
    }
}
