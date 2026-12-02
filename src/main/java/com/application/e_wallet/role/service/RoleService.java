package com.application.e_wallet.role.service;

import com.application.e_wallet.audit.service.AuditService;
import com.application.e_wallet.common.exception.BadRequestException;
import com.application.e_wallet.permission.entity.PermissionEntity;
import com.application.e_wallet.permission.repository.PermissionRepository;
import com.application.e_wallet.role.dto.FixedRole;
import com.application.e_wallet.role.dto.ModuleGroup;
import com.application.e_wallet.role.dto.PermissionItem;
import com.application.e_wallet.role.dto.RoleItem;
import com.application.e_wallet.role.dto.RoleListResponse;
import com.application.e_wallet.role.entity.RoleEntity;
import com.application.e_wallet.role.repository.RoleRepository;
import com.application.e_wallet.user.entity.UserEntity;
import com.application.e_wallet.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Four roles: ADMIN holds every back-office permission and cannot be changed, STAFF is what an admin ticks,
 * AGENT and CUSTOMER are fixed self-service roles. Only back-office (STAFF audience) permissions are ever listed or ticked.
 */
@Service
@RequiredArgsConstructor
public class RoleService {

    public static final String ADMIN_ROLE = "ADMIN";
    public static final String STAFF_ROLE = "STAFF";
    private static final List<String> FIXED_ROLES = List.of("AGENT", "CUSTOMER");
    static final String BACK_OFFICE = "STAFF";

    private final RoleRepository roleRepository;
    private final PermissionRepository permissionRepository;
    private final UserRepository userRepository;
    private final AuditService auditService;

    /** The two back-office roles with their ticks, and the back-office permissions grouped by menu item. */
    @Transactional(readOnly = true)
    public RoleListResponse listRoles() {
        List<RoleItem> roles = roleRepository.findAll().stream()
                .filter(r -> ADMIN_ROLE.equals(r.getName()) || STAFF_ROLE.equals(r.getName()))
                .sorted(Comparator.comparing((RoleEntity r) -> !ADMIN_ROLE.equals(r.getName())))
                .map(this::toItem)
                .toList();

        Map<String, List<PermissionEntity>> byModule = permissionRepository.findAll().stream()
                .filter(p -> BACK_OFFICE.equals(p.getAudience()))
                .collect(Collectors.groupingBy(p -> p.getModule().getName()));
        List<ModuleGroup> modules = byModule.entrySet().stream()
                .sorted(Map.Entry.comparingByKey())
                .map(e -> new ModuleGroup(
                        e.getKey(),
                        e.getValue().get(0).getModule().getDescription(),
                        e.getValue().stream()
                                .sorted(Comparator.comparing(PermissionEntity::getName))
                                .map(p -> new PermissionItem(p.getName(), p.getDescription()))
                                .toList()))
                .toList();

        // What agents and customers can do is set by the system and shown for information only.
        List<FixedRole> fixed = roleRepository.findAll().stream()
                .filter(r -> FIXED_ROLES.contains(r.getName()))
                .sorted(Comparator.comparing(r -> FIXED_ROLES.indexOf(r.getName())))
                .map(r -> new FixedRole(r.getName(), r.getDescription(), r.getId() == null ? 0 : userRepository.countByRoleId(r.getId()),
                        r.getPermissions().stream()
                                .sorted(Comparator.comparing(PermissionEntity::getName))
                                .map(p -> new PermissionItem(p.getName(), p.getDescription()))
                                .toList()))
                .toList();

        return new RoleListResponse(roles, modules, fixed);
    }

    /**
     * Replaces what the STAFF role may do. Only an admin can do this, and only for STAFF: the admin keeps everything and
     * the agent and customer roles are fixed. A change reaches signed-in users when their access token is next refreshed
     * (within 15 minutes).
     */
    @Transactional
    public RoleItem updatePermissions(UUID actorId, UUID roleId, Set<String> requested, String reason, String ip) {
        RoleEntity role = roleRepository.findById(roleId)
                .orElseThrow(() -> new BadRequestException("Role not found"));
        UserEntity actor = userRepository.findById(actorId)
                .orElseThrow(() -> new IllegalStateException("Authenticated user not found"));

        if (!ADMIN_ROLE.equals(actor.getRole().getName())) {
            throw new BadRequestException("Only an admin can change what a role may do.");
        }
        if (ADMIN_ROLE.equals(role.getName())) {
            throw new BadRequestException("The ADMIN role always has every permission and cannot be changed.");
        }
        if (!STAFF_ROLE.equals(role.getName())) {
            throw new BadRequestException("Only the STAFF role can be changed. Agent and customer access is fixed.");
        }

        Map<String, PermissionEntity> known = permissionRepository.findAll().stream()
                .collect(Collectors.toMap(PermissionEntity::getName, p -> p));
        List<String> unknown = requested.stream().filter(n -> !known.containsKey(n)).sorted().toList();
        if (!unknown.isEmpty()) {
            throw new BadRequestException("Unknown permission: " + String.join(", ", unknown));
        }
        List<String> notBackOffice = requested.stream().filter(n -> !BACK_OFFICE.equals(known.get(n).getAudience())).sorted().toList();
        if (!notBackOffice.isEmpty()) {
            throw new BadRequestException("Not a back-office permission: " + String.join(", ", notBackOffice));
        }

        List<String> before = names(role.getPermissions());
        role.getPermissions().clear();
        role.getPermissions().addAll(requested.stream().map(known::get).collect(Collectors.toCollection(HashSet::new)));
        RoleEntity saved = roleRepository.save(role);
        List<String> after = names(saved.getPermissions());

        auditService.record(actorId, "ROLE_PERMISSIONS_UPDATE", "ROLE", saved.getId(),
                Map.of("role", saved.getName(), "permissions", before),
                Map.of("role", saved.getName(), "permissions", after),
                reason, ip);
        return toItem(saved);
    }

    private RoleItem toItem(RoleEntity role) {
        // Only back-office permissions are shown: agent and customer ones are fixed and never ticked here.
        List<String> permissions = role.getPermissions().stream().filter(p -> BACK_OFFICE.equals(p.getAudience())).map(PermissionEntity::getName).sorted().toList();
        long users = role.getId() == null ? 0 : userRepository.countByRoleId(role.getId());
        return new RoleItem(role.getId(), role.getName(), role.getDescription(), permissions.size(), users, permissions, STAFF_ROLE.equals(role.getName()));
    }

    private static List<String> names(Set<PermissionEntity> permissions) {
        return permissions.stream().map(PermissionEntity::getName).sorted().toList();
    }
}
