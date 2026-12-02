package com.application.e_wallet.agent.dto;

import com.application.e_wallet.agent.entity.Gender;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

public record AgentDetailResponse(
        UUID agentId,
        String agentNumber,
        /** The 6-digit number customers type to withdraw cash at this agent. */
        String tillNumber,
        UUID userId,
        String firstName,
        String middleName,
        String lastName,
        String email,
        String phone,
        Gender gender,
        LocalDate dateOfBirth,
        String regionId,
        String regionName,
        String districtId,
        String districtName,
        FloatHealth floatHealth,
        AgentAccountDetail floatAccount,
        AgentAccountDetail commissionAccount,
        List<AgentTransactionSummary> recentTransactions,
        String status
) {
}
