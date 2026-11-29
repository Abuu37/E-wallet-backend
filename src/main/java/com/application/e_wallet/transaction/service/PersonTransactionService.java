package com.application.e_wallet.transaction.service;

import com.application.e_wallet.agent.entity.AgentEntity;
import com.application.e_wallet.agent.repository.AgentRepository;
import com.application.e_wallet.common.exception.BadRequestException;
import com.application.e_wallet.customer.entity.CustomerEntity;
import com.application.e_wallet.customer.repository.CustomerRepository;
import com.application.e_wallet.transaction.dto.PersonTransactionsResponse;
import com.application.e_wallet.transaction.dto.TransactionListItem;
import com.application.e_wallet.transaction.entity.TransactionEntity;
import com.application.e_wallet.transaction.repository.TransactionRepository;
import com.application.e_wallet.wallet.entity.WalletEntity;
import com.application.e_wallet.wallet.entity.WalletType;
import com.application.e_wallet.wallet.repository.WalletRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Staff view of every transaction one agent or one customer took part in. */
@Service
@RequiredArgsConstructor
public class PersonTransactionService {

    /** The latest this many are returned; the screen filters and pages them. */
    static final int LIMIT = 200;

    private final AgentRepository agentRepository;
    private final CustomerRepository customerRepository;
    private final WalletRepository walletRepository;
    private final TransactionRepository transactionRepository;

    @Transactional(readOnly = true)
    public PersonTransactionsResponse forAgent(UUID agentId) {
        AgentEntity agent = agentRepository.findById(agentId).orElseThrow(() -> new BadRequestException("Agent not found"));
        UUID userId = agent.getUser().getId();
        List<WalletEntity> wallets = new ArrayList<>();
        walletRepository.findByUserIdAndWalletType(userId, WalletType.AGENT_FLOAT).ifPresent(wallets::add);
        walletRepository.findByUserIdAndWalletType(userId, WalletType.AGENT_COMMISSION).ifPresent(wallets::add);
        return build(wallets);
    }

    @Transactional(readOnly = true)
    public PersonTransactionsResponse forCustomer(UUID customerId) {
        CustomerEntity customer = customerRepository.findById(customerId).orElseThrow(() -> new BadRequestException("Customer not found"));
        List<WalletEntity> wallets = new ArrayList<>();
        walletRepository.findByUserIdAndWalletType(customer.getUser().getId(), WalletType.CUSTOMER_MAIN).ifPresent(wallets::add);
        return build(wallets);
    }

    private PersonTransactionsResponse build(List<WalletEntity> wallets) {
        if (wallets.isEmpty()) {
            return new PersonTransactionsResponse(0, BigDecimal.ZERO, BigDecimal.ZERO, List.of(), List.of(), LIMIT);
        }
        List<UUID> ids = wallets.stream().map(WalletEntity::getId).toList();
        List<TransactionListItem> items = transactionRepository
                .findByWalletIdInWithWallets(ids, PageRequest.of(0, LIMIT, Sort.by(Sort.Direction.DESC, "createdAt")))
                .getContent().stream().map(PersonTransactionService::toItem).toList();
        return new PersonTransactionsResponse(
                transactionRepository.countInvolving(ids),
                transactionRepository.sumCompletedInto(ids),
                transactionRepository.sumCompletedOutOf(ids),
                wallets.stream().map(WalletEntity::getAccountNumber).toList(),
                items,
                LIMIT);
    }

    private static TransactionListItem toItem(TransactionEntity t) {
        return new TransactionListItem(t.getReferenceNo(), t.getTransactionType(), t.getAmount(), t.getFee(), t.getCommission(), t.getStatus(),
                t.getCreatedAt(), t.getSenderWallet().getAccountNumber(), t.getSenderWallet().getAccountName(),
                t.getReceiverWallet().getAccountNumber(), t.getReceiverWallet().getAccountName());
    }
}
