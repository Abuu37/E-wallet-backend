package com.application.e_wallet.treasury.service;

import com.application.e_wallet.agent.entity.AgentEntity;
import com.application.e_wallet.agent.repository.AgentRepository;
import com.application.e_wallet.common.exception.BadRequestException;
import com.application.e_wallet.ledger.dto.JournalLineRequest;
import com.application.e_wallet.ledger.entity.EntryType;
import com.application.e_wallet.ledger.entity.TransactionJournalEntity;
import com.application.e_wallet.ledger.entity.TransactionJournalLineEntity;
import com.application.e_wallet.ledger.entity.LedgerTransactionType;
import com.application.e_wallet.ledger.repository.TransactionJournalRepository;
import com.application.e_wallet.ledger.service.LedgerService;
import com.application.e_wallet.treasury.dto.CommissionTopupResponse;
import com.application.e_wallet.treasury.dto.JournalLineResponse;
import com.application.e_wallet.treasury.dto.TransactionJournalResponse;
import com.application.e_wallet.treasury.dto.TreasuryMetrics;
import com.application.e_wallet.treasury.dto.TreasuryOverviewResponse;
import com.application.e_wallet.treasury.dto.WalletMovement;
import com.application.e_wallet.treasury.entity.RequestStatus;
import com.application.e_wallet.treasury.repository.TreasuryRequestRepository;
import com.application.e_wallet.user.entity.UserEntity;
import com.application.e_wallet.user.repository.UserRepository;
import com.application.e_wallet.wallet.entity.WalletEntity;
import com.application.e_wallet.wallet.entity.WalletStatus;
import com.application.e_wallet.wallet.entity.WalletType;
import com.application.e_wallet.wallet.repository.WalletRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class TreasuryService {

    private final WalletRepository walletRepository;
    private final AgentRepository agentRepository;
    private final UserRepository userRepository;
    private final TreasuryRequestRepository treasuryRequestRepository;
    private final TransactionJournalRepository transactionJournalRepository;
    private final LedgerService ledgerService;
    private final com.application.e_wallet.transaction.repository.TransactionRepository transactionRepository;
    private final com.application.e_wallet.transaction.service.CommissionService commissionService;

    //=================== GET TREASURY OVERVIEW =============
    @Transactional(readOnly = true)
    public TreasuryOverviewResponse getOverview(String createdBy) {
        WalletEntity escrowWallet = walletRepository.findByWalletType(WalletType.ESCROW_BANK)
                .orElseThrow(() -> new IllegalStateException("Escrow bank wallet not initialized"));

        return new TreasuryOverviewResponse(
                escrowWallet.getId(),
                escrowWallet.getCurrency(),
                escrowWallet.getBalance(),
                walletRepository.sumBalanceByWalletType(WalletType.COMMISSION),
                walletRepository.sumBalanceByWalletType(WalletType.REVENUE),
                walletRepository.sumBalanceByWalletType(WalletType.COMPANY_FUNDING),
                walletRepository.sumBalanceByWalletType(WalletType.AGENT_FLOAT),
                buildMetrics(),
                createdBy,
                OffsetDateTime.now()
        );
    }

    //============== GET JOURNAL HISTORY =================
    @Transactional(readOnly = true)
    public List<TransactionJournalResponse> getJournalHistory() {
        return transactionJournalRepository.findAllByOrderByCreatedAtDesc()
                .stream()
                .map(this::toJournalResponse)
                .toList();
    }

    //=================== FLOAT ISSUED FROM ESCROW TO AN AGENT'S FLOAT WALLET ==============
    // Real money entered the escrow bank account (the agent's deposit was checked), so escrow and the
    // agent's float both go up. Wallet money is never created any other way.
    @Transactional
    public void topup(UUID agentId, BigDecimal amount, String description, UUID adminUserId) {
        if (amount.compareTo(BigDecimal.ZERO) <= 0) {
            throw new BadRequestException(
                    "Topup amount must be positive"
            );
        }
        validateScale(amount);

        UserEntity admin = resolveAdmin(adminUserId);
        AgentEntity agent = resolveAgent(agentId);

        WalletEntity escrowWallet = walletRepository.findByWalletTypeForUpdate(WalletType.ESCROW_BANK)
                .orElseThrow(() -> new IllegalStateException("Escrow bank wallet not initialized"));

        WalletEntity agentWallet = walletRepository.findByUserIdAndWalletTypeForUpdate(agent.getUser().getId(), WalletType.AGENT_FLOAT)
                .orElseThrow(() -> new BadRequestException(
                        "Agent float wallet not found"
                ));

        if (agentWallet.getStatus() != WalletStatus.ACTIVE) {
            throw new BadRequestException(
                    "Agent float wallet is not active"
            );
        }

        escrowWallet.setBalance(normalizeZero(escrowWallet.getBalance().add(amount)));
        agentWallet.setBalance(normalizeZero(agentWallet.getBalance().add(amount)));

        ledgerService.postJournal(LedgerTransactionType.TOPUP_FLOAT, description, admin, List.of(
                new JournalLineRequest(escrowWallet.getId(), EntryType.DEBIT, amount),
                new JournalLineRequest(agentWallet.getId(), EntryType.CREDIT, amount)
        ));

        walletRepository.save(escrowWallet);
        walletRepository.save(agentWallet);

        // A transactions row too, so an approved top-up shows in Recent transactions and the dashboard counts.
        transactionRepository.save(com.application.e_wallet.transaction.entity.TransactionEntity.builder()
                .referenceNo(floatTopupReference()).senderWallet(escrowWallet).receiverWallet(agentWallet)
                .amount(amount).fee(BigDecimal.ZERO).commission(BigDecimal.ZERO)
                .transactionType(com.application.e_wallet.transaction.entity.TransactionType.FLOAT_TOPUP.name())
                .status(com.application.e_wallet.transaction.entity.TransactionStatus.COMPLETED.name()).build());
    }

    private String companyMoveReference(String prefix) {
        String reference;
        do {
            reference = prefix + "-" + OffsetDateTime.now().format(java.time.format.DateTimeFormatter.ofPattern("yyyyMMdd")) + "-"
                    + UUID.randomUUID().toString().replace("-", "").substring(0, 8).toUpperCase();
        } while (transactionRepository.existsByReferenceNo(reference));
        return reference;
    }

    private String floatTopupReference() {
        String reference;
        do {
            reference = "FTU-" + OffsetDateTime.now().format(java.time.format.DateTimeFormatter.ofPattern("yyyyMMdd")) + "-"
                    + UUID.randomUUID().toString().replace("-", "").substring(0, 8).toUpperCase();
        } while (transactionRepository.existsByReferenceNo(reference));
        return reference;
    }

    //=================== REFILL THE COMMISSION POOL FROM REVENUE ==============
    // One finance staff member can do this: the money stays inside the company (revenue to the pool).
    @Transactional
    public CommissionTopupResponse fundCommission(BigDecimal amount, String description, UUID adminUserId) {
        return fundCommission(amount, description, null, adminUserId);
    }

    /** source is COMPANY_FUNDING (the company's own money) or REVENUE (fees earned); left out means REVENUE. */
    @Transactional
    public CommissionTopupResponse fundCommission(BigDecimal amount, String description, String source, UUID adminUserId) {
        boolean fromFunding = "COMPANY_FUNDING".equalsIgnoreCase(source);
        if (source != null && !source.isBlank() && !fromFunding && !"REVENUE".equalsIgnoreCase(source)) {
            throw new BadRequestException("Choose where the money comes from: company funding or fee revenue.");
        }
        WalletType sourceType = fromFunding ? WalletType.COMPANY_FUNDING : WalletType.REVENUE;
        if (amount.compareTo(BigDecimal.ZERO) <= 0) {
            throw new BadRequestException(
                    "Topup amount must be positive"
            );
        }
        validateScale(amount);

        UserEntity admin = resolveAdmin(adminUserId);

        WalletEntity revenueWallet = walletRepository.findByWalletTypeForUpdate(sourceType)
                .orElseThrow(() -> new IllegalStateException("Source wallet not initialized"));

        WalletEntity commissionWallet = walletRepository.findByWalletTypeForUpdate(WalletType.COMMISSION)
                .orElseThrow(() -> new IllegalStateException(
                        "Commission wallet not initialized"
                ));

        if (revenueWallet.getBalance().compareTo(amount) < 0) {
            throw new BadRequestException(
                    fromFunding ? "Company funding is not enough to refill the commission pool" : "Insufficient revenue to refill the commission pool"
            );
        }

        BigDecimal revenuePreviousBalance = revenueWallet.getBalance();
        BigDecimal commissionPreviousBalance = commissionWallet.getBalance();

        revenueWallet.setBalance(
                normalizeZero(revenuePreviousBalance.subtract(amount))
        );
        commissionWallet.setBalance(
                normalizeZero(commissionPreviousBalance.add(amount))
        );

        TransactionJournalEntity journal = ledgerService.postJournal(LedgerTransactionType.TOPUP_COMMISSION, description, admin, List.of(
                new JournalLineRequest(revenueWallet.getId(), EntryType.DEBIT, amount),
                new JournalLineRequest(commissionWallet.getId(), EntryType.CREDIT, amount)
        ));

        walletRepository.save(revenueWallet);
        walletRepository.save(commissionWallet);
        transactionRepository.save(com.application.e_wallet.transaction.entity.TransactionEntity.builder()
                .referenceNo(companyMoveReference("PLR")).senderWallet(revenueWallet).receiverWallet(commissionWallet)
                .amount(amount).fee(BigDecimal.ZERO).commission(BigDecimal.ZERO)
                .transactionType(com.application.e_wallet.transaction.entity.TransactionType.POOL_REFILL.name())
                .status(com.application.e_wallet.transaction.entity.TransactionStatus.COMPLETED.name()).build());


        // Anything the pool could not pay while it was empty is paid now, oldest first.
        commissionService.settleOwed(admin);

        return new CommissionTopupResponse(
                journal.getReferenceNumber(),
                journal.getTransactionType().name(),
                "COMPLETED",
                revenueWallet.getCurrency(),
                amount,
                new WalletMovement(revenueWallet.getAccountName(), "DEBIT", revenuePreviousBalance, revenueWallet.getBalance()),
                new WalletMovement(commissionWallet.getAccountName(), "CREDIT", commissionPreviousBalance, commissionWallet.getBalance()),
                admin.getEmail()
        );
    }

    //=================== FLOAT PAID OUT FROM AN AGENT'S FLOAT WALLET BACK TO THE BANK ==============
    // Escrow pays the money out, so escrow and the agent's float both go down.
    @Transactional
    public void withdraw(UUID agentId, BigDecimal amount, String description, UUID adminUserId) {
        if (amount.compareTo(BigDecimal.ZERO) <= 0) {
            throw new BadRequestException(
                    "Withdraw amount must be positive"
            );
        }
        validateScale(amount);

        UserEntity admin = resolveAdmin(adminUserId);
        AgentEntity agent = resolveAgent(agentId);

        WalletEntity escrowWallet = walletRepository.findByWalletTypeForUpdate(WalletType.ESCROW_BANK)
                .orElseThrow(() -> new IllegalStateException("Escrow bank wallet not initialized"));

        WalletEntity agentWallet = walletRepository.findByUserIdAndWalletTypeForUpdate(agent.getUser().getId(), WalletType.AGENT_FLOAT)
                .orElseThrow(() -> new BadRequestException(
                        "Agent float wallet not found"
                ));

        if (agentWallet.getStatus() != WalletStatus.ACTIVE) {
            throw new BadRequestException("Agent float wallet is not active");
        }
        if (agentWallet.getBalance().compareTo(amount) < 0) {
            throw new BadRequestException("Insufficient agent float balance");
        }

        agentWallet.setBalance(normalizeZero(agentWallet.getBalance().subtract(amount)));
        escrowWallet.setBalance(normalizeZero(escrowWallet.getBalance().subtract(amount)));

        ledgerService.postJournal(LedgerTransactionType.AGENT_WITHDRAW, description, admin, List.of(
                new JournalLineRequest(agentWallet.getId(), EntryType.DEBIT, amount),
                new JournalLineRequest(escrowWallet.getId(), EntryType.CREDIT, amount)
        ));

        walletRepository.save(agentWallet);
        walletRepository.save(escrowWallet);
    }

    private static BigDecimal normalizeZero(BigDecimal amount) {
        return amount.compareTo(BigDecimal.ZERO) == 0 ? BigDecimal.ZERO : amount;
    }

    /**
      validate amount to have at least 2 decimal places only .
     */
    private void validateScale(BigDecimal amount) {
        if (amount.stripTrailingZeros().scale() > 2) {
            throw new BadRequestException("Amount must have at most 2 decimal places");
        }
    }

    private UserEntity resolveAdmin(UUID adminUserId) {
        return userRepository.findById(adminUserId)
                .orElseThrow(() -> new IllegalStateException("Authenticated user not found"));
    }

    private AgentEntity resolveAgent(UUID agentId) {
        return agentRepository.findById(agentId)
                .orElseThrow(() -> new BadRequestException("Agent not found"));
    }

    private TreasuryMetrics buildMetrics() {
        return new TreasuryMetrics(
                normalizeScale(treasuryRequestRepository.sumAmountByStatus(RequestStatus.PENDING)),
                treasuryRequestRepository.countByStatus(RequestStatus.PENDING),
                normalizeScale(treasuryRequestRepository.sumAmountByStatus(RequestStatus.APPROVED)),
                treasuryRequestRepository.countByStatus(RequestStatus.APPROVED)
        );
    }

    private static BigDecimal normalizeScale(BigDecimal amount) {
        return amount.setScale(2, RoundingMode.HALF_UP);
    }

    private TransactionJournalResponse toJournalResponse(TransactionJournalEntity journal) {
        List<JournalLineResponse> lines = journal.getLines().stream()
                .map(this::toJournalLineResponse)
                .toList();

        return new TransactionJournalResponse(
                journal.getId(),
                journal.getReferenceNumber(),
                journal.getTransactionType().name(),
                journal.getDescription(),
                journal.getCreatedBy().getId(),
                journal.getCreatedAt(),
                lines
        );
    }

    private JournalLineResponse toJournalLineResponse(TransactionJournalLineEntity line) {
        WalletEntity wallet = walletRepository.findById(line.getWalletId())
                .orElseThrow(() -> new IllegalStateException("Wallet not found for journal line: " + line.getWalletId()));

        return new JournalLineResponse(
                wallet.getId(),
                wallet.getAccountNumber(),
                ownerName(wallet),
                wallet.getWalletType().name(),
                line.getEntryType().name(),
                line.getAmount()
        );
    }

    private static String ownerName(WalletEntity wallet) {
        String accountName = wallet.getAccountName();
        int suffixIndex = accountName.indexOf(" — ");
        return suffixIndex == -1 ? accountName : accountName.substring(0, suffixIndex);
    }
}
