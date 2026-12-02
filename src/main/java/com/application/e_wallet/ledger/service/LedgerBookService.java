package com.application.e_wallet.ledger.service;

import com.application.e_wallet.common.exception.BadRequestException;
import com.application.e_wallet.ledger.dto.JournalEntryResponse;
import com.application.e_wallet.ledger.dto.JournalPageResponse;
import com.application.e_wallet.ledger.dto.TrialBalanceResponse;
import com.application.e_wallet.ledger.entity.EntryType;
import com.application.e_wallet.ledger.entity.LedgerTransactionType;
import com.application.e_wallet.ledger.entity.TransactionJournalEntity;
import com.application.e_wallet.ledger.entity.TransactionJournalLineEntity;
import com.application.e_wallet.ledger.repository.TransactionJournalLineRepository;
import com.application.e_wallet.ledger.repository.TransactionJournalRepository;
import com.application.e_wallet.wallet.entity.WalletEntity;
import com.application.e_wallet.wallet.entity.WalletType;
import com.application.e_wallet.wallet.repository.WalletRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** The general ledger as staff read it: the journal of balanced entries, and the trial balance with the bank reconciliation. */
@Service
@RequiredArgsConstructor
public class LedgerBookService {

    private static final ZoneId ZONE = ZoneId.of("Africa/Dar_es_Salaam");
    private static final OffsetDateTime MIN = OffsetDateTime.parse("2000-01-01T00:00:00Z");
    private static final OffsetDateTime MAX = OffsetDateTime.parse("2100-01-01T00:00:00Z");

    /** The bank account first, then what the platform owes, largest groups first. */
    private static final List<WalletType> ORDER = List.of(WalletType.ESCROW_BANK, WalletType.CUSTOMER_MAIN, WalletType.AGENT_FLOAT, WalletType.AGENT_COMMISSION,
            WalletType.COMMISSION, WalletType.REVENUE, WalletType.COMPANY_FUNDING, WalletType.COMPANY_MASTER_ACCOUNT, WalletType.PAYMENT_GATEWAY_CLEARING);

    private final TransactionJournalRepository journals;
    private final TransactionJournalLineRepository lines;
    private final WalletRepository wallets;

    @Transactional(readOnly = true)
    public JournalPageResponse journal(String type, String q, LocalDate from, LocalDate to, int page, int size) {
        if (from != null && to != null && to.isBefore(from)) {
            throw new BadRequestException("The end date is before the start date.");
        }
        List<LedgerTransactionType> types = type == null || type.isBlank() ? Arrays.asList(LedgerTransactionType.values()) : List.of(parseType(type));
        String like = q == null || q.isBlank() ? "%" : "%" + q.trim().toLowerCase() + "%";
        OffsetDateTime start = from == null ? MIN : from.atStartOfDay(ZONE).toOffsetDateTime();
        OffsetDateTime end = to == null ? MAX : to.plusDays(1).atStartOfDay(ZONE).toOffsetDateTime();

        Page<UUID> ids = journals.searchIds(types, like, start, end, PageRequest.of(Math.max(page, 0), Math.min(Math.max(size, 1), 100)));
        Map<UUID, TransactionJournalEntity> loaded = new HashMap<>();
        if (!ids.isEmpty()) {
            journals.loadWithLines(ids.getContent()).forEach((j) -> loaded.put(j.getId(), j));
        }
        Map<UUID, WalletEntity> byId = new HashMap<>();
        List<UUID> walletIds = loaded.values().stream().flatMap((j) -> j.getLines().stream()).map(TransactionJournalLineEntity::getWalletId).distinct().toList();
        wallets.findAllById(walletIds).forEach((w) -> byId.put(w.getId(), w));

        List<JournalEntryResponse> entries = ids.getContent().stream().map(loaded::get).map((j) -> toEntry(j, byId)).toList();
        return new JournalPageResponse(entries, ids.getNumber(), ids.getSize(), ids.getTotalElements(), ids.getTotalPages());
    }

    @Transactional(readOnly = true)
    public JournalEntryResponse entry(String reference) {
        TransactionJournalEntity j = journals.findByReferenceNumber(reference == null ? "" : reference.trim())
                .orElseThrow(() -> new BadRequestException("Journal entry not found"));
        Map<UUID, WalletEntity> byId = new HashMap<>();
        wallets.findAllById(j.getLines().stream().map(TransactionJournalLineEntity::getWalletId).distinct().toList()).forEach((w) -> byId.put(w.getId(), w));
        return toEntry(j, byId);
    }

