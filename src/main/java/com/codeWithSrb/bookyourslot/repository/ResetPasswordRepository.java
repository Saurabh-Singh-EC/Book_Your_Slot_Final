package com.codeWithSrb.bookyourslot.repository;

import com.codeWithSrb.bookyourslot.model.ResetPassword;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface ResetPasswordRepository extends JpaRepository<ResetPassword, Long> {

    @Modifying
    @Query("delete from ResetPassword rp where rp.email = :email")
    void deleteByEmail(@Param("email") String email);

    Optional<ResetPassword> findByResetUrl(String resetUrl);
}
