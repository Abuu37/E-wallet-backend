package com.application.e_wallet.customer.service;

import com.application.e_wallet.auth.dto.CustomerRegistrationRequest;
import com.application.e_wallet.common.exception.DuplicationResourceException;
import com.application.e_wallet.common.validation.PhoneNumberNormalizer;
import com.application.e_wallet.customer.entity.CustomerEntity;
import com.application.e_wallet.customer.entity.CustomerStatus;
import com.application.e_wallet.customer.repository.CustomerRepository;
import com.application.e_wallet.role.entity.RoleEntity;
import com.application.e_wallet.role.repository.RoleRepository;
import com.application.e_wallet.user.entity.UserEntity;
import com.application.e_wallet.user.entity.UserStatus;
import com.application.e_wallet.user.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;

import java.time.LocalDate;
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
class CustomerServiceTest {

    @Mock private com.application.e_wallet.audit.service.AuditService auditService;
    @Mock private CustomerRepository customerRepository;
    @Mock private UserRepository userRepository;
    @Mock private RoleRepository roleRepository;
    @Mock private PhoneNumberNormalizer phoneNumberNormalizer;
    @Mock private ApplicationEventPublisher eventPublisher;

        @Mock private com.application.e_wallet.common.identifier.IdentifierService identifierService;

@InjectMocks
    private CustomerService customerService;

    @org.junit.jupiter.api.BeforeEach
    void stubIdentifiers() {
        org.mockito.Mockito.lenient().when(identifierService.nextCustomerRef()).thenReturn("CU-000001");
    }

