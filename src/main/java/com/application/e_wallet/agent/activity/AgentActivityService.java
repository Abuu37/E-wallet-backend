package com.application.e_wallet.agent.activity;

import com.application.e_wallet.common.exception.BadRequestException;
import com.application.e_wallet.notification.NotificationFormat;
import com.application.e_wallet.transaction.entity.TransactionEntity;
import com.application.e_wallet.transaction.repository.TransactionRepository;
import com.application.e_wallet.wallet.entity.WalletEntity;
import com.application.e_wallet.wallet.entity.WalletType;
import com.application.e_wallet.wallet.repository.WalletRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * What an agent has done at the till: the cash-ins they made and the customer withdrawals they paid, as a searchable
 * history, a live feed of the latest withdrawals, and a 7-day chart. Only rows where this agent's float wallet is a
 * party are ever returned, and another agent's reference answers "not found", so references cannot be probed.
 */
@Service
@RequiredArgsConstructor
public class AgentActivityService {

    static final ZoneId ZONE = ZoneId.of("Africa/Dar_es_Salaam");
    static final Set<String> TILL_TYPES = Set.of("CASH_IN", "CASH_OUT");

    private final WalletRepository walletRepository;
    private final TransactionRepository transactionRepository;

    /** Groups the type filter offers besides the two till types. */
    static final Set<String> FLOAT_TYPES = Set.of("FLOAT_TOPUP", "FLOAT_BANK_TOPUP");
    static final Set<String> BANK_TYPES = Set.of("FLOAT_BANK_WITHDRAWAL", "COMMISSION_BANK_WITHDRAWAL");

    /** Everything that touched the agent's float or commission wallet: till work, float top-ups and payouts to the bank. */
    @Transactional(readOnly = true)
    public AgentTransactionPage list(UUID agentUserId, String type, LocalDate from, LocalDate to, String q, int page, int size) {
        WalletEntity floatWallet = floatOf(agentUserId);
        UUID floatId = floatWallet.getId();
        List<UUID> walletIds = walletIdsOf(agentUserId, floatId);
        String key = type == null ? "" : type.trim().toUpperCase();
        boolean all = key.isEmpty() || key.equals("ALL");
        Set<String> types = switch (key) {
            case "CASH_IN", "CASH_OUT" -> Set.of(key);
            case "FLOAT" -> FLOAT_TYPES;
            case "BANK" -> BANK_TYPES;
            default -> Set.of("CASH_IN");
        };
        if (!all && types.equals(Set.of("CASH_IN")) && !key.equals("CASH_IN")) {
            all = true; // an unknown filter value shows everything
        }
        OffsetDateTime start = (from == null ? LocalDate.of(2000, 1, 1) : from).atStartOfDay(ZONE).toOffsetDateTime();
        OffsetDateTime end = (to == null ? LocalDate.of(2100, 1, 1) : to.plusDays(1)).atStartOfDay(ZONE).toOffsetDateTime();
        Pageable pageable = PageRequest.of(Math.max(page, 0), Math.min(Math.max(size, 1), 50));

        Page<TransactionEntity> result = transactionRepository.findAgentActivity(walletIds, all, types, start, end, q == null ? "" : q.trim().toLowerCase(), pageable);
        List<AgentTransactionRow> items = result.getContent().stream().map(t -> toRow(t, walletIds, false)).toList();
        return new AgentTransactionPage(items, result.getNumber(), result.getSize(), result.getTotalElements(), totals(floatId, walletIds));
    }

    @Transactional(readOnly = true)
    public AgentTransactionRow detail(UUID agentUserId, String reference) {
        UUID floatId = floatOf(agentUserId).getId();
        List<UUID> walletIds = walletIdsOf(agentUserId, floatId);
        TransactionEntity t = transactionRepository.findByReferenceNo(reference)
                .filter(tx -> walletIds.contains(tx.getSenderWallet().getId()) || walletIds.contains(tx.getReceiverWallet().getId()))
                .orElseThrow(() -> new BadRequestException("Transaction not found"));
        return toRow(t, walletIds, true);
    }

    private List<UUID> walletIdsOf(UUID agentUserId, UUID floatId) {
        List<UUID> ids = new ArrayList<>(List.of(floatId));
        walletRepository.findByUserIdAndWalletType(agentUserId, WalletType.AGENT_COMMISSION).ifPresent(w -> ids.add(w.getId()));
        return ids;
    }

    /** Withdrawals paid at the till in the last few minutes, newest first. The window is 1 minute to 24 hours. */
    @Transactional(readOnly = true)
    public List<LiveWithdrawal> live(UUID agentUserId, int minutes) {
        UUID floatId = floatOf(agentUserId).getId();
        OffsetDateTime since = OffsetDateTime.now().minusMinutes(Math.min(Math.max(minutes, 1), 24 * 60));
        return transactionRepository.findLiveWithdrawals(floatId, since, PageRequest.of(0, 50)).stream().map(t -> {
            WalletEntity customer = t.getSenderWallet();
            return new LiveWithdrawal(t.getReferenceNo(), t.getAmount(), nameOf(customer), maskedPhoneOf(customer), t.getMatchCode(), t.getCommission(), t.getCreatedAt());
        }).toList();
    }

