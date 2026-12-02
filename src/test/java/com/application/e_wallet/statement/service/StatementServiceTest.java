package com.application.e_wallet.statement.service;

import com.application.e_wallet.agent.repository.AgentRepository;
import com.application.e_wallet.common.exception.BadRequestException;
import com.application.e_wallet.customer.entity.CustomerEntity;
import com.application.e_wallet.customer.repository.CustomerRepository;
import com.application.e_wallet.ledger.entity.EntryType;
import com.application.e_wallet.ledger.entity.LedgerTransactionType;
import com.application.e_wallet.ledger.entity.TransactionJournalEntity;
import com.application.e_wallet.ledger.entity.TransactionJournalLineEntity;
import com.application.e_wallet.ledger.repository.TransactionJournalLineRepository;
import com.application.e_wallet.statement.dto.TransactionStatementResponse;
import com.application.e_wallet.transaction.entity.TransactionEntity;
import com.application.e_wallet.transaction.repository.TransactionRepository;
import com.application.e_wallet.treasury.service.TreasuryStatementService;
import com.application.e_wallet.wallet.entity.WalletEntity;
import com.application.e_wallet.wallet.entity.WalletType;
import com.application.e_wallet.wallet.repository.WalletRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.verify;

/** A transaction statement is private to the two wallets in it, shows the ledger lines posted, and masks numbers for non-staff. */
@ExtendWith(MockitoExtension.class)
class StatementServiceTest {

    @Mock private WalletRepository walletRepository;
    @Mock private CustomerRepository customerRepository;
    @Mock private AgentRepository agentRepository;
    @Mock private TransactionRepository transactionRepository;
    @Mock private TransactionJournalLineRepository journalLines;
    @Mock private TreasuryStatementService walletStatements;
    @InjectMocks private StatementService service;

    private final UUID callerId = UUID.randomUUID();
    private WalletEntity customer;
    private WalletEntity agent;
    private TransactionEntity tx;
    private OffsetDateTime now;

    @BeforeEach
    void setUp() {
        now = OffsetDateTime.now();
        customer = WalletEntity.builder().id(UUID.randomUUID()).walletType(WalletType.CUSTOMER_MAIN).accountName("Asha Juma")
                .accountNumber("038124415297").currency("TZS").balance(new BigDecimal("50000")).build();
        agent = WalletEntity.builder().id(UUID.randomUUID()).walletType(WalletType.AGENT_FLOAT).accountName("Agent One")
                .accountNumber("090000000686").currency("TZS").balance(new BigDecimal("900000")).build();
        tx = TransactionEntity.builder().referenceNo("TXN-20261201-ABCD1234").senderWallet(agent).receiverWallet(customer)
                .amount(new BigDecimal("50000")).fee(BigDecimal.ZERO).commission(new BigDecimal("300")).transactionType("CASH_IN")
                .status("COMPLETED").createdAt(now).build();
        lenient().when(transactionRepository.findByReferenceNo(tx.getReferenceNo())).thenReturn(Optional.of(tx));
    }

    private void journalFor(WalletEntity... wallets) {
        TransactionJournalEntity journal = TransactionJournalEntity.builder().referenceNumber("CSH-1").transactionType(LedgerTransactionType.CASH_IN)
                .description("Agent cash-in").createdAt(now.minusSeconds(1)).lines(new ArrayList<>()).build();
        for (int i = 0; i < wallets.length; i++) {
            journal.getLines().add(TransactionJournalLineEntity.builder().journal(journal).walletId(wallets[i].getId())
                    .entryType(i == 0 ? EntryType.DEBIT : EntryType.CREDIT).amount(new BigDecimal("50000")).build());
        }
        lenient().when(journalLines.findAroundTime(any(), any(), any())).thenReturn(List.of(journal.getLines().get(0)));
        lenient().when(walletRepository.findAllById(any())).thenReturn(List.of(agent, customer));
    }

