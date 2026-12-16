package com.tdd.bookyourslot.service;

import com.tdd.bookyourslot.model.Role;
import com.tdd.bookyourslot.model.UserRole;
import com.tdd.bookyourslot.repository.UserRoleRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class UserRoleService {

    private final UserRoleRepository userRoleRepository;

    public UserRoleService(UserRoleRepository userRoleRepository) {
        this.userRoleRepository = userRoleRepository;
    }

    public UserRole saveNewUserRole(UserRole userRole) {
        return userRoleRepository.save(userRole);
    }

    /** Gives the user a different role. Their current access tokens keep the old permissions until they expire. */
    @Transactional
    public void changeRole(int userId, Role role) {
        UserRole userRole = userRoleRepository.findByUserInfoId(userId)
                .orElseThrow(() -> new IllegalStateException("User " + userId + " has no role."));
        userRole.setRole(role);
    }
}
