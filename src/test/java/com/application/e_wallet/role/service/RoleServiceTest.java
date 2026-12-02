package com.application.e_wallet.role.service;

import com.application.e_wallet.audit.service.AuditService;
import com.application.e_wallet.common.exception.BadRequestException;
import com.application.e_wallet.module.entity.ModuleEntity;
import com.application.e_wallet.permission.entity.PermissionEntity;
import com.application.e_wallet.permission.repository.PermissionRepository;
import com.application.e_wallet.role.dto.RoleListResponse;
import com.application.e_wallet.role.entity.RoleEntity;
import com.application.e_wallet.role.repository.RoleRepository;
import com.application.e_wallet.user.entity.UserEntity;
import com.application.e_wallet.user.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Four roles: the admin keeps everything and only an admin changes STAFF; agent and customer access is fixed and never listed. */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class RoleServiceTest {

    @Mock private RoleRepository roleRepository;
    @Mock private PermissionRepository permissionRepository;
    @Mock private UserRepository userRepository;
    @Mock private AuditService auditService;
    @InjectMocks private RoleService service;

    private PermissionEntity dashboard, customersView, ledger, topup;
    private RoleEntity admin, staff, agent;
    private UserEntity adminUser, staffUser;

    private static PermissionEntity perm(String name, String moduleName, String audience) {
        ModuleEntity module = ModuleEntity.builder().id(UUID.randomUUID()).name(moduleName).description(moduleName).build();
        return PermissionEntity.builder().id(UUID.randomUUID()).name(name).description(name).module(module).audience(audience).build();
    }

    @BeforeEach
    void setUp() {
        dashboard = perm("DASHBOARD_VIEW", "DASHBOARD", "STAFF");
        customersView = perm("CUSTOMER_RECORDS_VIEW", "CUSTOMERS", "STAFF");
        ledger = perm("LEDGER_VIEW", "LEDGER", "STAFF");
        topup = perm("TOPUP_CREATE", "TRANSACTION", "SELF");

        admin = RoleEntity.builder().id(UUID.randomUUID()).name("ADMIN").description("Admin")
                .permissions(new HashSet<>(Set.of(dashboard, customersView, ledger))).build();
        staff = RoleEntity.builder().id(UUID.randomUUID()).name("STAFF").description("Staff")
                .permissions(new HashSet<>(Set.of(dashboard))).build();
        agent = RoleEntity.builder().id(UUID.randomUUID()).name("AGENT").description("Agent")
                .permissions(new HashSet<>(Set.of(topup))).build();
        adminUser = UserEntity.builder().id(UUID.randomUUID()).role(admin).build();
        staffUser = UserEntity.builder().id(UUID.randomUUID()).role(staff).build();

        when(roleRepository.findAll()).thenReturn(List.of(agent, staff, admin));
        when(roleRepository.findById(admin.getId())).thenReturn(Optional.of(admin));
        when(roleRepository.findById(staff.getId())).thenReturn(Optional.of(staff));
        when(roleRepository.findById(agent.getId())).thenReturn(Optional.of(agent));
        when(permissionRepository.findAll()).thenReturn(List.of(dashboard, customersView, ledger, topup));
        when(userRepository.findById(adminUser.getId())).thenReturn(Optional.of(adminUser));
        when(userRepository.findById(staffUser.getId())).thenReturn(Optional.of(staffUser));
        when(userRepository.countByRoleId(any())).thenReturn(2L);
        when(roleRepository.save(any(RoleEntity.class))).thenAnswer(i -> i.getArgument(0));
    }

    @Test
    void listsOnlyTheAdminAndStaffRolesAndOnlyBackOfficePermissionsGroupedByMenuItem() {
        RoleListResponse response = service.listRoles();

        assertThat(response.roles()).extracting("name").containsExactly("ADMIN", "STAFF");
        assertThat(response.roles().get(0).editable()).isFalse();
        assertThat(response.roles().get(1).editable()).isTrue();
        assertThat(response.modules()).extracting("name").containsExactlyInAnyOrder("DASHBOARD", "CUSTOMERS", "LEDGER");
        assertThat(response.modules().stream().flatMap(m -> m.permissions().stream()).map(p -> p.name()).toList()).doesNotContain("TOPUP_CREATE");
    }

    @Test
    void agentAndCustomerAccessIsListedForInformationWithTheirOwnPermissions() {
        RoleEntity customer = RoleEntity.builder().id(UUID.randomUUID()).name("CUSTOMER").description("Customer")
                .permissions(new HashSet<>(Set.of(perm("WALLET_VIEW", "WALLET", "SELF")))).build();
        when(roleRepository.findAll()).thenReturn(List.of(customer, agent, staff, admin));

        RoleListResponse response = service.listRoles();

        assertThat(response.fixedRoles()).extracting("name").containsExactly("AGENT", "CUSTOMER");
        assertThat(response.fixedRoles().get(0).permissions()).extracting("name").containsExactly("TOPUP_CREATE");
        assertThat(response.fixedRoles().get(1).permissions()).extracting("name").containsExactly("WALLET_VIEW");
        assertThat(response.fixedRoles().get(0).userCount()).isEqualTo(2L);
    }

    @Test
    void anAdminReplacesWhatStaffMayDoAndTheAuditEntryHoldsBeforeAndAfter() {
        service.updatePermissions(adminUser.getId(), staff.getId(), Set.of("DASHBOARD_VIEW", "LEDGER_VIEW"), "Finance needs the ledger", "10.0.0.1");

        assertThat(staff.getPermissions()).extracting(PermissionEntity::getName).containsExactlyInAnyOrder("DASHBOARD_VIEW", "LEDGER_VIEW");
        ArgumentCaptor<Object> before = ArgumentCaptor.forClass(Object.class);
        ArgumentCaptor<Object> after = ArgumentCaptor.forClass(Object.class);
        verify(auditService).record(eq(adminUser.getId()), eq("ROLE_PERMISSIONS_UPDATE"), eq("ROLE"), eq(staff.getId()),
                before.capture(), after.capture(), eq("Finance needs the ledger"), eq("10.0.0.1"));
        assertThat(before.getValue().toString()).contains("DASHBOARD_VIEW").doesNotContain("LEDGER_VIEW");
        assertThat(after.getValue().toString()).contains("LEDGER_VIEW");
    }

    @Test
    void aStaffMemberCannotChangeAnyRoleEvenWithRoleViewAccess() {
        assertThatThrownBy(() -> service.updatePermissions(staffUser.getId(), staff.getId(), Set.of("DASHBOARD_VIEW", "LEDGER_VIEW"), null, "ip"))
                .isInstanceOf(BadRequestException.class).hasMessageContaining("Only an admin");
        verify(roleRepository, never()).save(any());
    }

    @Test
    void theAdminRoleAlwaysHasEverythingAndCannotBeChanged() {
        assertThatThrownBy(() -> service.updatePermissions(adminUser.getId(), admin.getId(), Set.of("DASHBOARD_VIEW"), null, "ip"))
                .isInstanceOf(BadRequestException.class).hasMessageContaining("cannot be changed");
        verify(roleRepository, never()).save(any());
        verify(auditService, never()).record(any(), anyString(), anyString(), any(), any(), any(), any(), any());
    }

    @Test
    void agentAndCustomerAccessIsFixed() {
        assertThatThrownBy(() -> service.updatePermissions(adminUser.getId(), agent.getId(), Set.of("DASHBOARD_VIEW"), null, "ip"))
                .isInstanceOf(BadRequestException.class).hasMessageContaining("Only the STAFF role");
        verify(roleRepository, never()).save(any());
    }

    @Test
    void rejectsUnknownPermissionsAndPermissionsThatBelongToAgentsAndCustomers() {
        assertThatThrownBy(() -> service.updatePermissions(adminUser.getId(), staff.getId(), Set.of("DROP_TABLES"), null, "ip"))
                .isInstanceOf(BadRequestException.class).hasMessageContaining("DROP_TABLES");
        assertThatThrownBy(() -> service.updatePermissions(adminUser.getId(), staff.getId(), Set.of("TOPUP_CREATE"), null, "ip"))
                .isInstanceOf(BadRequestException.class).hasMessageContaining("Not a back-office permission");
        verify(roleRepository, never()).save(any());
    }
}
