package com.application.e_wallet.statement.service;

import com.application.e_wallet.agent.repository.AgentRepository;
import com.application.e_wallet.common.exception.BadRequestException;
import com.application.e_wallet.customer.repository.CustomerRepository;
import com.application.e_wallet.ledger.entity.TransactionJournalEntity;
import com.application.e_wallet.ledger.entity.TransactionJournalLineEntity;
import com.application.e_wallet.ledger.repository.TransactionJournalLineRepository;
import com.application.e_wallet.statement.dto.TransactionStatementResponse;
import com.application.e_wallet.transaction.entity.TransactionEntity;
import com.application.e_wallet.transaction.repository.TransactionRepository;
import com.application.e_wallet.treasury.dto.StatementResponse;
import com.application.e_wallet.treasury.service.TreasuryStatementService;
import com.application.e_wallet.wallet.entity.WalletEntity;
import com.application.e_wallet.wallet.entity.WalletType;
import com.application.e_wallet.wallet.repository.WalletRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Bank-style statements. History: every movement of one wallet over a period, with opening balance, running balance and
 * closing balance, built from the ledger. Single: one transaction with its parties, charges and ledger lines.
 */
@Service
@RequiredArgsConstructor
public class StatementService {

    /** A transaction row and its journal are written in the same request; this is how far apart their clocks can be. */
    private static final Duration MATCH_WINDOW = Duration.ofSeconds(15);

    private final WalletRepository walletRepository;
    private final CustomerRepository customerRepository;
    private final AgentRepository agentRepository;
    private final TransactionRepository transactionRepository;
    private final TransactionJournalLineRepository journalLines;
    private final TreasuryStatementService walletStatements;

    /** The caller's own wallet. A customer has one; an agent picks FLOAT (default) or COMMISSION. */
    @Transactional(readOnly = true)
    public StatementResponse mine(UUID userId, String account, LocalDate from, LocalDate to) {
        return walletStatements.statementFor(ownWallet(userId, account), from, to);
    }

    /** Staff: any wallet by its account number. */
    @Transactional(readOnly = true)
    public StatementResponse forAccount(String accountNumber, LocalDate from, LocalDate to) {
        WalletEntity wallet = walletRepository.findByAccountNumber(accountNumber == null ? "" : accountNumber.trim())
                .orElseThrow(() -> new BadRequestException("Account not found"));
        return walletStatements.statementFor(wallet, from, to);
    }

    @Transactional(readOnly = true)
    public TransactionStatementResponse transaction(UUID callerUserId, boolean staff, String referenceNo) {
        TransactionEntity t = transactionRepository.findByReferenceNo(referenceNo)
                .orElseThrow(() -> new BadRequestException("Transaction not found"));
        WalletEntity sender = t.getSenderWallet();
        WalletEntity receiver = t.getReceiverWallet();

        String direction = null;
        if (!staff) {
            Set<UUID> own = ownWalletIds(callerUserId);
            boolean sent = own.contains(sender.getId());
            boolean received = own.contains(receiver.getId());
            // Same message as a missing reference, so a stranger cannot learn that a reference exists.
            if (!sent && !received) {
                throw new BadRequestException("Transaction not found");
            }
            direction = received && !sent ? "IN" : "OUT";
        }

        return new TransactionStatementResponse(t.getReferenceNo(), t.getTransactionType(), t.getStatus(), t.getCreatedAt(), sender.getCurrency(),
                party(sender, staff), party(receiver, staff), t.getAmount(), t.getFee(), t.getCommission(), t.getExternalReference(), direction,
                ledgerLegs(t, staff), OffsetDateTime.now());
    }

    /** The journal posted for this transaction: the one nearest in time that touched either wallet. */
    private List<TransactionStatementResponse.Leg> ledgerLegs(TransactionEntity t, boolean staff) {
        List<UUID> ids = List.of(t.getSenderWallet().getId(), t.getReceiverWallet().getId());
        TransactionJournalEntity best = journalLines
                .findAroundTime(ids, t.getCreatedAt().minus(MATCH_WINDOW), t.getCreatedAt().plus(MATCH_WINDOW)).stream()
                .map(TransactionJournalLineEntity::getJournal).distinct()
                .min(Comparator.comparing(j -> Duration.between(j.getCreatedAt(), t.getCreatedAt()).abs()))
                .orElse(null);
        if (best == null) {
            return List.of();
        }
        List<UUID> walletIds = best.getLines().stream().map(TransactionJournalLineEntity::getWalletId).distinct().toList();
        var wallets = new java.util.HashMap<UUID, WalletEntity>();
        walletRepository.findAllById(walletIds).forEach(w -> wallets.put(w.getId(), w));
        List<TransactionStatementResponse.Leg> legs = new ArrayList<>();
        for (TransactionJournalLineEntity l : best.getLines()) {
            WalletEntity w = wallets.get(l.getWalletId());
            legs.add(new TransactionStatementResponse.Leg(best.getReferenceNumber(), w == null ? null : w.getAccountName(),
                    w == null ? null : (staff ? w.getAccountNumber() : lastFour(w.getAccountNumber())), l.getEntryType().name(), l.getAmount()));
        }
        return legs;
    }

    private WalletEntity ownWallet(UUID userId, String account) {
        if (customerRepository.findByUserId(userId).isPresent()) {
            return walletRepository.findByUserIdAndWalletType(userId, WalletType.CUSTOMER_MAIN)
                    .orElseThrow(() -> new IllegalStateException("Customer wallet not initialized"));
        }
        if (agentRepository.findByUserId(userId).isPresent()) {
            String which = account == null ? "FLOAT" : account.trim().toUpperCase();
            WalletType type = switch (which) {
                case "FLOAT", "" -> WalletType.AGENT_FLOAT;
                case "COMMISSION" -> WalletType.AGENT_COMMISSION;
                default -> throw new BadRequestException("Choose FLOAT or COMMISSION.");
            };
            return walletRepository.findByUserIdAndWalletType(userId, type)
                    .orElseThrow(() -> new IllegalStateException("Agent wallet not found"));
        }
        throw new BadRequestException("No customer or agent profile for this account");
    }

    private Set<UUID> ownWalletIds(UUID userId) {
        List<WalletEntity> mine = walletRepository.findAllByUserId(userId);
        return mine.stream().map(WalletEntity::getId).collect(java.util.stream.Collectors.toSet());
    }

    private static TransactionStatementResponse.Party party(WalletEntity w, boolean staff) {
        return new TransactionStatementResponse.Party(w.getAccountName(), staff ? w.getAccountNumber() : lastFour(w.getAccountNumber()));
    }

    private static String lastFour(String accountNumber) {
        return accountNumber == null || accountNumber.length() < 4 ? "" : "••" + accountNumber.substring(accountNumber.length() - 4);
    }
}
