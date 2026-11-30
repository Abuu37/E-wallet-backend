package com.application.e_wallet.agent.activity;

import java.math.BigDecimal;
import java.util.List;

/** A page of the agent's transactions with the numbers for the KPI strip above the table. */
public record AgentTransactionPage(
        List<AgentTransactionRow> items,
        int page,
        int size,
        long totalElements,
        Kpis kpis
) {
    /** All-time numbers, whatever the filters are. */
    public record Kpis(long totalCount, long cashIns, long withdrawals, long pending, BigDecimal commission) { }
}
