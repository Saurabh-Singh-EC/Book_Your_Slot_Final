package com.codeWithSrb.bookyourslot.repository;

import com.codeWithSrb.bookyourslot.model.Seat;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;

@Repository
public interface SeatRepository extends JpaRepository<Seat, Long> {

    List<Seat> findByScreenIdOrderByRowLabelAscSeatNumberAsc(Long screenId);

    long countByScreenId(Long screenId);

    /** The given seats that belong to the screen, by id. Seats of other screens are left out. */
    List<Seat> findByScreenIdAndIdInOrderById(Long screenId, Collection<Long> ids);
}
