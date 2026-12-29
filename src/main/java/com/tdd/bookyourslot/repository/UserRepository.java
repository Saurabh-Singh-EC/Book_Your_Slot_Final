package com.tdd.bookyourslot.repository;

import com.tdd.bookyourslot.model.User;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface UserRepository extends JpaRepository<User, Long> {

    Optional<User> findByEmail(String email);

    /**
     * Customers who never verified their email, have nothing attached, and got no verification email after
     * {@code sentUntil} (or none at all).
     */
    @Query("""
            select u from User u where u.emailVerifiedAt is null and u.role = USER and u.deletedAt is null
            and not exists (select b.id from Booking b where b.user = u)
            and not exists (select n.id from Notification n where n.user = u)
            and not exists (select ev.id from EmailVerification ev where ev.user = u and ev.createdAt > :sentUntil)""")
    List<User> findUnverifiedWithoutEmailSince(@Param("sentUntil") LocalDateTime sentUntil);

    /** Of these users, deletes those still unverified and without a verification link; returns how many. */
    @Modifying
    @Query("""
            delete from User u where u.id in :ids and u.emailVerifiedAt is null
            and not exists (select ev.id from EmailVerification ev where ev.user = u)""")
    int deleteUnverifiedWithoutLink(@Param("ids") Collection<Long> ids);
}
