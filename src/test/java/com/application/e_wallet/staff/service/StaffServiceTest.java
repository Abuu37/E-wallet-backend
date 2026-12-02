package com.application.e_wallet.staff.service;

import com.application.e_wallet.auth.repository.UserSessionRepository;
import com.application.e_wallet.common.exception.BadRequestException;
import com.application.e_wallet.common.exception.DuplicationResourceException;
import com.application.e_wallet.common.validation.PhoneNumberNormalizer;
import com.application.e_wallet.otp.service.OtpGenerator;
import com.application.e_wallet.role.entity.RoleEntity;
import com.application.e_wallet.role.repository.RoleRepository;
import com.application.e_wallet.staff.dto.StaffCreationRequest;
import com.application.e_wallet.staff.dto.StaffOnboardResponse;
import com.application.e_wallet.staff.dto.StaffUpdateRequest;
import com.application.e_wallet.staff.dto.StaffUpdateResponse;
import com.application.e_wallet.staff.entity.StaffEntity;
import com.application.e_wallet.staff.entity.StaffStatus;
import com.application.e_wallet.staff.repository.StaffRepository;
import com.application.e_wallet.user.entity.UserEntity;
import com.application.e_wallet.user.entity.UserStatus;
import com.application.e_wallet.user.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class StaffServiceTest {

    @Mock private StaffRepository staffRepository;
    @Mock private UserRepository userRepository;
    @Mock private RoleRepository roleRepository;
    @Mock private UserSessionRepository userSessionRepository;
    @Mock private PhoneNumberNormalizer phoneNumberNormalizer;
    @Mock private OtpGenerator otpGenerator;
    @Mock private PasswordEncoder pinEncoder;
    @Mock private com.application.e_wallet.notification.Notifier notifier;

        @Mock private com.application.e_wallet.common.identifier.IdentifierService identifierService;

@Mock private com.application.e_wallet.audit.service.AuditService auditService;

    @InjectMocks
    private StaffService staffService;

    @org.junit.jupiter.api.BeforeEach
    void stubIdentifiers() {
        org.mockito.Mockito.lenient().when(identifierService.nextStaffNumber()).thenReturn("ST-0005");
    }

    @Test
    void createStaffBuildsUserAndStaffProfileWithCreatedBy() {
        StaffCreationRequest request = new StaffCreationRequest(
                "Jane", "M", "Doe", "jane.doe@example.com", "0712345678", "Accountant", "ADMIN"
        );

        RoleEntity adminRole = RoleEntity.builder().id(UUID.randomUUID()).name("ADMIN").build();

        UUID adminUserId = UUID.randomUUID();
        UserEntity admin = UserEntity.builder().id(adminUserId).role(adminRole).build();

        lenient().when(userRepository.existsByEmail(anyString())).thenReturn(false);
        lenient().when(userRepository.existsByPhone(anyString())).thenReturn(false);
        when(phoneNumberNormalizer.normalize("0712345678")).thenReturn("+255712345678");
        when(roleRepository.findByName("ADMIN")).thenReturn(Optional.of(adminRole));
        when(otpGenerator.generate(4)).thenReturn("1234");
        when(pinEncoder.encode(anyString())).thenReturn("hashed-pin");
        when(userRepository.findById(adminUserId)).thenReturn(Optional.of(admin));

        UUID userId = UUID.randomUUID();
        when(userRepository.save(any())).thenAnswer(inv -> {
            UserEntity user = inv.getArgument(0);
            user.setId(userId);
            return user;
        });

        UUID staffId = UUID.randomUUID();
        when(staffRepository.save(any())).thenAnswer(inv -> {
            StaffEntity staff = inv.getArgument(0);
            staff.setId(staffId);
            return staff;
        });

        StaffOnboardResponse response = staffService.createStaff(adminUserId, request);

        assertThat(response.firstName()).isEqualTo("Jane");
        assertThat(response.jobTitle()).isEqualTo("Accountant");
        assertThat(response.status()).isEqualTo(StaffStatus.ACTIVE.name());

        ArgumentCaptor<StaffEntity> staffCaptor = ArgumentCaptor.forClass(StaffEntity.class);
        verify(staffRepository).save(staffCaptor.capture());
        assertThat(staffCaptor.getValue().getCreatedBy()).isEqualTo(admin);

        ArgumentCaptor<UserEntity> userCaptor = ArgumentCaptor.forClass(UserEntity.class);
        verify(userRepository).save(userCaptor.capture());
        assertThat(userCaptor.getValue().getRole()).isEqualTo(adminRole);
        assertThat(userCaptor.getValue().getLoginUsername()).isEqualTo("ST-0005");
    }

    @Test
    void getStaffThrowsWhenNotFound() {
        UUID staffId = UUID.randomUUID();
        when(staffRepository.findById(staffId)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> staffService.getStaff(staffId))
                .isInstanceOf(BadRequestException.class);
    }

    @Test
    void updateStaffUpdatesEditableFieldsOnly() {
        UUID staffId = UUID.randomUUID();
        StaffEntity staff = StaffEntity.builder()
                .id(staffId)
                .firstName("Old")
                .middleName("O")
                .lastName("Name")
                .jobTitle("Clerk")
                .status(StaffStatus.ACTIVE)
                .build();

        when(staffRepository.findById(staffId)).thenReturn(Optional.of(staff));
        when(staffRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        StaffUpdateRequest request = new StaffUpdateRequest("New", "N", "Name", "Senior Accountant", null);

        StaffUpdateResponse response = staffService.updateStaff(UUID.randomUUID(), staffId, request);

        assertThat(response.firstName()).isEqualTo("New");
        assertThat(response.jobTitle()).isEqualTo("Senior Accountant");
    }

    @Test
    void deactivateStaffSetsBothUserAndStaffStatusAndRevokesSessions() {
        UUID staffId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();

        UserEntity user = UserEntity.builder().id(userId).status(UserStatus.ACTIVE).build();
        StaffEntity staff = StaffEntity.builder().id(staffId).user(user).status(StaffStatus.ACTIVE).build();

        when(staffRepository.findById(staffId)).thenReturn(Optional.of(staff));
        when(userRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(staffRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        staffService.deactivateStaff(staffId);

        assertThat(user.getStatus()).isEqualTo(UserStatus.DISABLED);
        assertThat(staff.getStatus()).isEqualTo(StaffStatus.DISABLED);
        verify(userSessionRepository).deleteAllByUserId(userId);
    }

    @Test
    void anAdministratorCanResetAStaffPinWhichSendsANewOneTimePinAndEndsEverySession() {
        UUID staffId = UUID.randomUUID();
        UserEntity user = UserEntity.builder().id(UUID.randomUUID()).email("staff@example.com").phone("+255712345678")
                .pinHash("old").status(com.application.e_wallet.user.entity.UserStatus.ACTIVE).build();
        com.application.e_wallet.staff.entity.StaffEntity staff = com.application.e_wallet.staff.entity.StaffEntity.builder()
                .id(staffId).user(user).staffNo("ST-0005").build();
        org.mockito.Mockito.when(staffRepository.findById(staffId)).thenReturn(java.util.Optional.of(staff));
        org.mockito.Mockito.when(otpGenerator.generate(org.mockito.ArgumentMatchers.anyInt())).thenReturn("7391");
        org.mockito.Mockito.when(pinEncoder.encode("7391")).thenReturn("one-time-hash");

        staffService.resetPin(staffId);

        org.assertj.core.api.Assertions.assertThat(user.getPinHash()).isEqualTo("one-time-hash");
        org.assertj.core.api.Assertions.assertThat(user.getStatus()).isEqualTo(com.application.e_wallet.user.entity.UserStatus.PIN_CHANGE_REQUIRED);
        org.mockito.Mockito.verify(userSessionRepository).deleteAllByUserId(user.getId());
        org.mockito.Mockito.verify(notifier).notify(org.mockito.ArgumentMatchers.eq(com.application.e_wallet.notification.NotificationKey.S5),
                org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.argThat(p -> "7391".equals(p.get("pin"))));
    }

    private UserEntity userWithRole(String roleName) {
        return UserEntity.builder().id(UUID.randomUUID()).role(RoleEntity.builder().id(UUID.randomUUID()).name(roleName).build()).build();
    }

    private void stubOnboarding(UserEntity creator, RoleEntity role) {
        lenient().when(userRepository.existsByEmail(anyString())).thenReturn(false);
        lenient().when(userRepository.existsByPhone(anyString())).thenReturn(false);
        when(phoneNumberNormalizer.normalize(anyString())).thenReturn("+255712345679");
        when(userRepository.findById(creator.getId())).thenReturn(Optional.of(creator));
        lenient().when(roleRepository.findByName(role.getName())).thenReturn(Optional.of(role));
        lenient().when(otpGenerator.generate(4)).thenReturn("1234");
        lenient().when(pinEncoder.encode(anyString())).thenReturn("hash");
        lenient().when(userRepository.save(any())).thenAnswer(inv -> { UserEntity u = inv.getArgument(0); u.setId(UUID.randomUUID()); return u; });
        lenient().when(staffRepository.save(any())).thenAnswer(inv -> { StaffEntity st = inv.getArgument(0); st.setId(UUID.randomUUID()); return st; });
    }

    @Test
    void newStaffAreStaffByDefaultNotAdmins() {
        UserEntity creator = userWithRole("ADMIN");
        RoleEntity staffRole = RoleEntity.builder().id(UUID.randomUUID()).name("STAFF").build();
        stubOnboarding(creator, staffRole);

        staffService.createStaff(creator.getId(), new StaffCreationRequest("Amina", null, "Said", "amina@example.com", "0712345679", "Support", null));

        ArgumentCaptor<UserEntity> saved = ArgumentCaptor.forClass(UserEntity.class);
        verify(userRepository).save(saved.capture());
        assertThat(saved.getValue().getRole().getName()).isEqualTo("STAFF");
    }

    @Test
    void onlyAnAdminCanCreateAnotherAdmin() {
        UserEntity creator = userWithRole("STAFF");
        RoleEntity adminRole = RoleEntity.builder().id(UUID.randomUUID()).name("ADMIN").build();
        stubOnboarding(creator, adminRole);

        assertThatThrownBy(() -> staffService.createStaff(creator.getId(), new StaffCreationRequest("Amina", null, "Said", "amina@example.com", "0712345679", "Support", "ADMIN")))
                .isInstanceOf(BadRequestException.class).hasMessageContaining("Only an admin");
        verify(userRepository, never()).save(any());
    }

    @Test
    void onlyAdminAndStaffAreOffered() {
        UserEntity creator = userWithRole("ADMIN");
        stubOnboarding(creator, RoleEntity.builder().id(UUID.randomUUID()).name("STAFF").build());

        assertThatThrownBy(() -> staffService.createStaff(creator.getId(), new StaffCreationRequest("Amina", null, "Said", "amina@example.com", "0712345679", "Support", "AGENT")))
                .isInstanceOf(BadRequestException.class).hasMessageContaining("Choose ADMIN or STAFF");
    }

    private StaffEntity staffOf(UserEntity user) {
        return StaffEntity.builder().id(UUID.randomUUID()).user(user).staffNo("ST-0009").firstName("A").middleName("").lastName("B").jobTitle("Clerk").status(StaffStatus.ACTIVE).build();
    }

    @Test
    void anAdminCanMoveSomeoneFromStaffToAdminAndItIsAudited() {
        UserEntity actor = userWithRole("ADMIN");
        UserEntity target = userWithRole("STAFF");
        StaffEntity staff = staffOf(target);
        RoleEntity adminRole = RoleEntity.builder().id(UUID.randomUUID()).name("ADMIN").build();
        when(staffRepository.findById(staff.getId())).thenReturn(Optional.of(staff));
        when(staffRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(userRepository.findById(actor.getId())).thenReturn(Optional.of(actor));
        when(roleRepository.findByName("ADMIN")).thenReturn(Optional.of(adminRole));

        staffService.updateStaff(actor.getId(), staff.getId(), new StaffUpdateRequest("A", null, "B", "Clerk", "ADMIN"));

        assertThat(target.getRole()).isSameAs(adminRole);
        verify(auditService).record(org.mockito.ArgumentMatchers.eq(actor.getId()), org.mockito.ArgumentMatchers.eq("STAFF_ROLE_CHANGE"), org.mockito.ArgumentMatchers.eq("STAFF"),
                org.mockito.ArgumentMatchers.eq(staff.getId()), any(), any(), any(), any());
    }

    @Test
    void aStaffMemberCannotChangeRolesYouCannotChangeYourOwnAndTheLastAdminStays() {
        UserEntity staffActor = userWithRole("STAFF");
        UserEntity target = userWithRole("STAFF");
        StaffEntity staff = staffOf(target);
        when(staffRepository.findById(staff.getId())).thenReturn(Optional.of(staff));
        when(userRepository.findById(staffActor.getId())).thenReturn(Optional.of(staffActor));
        when(roleRepository.findByName(anyString())).thenAnswer(inv -> Optional.of(RoleEntity.builder().id(UUID.randomUUID()).name(inv.getArgument(0)).build()));
        assertThatThrownBy(() -> staffService.updateStaff(staffActor.getId(), staff.getId(), new StaffUpdateRequest("A", null, "B", "Clerk", "ADMIN")))
                .isInstanceOf(BadRequestException.class).hasMessageContaining("Only an admin");

        UserEntity admin = userWithRole("ADMIN");
        StaffEntity self = staffOf(admin);
        when(staffRepository.findById(self.getId())).thenReturn(Optional.of(self));
        when(userRepository.findById(admin.getId())).thenReturn(Optional.of(admin));
        assertThatThrownBy(() -> staffService.updateStaff(admin.getId(), self.getId(), new StaffUpdateRequest("A", null, "B", "Clerk", "STAFF")))
                .isInstanceOf(BadRequestException.class).hasMessageContaining("your own role");

        UserEntity otherAdmin = userWithRole("ADMIN");
        StaffEntity lastAdmin = staffOf(otherAdmin);
        when(staffRepository.findById(lastAdmin.getId())).thenReturn(Optional.of(lastAdmin));
        when(userRepository.countByRoleId(otherAdmin.getRole().getId())).thenReturn(1L);
        assertThatThrownBy(() -> staffService.updateStaff(admin.getId(), lastAdmin.getId(), new StaffUpdateRequest("A", null, "B", "Clerk", "STAFF")))
                .isInstanceOf(BadRequestException.class).hasMessageContaining("At least one admin");
    }
}
