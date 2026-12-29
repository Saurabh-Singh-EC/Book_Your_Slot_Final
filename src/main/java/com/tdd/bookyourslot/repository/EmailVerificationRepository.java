package com.tdd.bookyourslot.repository;

import com.tdd.bookyourslot.model.EmailVerification;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface EmailVerificationRepository extends JpaRepository<EmailVerification, Long> {

    @Modifying
    @Query("delete from EmailVerification ev where ev.user.id = :userId")
    void deleteByUserId(@Param("userId") Long userId);

    @Query("select ev from EmailVerification ev join fetch ev.user where ev.keyHash = :keyHash")
    Optional<EmailVerification> findByKeyHash(@Param("keyHash") String keyHash);

    Optional<EmailVerification> findFirstByUserIdOrderByCreatedAtDesc(Long userId);
}
