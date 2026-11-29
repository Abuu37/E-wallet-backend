package com.application.e_wallet.treasury.dto;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;

/** A bank-style statement for one company wallet: every movement with the running balance. Newest first. */
public record StatementResponse(
        String wallet,
        String walletName,
        String accountNumber,
        String currency,
        BigDecimal openingBalance,
        BigDecimal totalIn,
        BigDecimal totalOut,
        BigDecimal closingBalance,
        List<Line> lines
) {
    public record Line(
            OffsetDateTime date,
            String reference,
            String type,
            String description,
            BigDecimal moneyIn,
            BigDecimal moneyOut,
            BigDecimal balance
    ) { }
}
