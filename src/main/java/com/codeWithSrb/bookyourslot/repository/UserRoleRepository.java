package com.codeWithSrb.bookyourslot.repository;

import com.codeWithSrb.bookyourslot.model.UserRole;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface UserRoleRepository extends JpaRepository<UserRole, Integer> {

    Optional<UserRole> findByUserInfoId(int userId);
}