    @Transactional(readOnly = true)
    public TrialBalanceResponse trialBalance() {
        Map<UUID, WalletEntity> byId = new HashMap<>();
        wallets.findAll().forEach((w) -> byId.put(w.getId(), w));

        Map<WalletType, BigDecimal[]> sums = new EnumMap<>(WalletType.class);
        Map<WalletType, Integer> counts = new EnumMap<>(WalletType.class);
        for (WalletEntity w : byId.values()) {
            sums.computeIfAbsent(w.getWalletType(), (t) -> new BigDecimal[] { BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO });
            sums.get(w.getWalletType())[2] = sums.get(w.getWalletType())[2].add(w.getBalance());
            counts.merge(w.getWalletType(), 1, Integer::sum);
        }
        BigDecimal totalDebits = BigDecimal.ZERO;
        BigDecimal totalCredits = BigDecimal.ZERO;
        for (Object[] row : lines.sumByWalletAndEntry()) {
            WalletEntity w = byId.get((UUID) row[0]);
            if (w == null) {
                continue;
            }
            BigDecimal amount = (BigDecimal) row[2];
            BigDecimal[] s = sums.get(w.getWalletType());
            if (row[1] == EntryType.DEBIT) {
                s[0] = s[0].add(amount);
                totalDebits = totalDebits.add(amount);
            } else {
                s[1] = s[1].add(amount);
                totalCredits = totalCredits.add(amount);
            }
        }

        List<TrialBalanceResponse.Row> rows = new ArrayList<>();
        BigDecimal escrow = BigDecimal.ZERO;
        BigDecimal owed = BigDecimal.ZERO;
        for (WalletType t : ORDER) {
            BigDecimal[] s = sums.get(t);
            // Kinds of account that have never held or moved money stay off the page.
            if (s == null || (s[0].signum() == 0 && s[1].signum() == 0 && s[2].signum() == 0)) {
                continue;
            }
            boolean asset = t == WalletType.ESCROW_BANK;
            rows.add(new TrialBalanceResponse.Row(t.name(), label(t), asset ? "ASSET" : "LIABILITY", counts.get(t), s[0], s[1], s[2]));
            if (asset) {
                escrow = escrow.add(s[2]);
            } else {
                owed = owed.add(s[2]);
            }
        }
        BigDecimal difference = escrow.subtract(owed);
        return new TrialBalanceResponse("TZS", OffsetDateTime.now(), rows, totalDebits, totalCredits, totalDebits.compareTo(totalCredits) == 0,
                new TrialBalanceResponse.Reconciliation(escrow, owed, difference, difference.signum() == 0));
    }

    private JournalEntryResponse toEntry(TransactionJournalEntity j, Map<UUID, WalletEntity> wallets) {
        BigDecimal total = BigDecimal.ZERO;
        List<JournalEntryResponse.Line> out = new ArrayList<>();
        for (TransactionJournalLineEntity l : j.getLines()) {
            WalletEntity w = wallets.get(l.getWalletId());
            if (l.getEntryType() == EntryType.DEBIT) {
                total = total.add(l.getAmount());
            }
            out.add(new JournalEntryResponse.Line(w == null ? null : w.getAccountName(), w == null ? null : w.getAccountNumber(),
                    w == null ? null : label(w.getWalletType()), l.getEntryType().name(), l.getAmount()));
        }
        // Debits first, then credits, the way a journal is written.
        out.sort((a, b) -> b.entryType().compareTo(a.entryType()));
        return new JournalEntryResponse(j.getReferenceNumber(), j.getTransactionType().name(), j.getDescription(),
                j.getCreatedBy() == null ? null : j.getCreatedBy().getLoginUsername(), j.getCreatedAt(), total, out);
    }

    private static LedgerTransactionType parseType(String type) {
        try {
            return LedgerTransactionType.valueOf(type.trim().toUpperCase());
        } catch (IllegalArgumentException e) {
            throw new BadRequestException("Unknown entry type.");
        }
    }

    private static String label(WalletType t) {
        return switch (t) {
            case ESCROW_BANK -> "Escrow bank account";
            case CUSTOMER_MAIN -> "Customer wallets";
            case AGENT_FLOAT -> "Agent float";
            case AGENT_COMMISSION -> "Agent commission";
            case COMMISSION -> "Commission pool";
            case REVENUE -> "Fee revenue";
            case COMPANY_FUNDING -> "Company funding";
            case COMPANY_MASTER_ACCOUNT -> "Company master account";
            case PAYMENT_GATEWAY_CLEARING -> "Payment gateway clearing";
        };
    }
}
