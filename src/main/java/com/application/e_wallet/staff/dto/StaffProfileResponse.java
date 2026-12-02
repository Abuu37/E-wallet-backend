package com.application.e_wallet.staff.dto;

import java.time.OffsetDateTime;

/** Who the signed-in staff member is: the top bar of the console and the Settings page. */
public record StaffProfileResponse(
        String fullName,
        String firstName,
        String jobTitle,
        String staffNo,
        String email,
        String phoneNumber,
        String roleName,
        String status,
        OffsetDateTime createdAt
) {
}
