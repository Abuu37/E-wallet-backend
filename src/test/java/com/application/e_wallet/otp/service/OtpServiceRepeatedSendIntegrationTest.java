package com.application.e_wallet.otp.service;

import com.application.e_wallet.notification.NotificationKey;
import com.application.e_wallet.notification.NotificationRecipient;
import com.application.e_wallet.notification.NotificationSender;
import com.application.e_wallet.role.entity.RoleEntity;
import com.application.e_wallet.role.repository.RoleRepository;
import com.application.e_wallet.user.entity.UserEntity;
import com.application.e_wallet.user.entity.UserStatus;
import com.application.e_wallet.user.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.Mockito.any;
import static org.mockito.Mockito.doNothing;

/**
 * Reproduces the real-DB duplicate-key failure on uk_otp_verification_user: sending a verification OTP twice
 * for the same user (resend, or registering again before finishing) must not fail the second time.
 */
@SpringBootTest
class OtpServiceRepeatedSendIntegrationTest {

    @Autowired private OtpService otpService;
    @Autowired private UserRepository userRepository;
    @Autowired private RoleRepository roleRepository;

    @MockitoBean private NotificationSender notificationSender;

    @Test
    void sendingTheOtpTwiceForTheSameUserDoesNotViolateTheUniqueConstraint() {
        doNothing().when(notificationSender).send(any(NotificationKey.class), any(NotificationRecipient.class), any());

        RoleEntity customerRole = roleRepository.findByName("CUSTOMER")
                .orElseThrow(() -> new IllegalStateException("CUSTOMER role not found"));

        String unique = UUID.randomUUID().toString().replace("-", "").substring(0, 8);
        String digits = String.format("%08d", Math.abs(unique.hashCode()) % 100_000_000);
        UserEntity user = userRepository.save(UserEntity.builder()
                .loginUsername("otp-repeat-" + unique)
                .email("otp-repeat-" + unique + "@example.com")
                .phone("+25570" + digits)
                .status(UserStatus.AWAITING_PIN)
                .role(customerRole)
                .build());

        otpService.sendVerificationOtp(user);

        assertThatCode(() -> otpService.sendVerificationOtp(user)).doesNotThrowAnyException();
    }
}
