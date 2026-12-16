package com.codeWithSrb.bookyourslot.repository;

import com.codeWithSrb.bookyourslot.model.Role;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface RoleRepository extends JpaRepository<Role, Integer> {

    Optional<Role> findByName(String name);

    @Query("select ur.role from UserRole ur where ur.userInfo.id = :userId")
    Role findRoleByUserId(@Param("userId") int userId);
}
