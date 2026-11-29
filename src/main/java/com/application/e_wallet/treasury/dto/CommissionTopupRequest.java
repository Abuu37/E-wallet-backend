package com.application.e_wallet.treasury.dto;

import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

import java.math.BigDecimal;

public record CommissionTopupRequest(
        @NotNull
        @Positive
        @Digits(integer = 17, fraction = 2)
        BigDecimal amount,

        @NotBlank
        String description,

        /** COMPANY_FUNDING or REVENUE. Left out means REVENUE. */
        String source
) {
}
