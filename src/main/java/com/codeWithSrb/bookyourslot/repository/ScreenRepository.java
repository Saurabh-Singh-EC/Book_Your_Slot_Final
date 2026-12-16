package com.codeWithSrb.bookyourslot.repository;

import com.codeWithSrb.bookyourslot.dto.admin.ScreenResponseDTO;
import com.codeWithSrb.bookyourslot.model.Screen;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.Optional;

public interface ScreenRepository extends JpaRepository<Screen, Long> {

    Optional<Screen> findByName(String name);

    boolean existsByName(String name);

    /** Every screen with its layout, worked out from its seats, by name. */
    @Query("""
            select new com.codeWithSrb.bookyourslot.dto.admin.ScreenResponseDTO(
                sc.id, sc.name, count(distinct s.rowLabel), max(s.seatNumber), count(s))
            from Seat s join s.screen sc
            group by sc.id, sc.name
            order by sc.name""")
    List<ScreenResponseDTO> findAllWithLayout();
}
