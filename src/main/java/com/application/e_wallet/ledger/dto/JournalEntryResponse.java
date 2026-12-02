package com.application.e_wallet.ledger.dto;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;

/** One journal entry of the general ledger: a balanced set of debit and credit lines. */
public record JournalEntryResponse(
        String reference,
        String type,
        String description,
        String postedBy,
        OffsetDateTime postedAt,
        /** The total of the debit lines, which always equals the total of the credit lines. */
        BigDecimal total,
        List<Line> lines
) {
    public record Line(String accountName, String accountNumber, String accountType, String entryType, BigDecimal amount) { }
}
