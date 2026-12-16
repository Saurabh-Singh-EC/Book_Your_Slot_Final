package com.tdd.bookyourslot.repository;

import com.tdd.bookyourslot.model.UserRole;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface UserRoleRepository extends JpaRepository<UserRole, Integer> {

    Optional<UserRole> findByUserInfoId(int userId);
}
