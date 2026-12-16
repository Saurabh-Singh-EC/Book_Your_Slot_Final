package com.codeWithSrb.bookyourslot.repository;

import com.codeWithSrb.bookyourslot.model.Seat;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;

public interface SeatRepository extends JpaRepository<Seat, Long> {

    List<Seat> findByScreenIdOrderByRowLabelAscSeatNumberAsc(Long screenId);

    /** The given seats that belong to the screen, by id. Seats of other screens are left out. */
    List<Seat> findByScreenIdAndIdInOrderById(Long screenId, Collection<Long> ids);
}
