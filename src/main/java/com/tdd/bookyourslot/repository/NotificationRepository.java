package com.tdd.bookyourslot.repository;

import com.tdd.bookyourslot.model.Notification;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface NotificationRepository extends JpaRepository<Notification, Long> {

    Page<Notification> findByUserIdOrderByCreatedAtDescIdDesc(Long userId, Pageable pageable);

    long countByUserIdAndReadAtIsNull(Long userId);

    /** The notification, only if it belongs to the user. */
    Optional<Notification> findByIdAndUserId(Long id, Long userId);
}
