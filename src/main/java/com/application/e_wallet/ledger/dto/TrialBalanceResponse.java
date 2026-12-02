package com.application.e_wallet.ledger.dto;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;

/** The books at a glance: what was debited and credited per kind of account, and whether the bank account covers what is owed. */
public record TrialBalanceResponse(
        String currency,
        OffsetDateTime asOf,
        List<Row> rows,
        BigDecimal totalDebits,
        BigDecimal totalCredits,
        /** Debits equal credits across the whole journal. */
        boolean balanced,
        Reconciliation reconciliation
) {
    public record Row(String accountType, String label, String side, int accounts, BigDecimal debits, BigDecimal credits, BigDecimal balance) { }

    /** The escrow bank account against everything the platform owes (customer, agent, revenue, funding and pool balances). */
    public record Reconciliation(BigDecimal escrowBalance, BigDecimal owed, BigDecimal difference, boolean matched) { }
}