    @Test
    void theCustomerInTheTransactionSeesItAsMoneyInWithMaskedNumbersAndTheLedgerLines() {
        journalFor(agent, customer);
        lenient().when(walletRepository.findAllByUserId(callerId)).thenReturn(List.of(customer));

        TransactionStatementResponse s = service.transaction(callerId, false, tx.getReferenceNo());

        assertThat(s.direction()).isEqualTo("IN");
        assertThat(s.from().accountNumber()).isEqualTo("••0686").doesNotContain("0900");
        assertThat(s.to().accountNumber()).isEqualTo("••5297");
        assertThat(s.ledger()).hasSize(2);
        assertThat(s.ledger().get(0).entryType()).isEqualTo("DEBIT");
        assertThat(s.ledger().get(0).accountNumber()).isEqualTo("••0686");
        assertThat(s.ledger().get(0).journalReference()).isEqualTo("CSH-1");
    }

    @Test
    void staffSeeFullNumbersAndNoDirection() {
        journalFor(agent, customer);

        TransactionStatementResponse s = service.transaction(callerId, true, tx.getReferenceNo());

        assertThat(s.direction()).isNull();
        assertThat(s.from().accountNumber()).isEqualTo("090000000686");
        assertThat(s.to().accountNumber()).isEqualTo("038124415297");
    }

    @Test
    void aStrangerGetsTheSameAnswerAsAMissingReference() {
        lenient().when(walletRepository.findAllByUserId(callerId)).thenReturn(List.of());

        assertThatThrownBy(() -> service.transaction(callerId, false, tx.getReferenceNo()))
                .isInstanceOf(BadRequestException.class).hasMessage("Transaction not found");
        assertThatThrownBy(() -> service.transaction(callerId, false, "TXN-NOPE"))
                .isInstanceOf(BadRequestException.class).hasMessage("Transaction not found");
    }

    @Test
    void noMatchingJournalGivesAnEmptyLedgerRatherThanAnError() {
        lenient().when(journalLines.findAroundTime(any(), any(), any())).thenReturn(List.of());

        assertThat(service.transaction(callerId, true, tx.getReferenceNo()).ledger()).isEmpty();
    }

    @Test
    void anAgentPicksFloatByDefaultAndCommissionOnRequest() {
        lenient().when(customerRepository.findByUserId(callerId)).thenReturn(Optional.empty());
        lenient().when(agentRepository.findByUserId(callerId)).thenReturn(Optional.of(org.mockito.Mockito.mock(com.application.e_wallet.agent.entity.AgentEntity.class)));
        WalletEntity commission = WalletEntity.builder().id(UUID.randomUUID()).walletType(WalletType.AGENT_COMMISSION).build();
        lenient().when(walletRepository.findByUserIdAndWalletType(callerId, WalletType.AGENT_FLOAT)).thenReturn(Optional.of(agent));
        lenient().when(walletRepository.findByUserIdAndWalletType(callerId, WalletType.AGENT_COMMISSION)).thenReturn(Optional.of(commission));

        service.mine(callerId, null, null, null);
        verify(walletStatements).statementFor(agent, null, null);
        service.mine(callerId, "commission", null, null);
        verify(walletStatements).statementFor(commission, null, null);
        assertThatThrownBy(() -> service.mine(callerId, "other", null, null)).isInstanceOf(BadRequestException.class);
    }

    @Test
    void aCustomerGetsTheirOwnMainWallet() {
        lenient().when(customerRepository.findByUserId(callerId)).thenReturn(Optional.of(org.mockito.Mockito.mock(CustomerEntity.class)));
        lenient().when(walletRepository.findByUserIdAndWalletType(callerId, WalletType.CUSTOMER_MAIN)).thenReturn(Optional.of(customer));

        service.mine(callerId, null, null, null);

        verify(walletStatements).statementFor(customer, null, null);
    }
}
