package com.tdd.bookyourslot.repository;

import com.tdd.bookyourslot.model.Notification;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface NotificationRepository extends JpaRepository<Notification, Long> {

    Page<Notification> findByUserIdOrderByCreatedAtDescIdDesc(Long userId, Pageable pageable);

    long countByUserIdAndReadAtIsNull(Long userId);

    /** The notification, only if it belongs to the user. */
    Optional<Notification> findByIdAndUserId(Long id, Long userId);

    @Modifying
    @Query("delete from Notification n where n.user.id = :userId")
    void deleteByUserId(@Param("userId") Long userId);
}
