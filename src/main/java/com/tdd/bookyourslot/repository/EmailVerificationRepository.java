package com.tdd.bookyourslot.repository;

import com.tdd.bookyourslot.model.EmailVerification;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.Optional;

public interface EmailVerificationRepository extends JpaRepository<EmailVerification, Long> {

    @Modifying
    @Query("delete from EmailVerification ev where ev.user.id = :userId")
    void deleteByUserId(@Param("userId") Long userId);

    @Query("select ev from EmailVerification ev join fetch ev.user where ev.keyHash = :keyHash")
    Optional<EmailVerification> findByKeyHash(@Param("keyHash") String keyHash);

    /**
     * Replaces the user's link only if it was created at or before {@code createdUntil}, in one statement: requests
     * arriving together wait for the row, and the database checks the condition again on the version the first one
     * wrote. Returns 1 if replaced, 0 if the link is newer or the user has none.
     */
    @Modifying
    @Query("""
            update EmailVerification ev set ev.keyHash = :keyHash, ev.createdAt = :createdAt, ev.expiresAt = :expiresAt
            where ev.user.id = :userId and ev.createdAt <= :createdUntil""")
    int replaceIfCreatedUntil(@Param("userId") Long userId, @Param("keyHash") String keyHash,
                              @Param("createdAt") LocalDateTime createdAt, @Param("expiresAt") LocalDateTime expiresAt,
                              @Param("createdUntil") LocalDateTime createdUntil);

    boolean existsByUserId(Long userId);

    /** The links of these users sent at or before {@code sentUntil}; a newer one stays. */
    @Modifying
    @Query("delete from EmailVerification ev where ev.user.id in :userIds and ev.createdAt <= :sentUntil")
    void deleteOfUsersSentUntil(@Param("userIds") Collection<Long> userIds, @Param("sentUntil") LocalDateTime sentUntil);
}