    @Test
    void registerCustomerBuildsUserAndCustomerFromRequest() {
        CustomerRegistrationRequest request = new CustomerRegistrationRequest();
        request.setFirstName("Jane");
        request.setMiddleName("M");
        request.setLastName("Doe");
        request.setEmail("jane.doe@example.com");
        request.setPhone("0712345678");
        request.setNidaNumber("1234567890123456");
        request.setDateOfBirth(LocalDate.of(1995, 1, 1));
        request.setAddress("123 Main St");

        RoleEntity customerRole = RoleEntity.builder().id(UUID.randomUUID()).name("CUSTOMER").build();

        lenient().when(userRepository.existsByEmail(anyString())).thenReturn(false);
        lenient().when(userRepository.existsByPhone(anyString())).thenReturn(false);
        when(phoneNumberNormalizer.normalize("0712345678")).thenReturn("+255712345678");
        when(roleRepository.findByName("CUSTOMER")).thenReturn(Optional.of(customerRole));

        UUID userId = UUID.randomUUID();
        when(userRepository.save(any())).thenAnswer(inv -> {
            UserEntity user = inv.getArgument(0);
            user.setId(userId);
            if (user.getStatus() == null) {
                user.setStatus(UserStatus.AWAITING_PIN);
            }
            return user;
        });
        when(customerRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        customerService.registerCustomer(request);

        ArgumentCaptor<UserEntity> userCaptor = ArgumentCaptor.forClass(UserEntity.class);
        verify(userRepository).save(userCaptor.capture());
        UserEntity savedUser = userCaptor.getValue();
        assertThat(savedUser.getRole()).isEqualTo(customerRole);
        assertThat(savedUser.getLoginUsername()).isEqualTo("CU-000001");

        ArgumentCaptor<CustomerEntity> customerCaptor = ArgumentCaptor.forClass(CustomerEntity.class);
        verify(customerRepository).save(customerCaptor.capture());
        CustomerEntity savedCustomer = customerCaptor.getValue();
        assertThat(savedCustomer.getFirstName()).isEqualTo("Jane");
        assertThat(savedCustomer.getLastName()).isEqualTo("Doe");
        assertThat(savedCustomer.getNidaNumber()).isEqualTo("1234567890123456");
    }

    private CustomerRegistrationRequest request(String email, String phone) {
        CustomerRegistrationRequest request = new CustomerRegistrationRequest();
        request.setFirstName("Zaid");
        request.setLastName("Muddy");
        request.setEmail(email);
        request.setPhone(phone);
        request.setNidaNumber("20061212121070000222");
        request.setDateOfBirth(LocalDate.of(2006, 12, 12));
        request.setAddress("12107 Air-Port");
        return request;
    }

    private UserEntity unfinishedUser(UUID id, String email) {
        return UserEntity.builder().id(id).email(email).phone("+255617812844").status(UserStatus.AWAITING_PIN).build();
    }

    @Test
    void registeringAgainBeforeFinishingReusesTheUnfinishedRegistration() {
        UUID userId = UUID.randomUUID();
        UserEntity pending = unfinishedUser(userId, "old@example.com");
        CustomerEntity pendingCustomer = CustomerEntity.builder().status(CustomerStatus.PENDING).firstName("Old").lastName("Name").build();
        when(phoneNumberNormalizer.normalize("0617812844")).thenReturn("+255617812844");
        when(userRepository.findByPhone("+255617812844")).thenReturn(Optional.of(pending));
        when(customerRepository.findByUserId(userId)).thenReturn(Optional.of(pendingCustomer));
        when(userRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(customerRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        var response = customerService.registerCustomer(request("Zaid@Example.com", "0617812844"));

        assertThat(response.getUserId()).isEqualTo(userId);
        assertThat(pending.getEmail()).isEqualTo("zaid@example.com");
        assertThat(pendingCustomer.getFirstName()).isEqualTo("Zaid");
        assertThat(pendingCustomer.getEmail()).isEqualTo("zaid@example.com");
        verify(eventPublisher).publishEvent(any(com.application.e_wallet.common.event.UserRegisteredEvent.class)); // a fresh code
        verify(userRepository, never()).existsByEmail(anyString());
    }

    @Test
    void anUnfinishedRegistrationIsAlsoFoundByEmailWhenThePhoneChanged() {
        UUID userId = UUID.randomUUID();
        UserEntity pending = unfinishedUser(userId, "zaid@example.com");
        CustomerEntity pendingCustomer = CustomerEntity.builder().status(CustomerStatus.PENDING).build();
        when(phoneNumberNormalizer.normalize("0617812845")).thenReturn("+255617812845");
        when(userRepository.findByEmail("zaid@example.com")).thenReturn(Optional.of(pending));
        when(customerRepository.findByUserId(userId)).thenReturn(Optional.of(pendingCustomer));
        when(userRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(customerRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        customerService.registerCustomer(request("zaid@example.com", "0617812845"));

        assertThat(pending.getPhone()).isEqualTo("+255617812845");
        assertThat(pendingCustomer.getPhoneNumber()).isEqualTo("+255617812845");
    }

    @Test
    void aFinishedAccountStillBlocksTheSameEmailOrPhone() {
        UUID userId = UUID.randomUUID();
        UserEntity active = UserEntity.builder().id(userId).email("zaid@example.com").phone("+255617812844").status(UserStatus.ACTIVE).pinHash("hash").build();
        when(phoneNumberNormalizer.normalize("0617812844")).thenReturn("+255617812844");
        when(userRepository.findByPhone("+255617812844")).thenReturn(Optional.of(active));
        when(userRepository.findByEmail("zaid@example.com")).thenReturn(Optional.of(active));

        assertThatThrownBy(() -> customerService.registerCustomer(request("zaid@example.com", "0617812844")))
                .isInstanceOf(DuplicationResourceException.class).hasMessage("Email already exists");
        verify(userRepository, never()).save(any());
    }

    @Test
    void anEmailOfSomeoneElsesAccountIsRefusedEvenWhenTheNewRegistrationReusesAnotherRecord() {
        UUID mine = UUID.randomUUID();
        UserEntity pending = unfinishedUser(mine, "old@example.com");
        UserEntity other = UserEntity.builder().id(UUID.randomUUID()).email("taken@example.com").phone("+255712000000").status(UserStatus.ACTIVE).pinHash("hash").build();
        CustomerEntity pendingCustomer = CustomerEntity.builder().status(CustomerStatus.PENDING).build();
        when(phoneNumberNormalizer.normalize("0617812844")).thenReturn("+255617812844");
        when(userRepository.findByPhone("+255617812844")).thenReturn(Optional.of(pending));
        when(userRepository.findByEmail("taken@example.com")).thenReturn(Optional.of(other));
        when(customerRepository.findByUserId(mine)).thenReturn(Optional.of(pendingCustomer));

        assertThatThrownBy(() -> customerService.registerCustomer(request("taken@example.com", "0617812844")))
                .isInstanceOf(DuplicationResourceException.class).hasMessage("Email already exists");
        verify(userRepository, never()).save(any());
    }

    @Test
    void activateCustomerSetsStatusActive() {
        UUID userId = UUID.randomUUID();
        CustomerEntity customer = CustomerEntity.builder()
                .status(CustomerStatus.PENDING)
                .build();

        when(customerRepository.findByUserId(userId)).thenReturn(Optional.of(customer));
        when(customerRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        CustomerEntity activated = customerService.activateCustomer(userId);

        assertThat(activated.getStatus()).isEqualTo(CustomerStatus.ACTIVE);
    }
}
