package com.tdd.bookyourslot.service;

import com.tdd.bookyourslot.model.Role;
import com.tdd.bookyourslot.repository.RoleRepository;
import org.springframework.stereotype.Service;

import java.util.Optional;

@Service
public class RoleService {

    private final RoleRepository roleRepository;

    public RoleService(RoleRepository roleRepository) {
        this.roleRepository = roleRepository;
    }

    public Role getRoleByUserId(int id) {
        return roleRepository.findRoleByUserId(id);
    }

    public Optional<Role> getRoleByName(String name) {
        return roleRepository.findByName(name);
    }
}