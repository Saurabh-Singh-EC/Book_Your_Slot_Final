package com.codeWithSrb.bookyourslot.repository;

import com.codeWithSrb.bookyourslot.model.Screen;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface ScreenRepository extends JpaRepository<Screen, Long> {

    Optional<Screen> findByName(String name);

    boolean existsByName(String name);
}
