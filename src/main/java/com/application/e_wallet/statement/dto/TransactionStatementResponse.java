package com.application.e_wallet.statement.dto;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;

/** A statement for one transaction: who paid whom, the charges, and the double-entry lines it posted. */
public record TransactionStatementResponse(
        String reference,
        String type,
        String status,
        OffsetDateTime date,
        String currency,
        Party from,
        Party to,
        BigDecimal amount,
        BigDecimal fee,
        BigDecimal commission,
        String externalReference,
        /** IN or OUT from the point of view of the person reading; null for staff. */
        String direction,
        /** The ledger lines the money moved through. Empty when none could be matched. */
        List<Leg> ledger,
        OffsetDateTime generatedAt
) {
    public record Party(String name, String accountNumber) { }

    public record Leg(String journalReference, String accountName, String accountNumber, String entryType, BigDecimal amount) { }
}