    /** The last 7 days (today included), oldest first, with a row for every day even when nothing happened. */
    @Transactional(readOnly = true)
    public List<WeeklyDay> weekly(UUID agentUserId) {
        return weekly(agentUserId, 7);
    }

    /** The last {@code days} days (1 to 31, today included), oldest first. */
    @Transactional(readOnly = true)
    public List<WeeklyDay> weekly(UUID agentUserId, int days) {
        UUID floatId = floatOf(agentUserId).getId();
        LocalDate today = LocalDate.now(ZONE);
        LocalDate first = today.minusDays(Math.min(Math.max(days, 1), 31) - 1L);
        List<TransactionEntity> rows = transactionRepository.findAgentActivityBetween(floatId, TILL_TYPES,
                first.atStartOfDay(ZONE).toOffsetDateTime(), today.plusDays(1).atStartOfDay(ZONE).toOffsetDateTime());
        List<WeeklyDay> result = new ArrayList<>();
        for (LocalDate day = first; !day.isAfter(today); day = day.plusDays(1)) {
            long cashIns = 0;
            long withdrawals = 0;
            BigDecimal cashInAmount = BigDecimal.ZERO;
            BigDecimal withdrawalAmount = BigDecimal.ZERO;
            for (TransactionEntity t : rows) {
                if (!t.getCreatedAt().atZoneSameInstant(ZONE).toLocalDate().equals(day) || !"COMPLETED".equals(t.getStatus())) {
                    continue;
                }
                if ("CASH_IN".equals(t.getTransactionType())) {
                    cashIns++;
                    cashInAmount = cashInAmount.add(t.getAmount());
                } else {
                    withdrawals++;
                    withdrawalAmount = withdrawalAmount.add(t.getAmount());
                }
            }
            result.add(new WeeklyDay(day, cashIns, cashInAmount, withdrawals, withdrawalAmount));
        }
        return result;
    }

    /** All-time numbers for the strip above the table: every transaction, plus the till work split out. */
    private AgentTransactionPage.Kpis totals(UUID floatId, List<UUID> walletIds) {
        OffsetDateTime start = LocalDate.of(2000, 1, 1).atStartOfDay(ZONE).toOffsetDateTime();
        OffsetDateTime end = LocalDate.of(2100, 1, 1).atStartOfDay(ZONE).toOffsetDateTime();
        long all = transactionRepository.findAgentActivity(walletIds, true, TILL_TYPES, start, end, "", PageRequest.of(0, 1)).getTotalElements();
        List<TransactionEntity> rows = transactionRepository.findAgentActivityBetween(floatId, TILL_TYPES, start, end);
        long cashIns = rows.stream().filter(t -> "CASH_IN".equals(t.getTransactionType())).count();
        long pending = rows.stream().filter(t -> "PENDING".equals(t.getStatus())).count();
        BigDecimal commission = rows.stream().filter(t -> "COMPLETED".equals(t.getStatus())).map(TransactionEntity::getCommission).reduce(BigDecimal.ZERO, BigDecimal::add);
        return new AgentTransactionPage.Kpis(all, cashIns, rows.size() - cashIns, pending, commission);
    }

    private AgentTransactionRow toRow(TransactionEntity t, List<UUID> walletIds, boolean fullPhone) {
        boolean cashIn = walletIds.contains(t.getSenderWallet().getId());
        WalletEntity customer = cashIn ? t.getReceiverWallet() : t.getSenderWallet();
        return new AgentTransactionRow(t.getReferenceNo(), t.getTransactionType(), nameOf(customer),
                fullPhone ? phoneOf(customer) : maskedPhoneOf(customer), customer.getAccountNumber(),
                nameOf(t.getSenderWallet()), t.getSenderWallet().getAccountNumber(), nameOf(t.getReceiverWallet()), t.getReceiverWallet().getAccountNumber(),
                t.getAmount(), t.getFee(), t.getCommission(), t.getStatus(), t.getCreatedAt());
    }

    private static String nameOf(WalletEntity wallet) {
        String name = wallet.getAccountName() == null ? "" : wallet.getAccountName();
        int suffix = name.indexOf(" — ");
        return suffix == -1 ? name : name.substring(0, suffix);
    }

    private static String phoneOf(WalletEntity wallet) {
        return wallet.getUser() == null ? "" : wallet.getUser().getPhone();
    }

    private static String maskedPhoneOf(WalletEntity wallet) {
        return wallet.getUser() == null ? "" : NotificationFormat.maskedPhone(wallet.getUser().getPhone());
    }

    private WalletEntity floatOf(UUID agentUserId) {
        return walletRepository.findByUserIdAndWalletType(agentUserId, WalletType.AGENT_FLOAT)
                .orElseThrow(() -> new BadRequestException("No agent profile for this account"));
    }
}
