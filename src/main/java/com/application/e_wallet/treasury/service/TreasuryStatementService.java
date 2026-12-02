package com.application.e_wallet.treasury.service;

import com.application.e_wallet.common.exception.BadRequestException;
import com.application.e_wallet.ledger.entity.EntryType;
import com.application.e_wallet.ledger.entity.TransactionJournalLineEntity;
import com.application.e_wallet.ledger.repository.TransactionJournalLineRepository;
import com.application.e_wallet.treasury.dto.StatementResponse;
import com.application.e_wallet.wallet.entity.WalletEntity;
import com.application.e_wallet.wallet.entity.WalletType;
import com.application.e_wallet.wallet.repository.WalletRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Statements for the company wallets, built from the ledger. Money in and out come from the journal lines, so every
 * movement is listed, including fees arriving and commission being paid. The opening balance is worked out from the
 * current balance, so a statement always ends on the balance the wallet really holds.
 */
@Service
@RequiredArgsConstructor
public class TreasuryStatementService {

    private static final ZoneId ZONE = ZoneId.of("Africa/Dar_es_Salaam");

    private final WalletRepository walletRepository;
    private final TransactionJournalLineRepository journalLines;

    @Transactional(readOnly = true)
    public StatementResponse statement(String walletKey, LocalDate from, LocalDate to) {
        WalletType type = switch (walletKey == null ? "" : walletKey.trim().toUpperCase()) {
            case "ESCROW", "ESCROW_BANK" -> WalletType.ESCROW_BANK;
            case "REVENUE", "FEE_REVENUE" -> WalletType.REVENUE;
            case "COMPANY_FUNDING", "FUNDING" -> WalletType.COMPANY_FUNDING;
            case "COMMISSION", "COMMISSION_POOL" -> WalletType.COMMISSION;
            default -> throw new BadRequestException("Choose a wallet: ESCROW, REVENUE, COMPANY_FUNDING or COMMISSION.");
        };
        WalletEntity wallet = walletRepository.findByWalletType(type).orElseThrow(() -> new IllegalStateException("Wallet not initialized"));
        return statementFor(wallet, from, to);
    }

    /** The statement for any one wallet (company, agent or customer): the same ledger maths, a different wallet. */
    @Transactional(readOnly = true)
    public StatementResponse statementFor(WalletEntity wallet, LocalDate from, LocalDate to) {
        if (from != null && to != null && to.isBefore(from)) {
            throw new BadRequestException("The end date is before the start date.");
        }
        WalletType type = wallet.getWalletType();
        boolean escrow = type == WalletType.ESCROW_BANK;

        List<TransactionJournalLineEntity> all = journalLines.findAllByWalletIdOrderByJournal_CreatedAtAscIdAsc(wallet.getId());
        BigDecimal net = BigDecimal.ZERO;
        for (TransactionJournalLineEntity l : all) {
            net = net.add(signed(l, escrow));
        }
        // Money that was in the wallet before the first journal line (a demo reset writes balances directly).
        BigDecimal running = wallet.getBalance().subtract(net);

        OffsetDateTime start = from == null ? null : from.atStartOfDay(ZONE).toOffsetDateTime();
        OffsetDateTime end = to == null ? null : to.plusDays(1).atStartOfDay(ZONE).toOffsetDateTime();

        BigDecimal opening = null;
        BigDecimal totalIn = BigDecimal.ZERO;
        BigDecimal totalOut = BigDecimal.ZERO;
        List<StatementResponse.Line> lines = new ArrayList<>();
        for (TransactionJournalLineEntity l : all) {
            OffsetDateTime at = l.getJournal().getCreatedAt();
            boolean before = start != null && at.isBefore(start);
            boolean after = end != null && !at.isBefore(end);
            if (after) {
                break;
            }
            BigDecimal delta = signed(l, escrow);
            if (before) {
                running = running.add(delta);
                continue;
            }
            if (opening == null) {
                opening = running;
            }
            running = running.add(delta);
            BigDecimal in = delta.signum() > 0 ? delta : BigDecimal.ZERO;
            BigDecimal out = delta.signum() < 0 ? delta.negate() : BigDecimal.ZERO;
            totalIn = totalIn.add(in);
            totalOut = totalOut.add(out);
            lines.add(new StatementResponse.Line(at, l.getJournal().getReferenceNumber(), l.getJournal().getTransactionType().name(),
                    l.getJournal().getDescription(), in, out, running));
        }
        if (opening == null) {
            opening = running;
        }
        Collections.reverse(lines);
        return new StatementResponse(type.name(), wallet.getAccountName(), wallet.getAccountNumber(), wallet.getCurrency(), opening, totalIn, totalOut, running, lines);
    }

    /** Escrow is the bank account itself, so a debit raises it. Every other wallet is a claim on that money, so a credit raises it. */
    private static BigDecimal signed(TransactionJournalLineEntity line, boolean escrow) {
        boolean up = escrow ? line.getEntryType() == EntryType.DEBIT : line.getEntryType() == EntryType.CREDIT;
        return up ? line.getAmount() : line.getAmount().negate();
    }
}
