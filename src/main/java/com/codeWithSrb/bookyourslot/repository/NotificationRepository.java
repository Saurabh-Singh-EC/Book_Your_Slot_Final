package com.codeWithSrb.bookyourslot.repository;

import com.codeWithSrb.bookyourslot.model.Notification;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface NotificationRepository extends JpaRepository<Notification, Long> {

    List<Notification> findByUserIdOrderByCreatedAtDescIdDesc(int userId);

    /** The notification, only if it belongs to the user. */
    Optional<Notification> findByIdAndUserId(Long id, int userId);
}
