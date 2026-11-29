package com.application.e_wallet.transaction.dto;

import java.math.BigDecimal;
import java.util.List;

/**
 * Everything one agent or customer has been part of, for staff. Money in and out count completed transactions
 * only, and only money that crossed between this person's wallets and someone else's.
 */
public record PersonTransactionsResponse(
        long total,
        BigDecimal moneyIn,
        BigDecimal moneyOut,
        /** The person's own wallet numbers, so the screen can tell which side of a row is theirs. */
        List<String> accountNumbers,
        /** Newest first, at most {@code limit}. {@code total} says how many exist. */
        List<TransactionListItem> transactions,
        int limit
) {
}
