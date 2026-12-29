package com.tdd.bookyourslot.repository;

import com.tdd.bookyourslot.model.ResetPassword;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.Optional;

public interface ResetPasswordRepository extends JpaRepository<ResetPassword, Long> {

    @Modifying
    @Query("delete from ResetPassword rp where rp.email = :email")
    void deleteByEmail(@Param("email") String email);

    Optional<ResetPassword> findByKeyHash(String keyHash);

    /** The links of these emails that no account has any more. */
    @Modifying
    @Query("""
            delete from ResetPassword rp where rp.email in :emails
            and not exists (select u.id from User u where u.email = rp.email)""")
    void deleteOrphanedLinksOf(@Param("emails") Collection<String> emails);
}
