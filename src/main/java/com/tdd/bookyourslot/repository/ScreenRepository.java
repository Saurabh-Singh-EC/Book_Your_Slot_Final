package com.tdd.bookyourslot.repository;

import com.tdd.bookyourslot.dto.catalog.ScreenResponseDTO;
import com.tdd.bookyourslot.model.Screen;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;

public interface ScreenRepository extends JpaRepository<Screen, Long> {

    boolean existsByName(String name);

    @Query("""
            select new com.tdd.bookyourslot.dto.catalog.ScreenResponseDTO(
                sc.id, sc.name, count(distinct s.rowLabel), max(s.seatNumber), count(s))
            from Seat s join s.screen sc
            group by sc.id, sc.name
            order by sc.name""")
    List<ScreenResponseDTO> findAllWithLayout();
}
