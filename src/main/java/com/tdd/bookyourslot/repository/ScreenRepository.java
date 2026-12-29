package com.tdd.bookyourslot.repository;

import com.tdd.bookyourslot.dto.catalog.ScreenResponseDTO;
import com.tdd.bookyourslot.model.Screen;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface ScreenRepository extends JpaRepository<Screen, Long> {

    boolean existsByName(String name);

    /**
     * The screen with an exclusive lock (FOR UPDATE) until the transaction ends. Schedulings on one screen take it,
     * so they run one at a time and an overlap check cannot miss a show saved at the same moment; a database
     * constraint cannot express "time ranges must not overlap".
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select sc from Screen sc where sc.id = :id")
    Optional<Screen> findByIdForUpdate(@Param("id") Long id);

    @Query("""
            select new com.tdd.bookyourslot.dto.catalog.ScreenResponseDTO(
                sc.id, sc.name, count(distinct s.rowLabel), max(s.seatNumber), count(s))
            from Seat s join s.screen sc
            group by sc.id, sc.name
            order by sc.name""")
    List<ScreenResponseDTO> findAllWithLayout();
}
