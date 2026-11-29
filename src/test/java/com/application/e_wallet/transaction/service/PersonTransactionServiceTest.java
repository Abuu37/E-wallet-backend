package com.application.e_wallet.transaction.service;

import com.application.e_wallet.agent.entity.AgentEntity;
import com.application.e_wallet.agent.repository.AgentRepository;
import com.application.e_wallet.common.exception.BadRequestException;
import com.application.e_wallet.customer.entity.CustomerEntity;
import com.application.e_wallet.customer.repository.CustomerRepository;
import com.application.e_wallet.transaction.dto.PersonTransactionsResponse;
import com.application.e_wallet.transaction.entity.TransactionEntity;
import com.application.e_wallet.transaction.repository.TransactionRepository;
import com.application.e_wallet.user.entity.UserEntity;
import com.application.e_wallet.wallet.entity.WalletEntity;
import com.application.e_wallet.wallet.entity.WalletType;
import com.application.e_wallet.wallet.repository.WalletRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.verifyNoInteractions;

/** Staff see everything one agent or customer took part in, with the totals worked out across all of it. */
@ExtendWith(MockitoExtension.class)
class PersonTransactionServiceTest {

    @Mock private AgentRepository agentRepository;
    @Mock private CustomerRepository customerRepository;
    @Mock private WalletRepository walletRepository;
    @Mock private TransactionRepository transactionRepository;
    @InjectMocks private PersonTransactionService service;

    private UserEntity agentUser;
    private UUID agentId;
    private WalletEntity floatWallet;
    private WalletEntity commissionWallet;
    private WalletEntity escrow;

    private static WalletEntity wallet(WalletType type, String number, String name) {
        return WalletEntity.builder().id(UUID.randomUUID()).walletType(type).accountNumber(number).accountName(name).currency("TZS").balance(BigDecimal.ZERO).build();
    }

    @BeforeEach
    void setUp() {
        agentUser = UserEntity.builder().id(UUID.randomUUID()).build();
        agentId = UUID.randomUUID();
        floatWallet = wallet(WalletType.AGENT_FLOAT, "010547904404", "Mshamu Mosha - Float");
        commissionWallet = wallet(WalletType.AGENT_COMMISSION, "023395613826", "Mshamu Mosha - Commission");
        escrow = wallet(WalletType.ESCROW_BANK, "090000000001", "Company Escrow Bank");
        lenient().when(agentRepository.findById(agentId)).thenReturn(Optional.of(AgentEntity.builder().id(agentId).user(agentUser).build()));
        lenient().when(walletRepository.findByUserIdAndWalletType(agentUser.getId(), WalletType.AGENT_FLOAT)).thenReturn(Optional.of(floatWallet));
        lenient().when(walletRepository.findByUserIdAndWalletType(agentUser.getId(), WalletType.AGENT_COMMISSION)).thenReturn(Optional.of(commissionWallet));
    }

    @Test
    void anAgentSeesTransactionsOfBothWalletsWithTotalsAcrossAllOfThem() {
        TransactionEntity topUp = TransactionEntity.builder().referenceNo("FBT-1").senderWallet(escrow).receiverWallet(floatWallet)
                .amount(new BigDecimal("200000")).fee(BigDecimal.ZERO).commission(BigDecimal.ZERO).transactionType("FLOAT_BANK_TOPUP").status("COMPLETED").build();
        lenient().when(transactionRepository.findByWalletIdInWithWallets(anyList(), any(Pageable.class))).thenReturn(new PageImpl<>(List.of(topUp)));
        lenient().when(transactionRepository.countInvolving(anyList())).thenReturn(12L);
        lenient().when(transactionRepository.sumCompletedInto(anyList())).thenReturn(new BigDecimal("400000"));
        lenient().when(transactionRepository.sumCompletedOutOf(anyList())).thenReturn(new BigDecimal("100000"));

        PersonTransactionsResponse r = service.forAgent(agentId);

        assertThat(r.total()).isEqualTo(12L);
        assertThat(r.moneyIn()).isEqualByComparingTo("400000");
        assertThat(r.moneyOut()).isEqualByComparingTo("100000");
        assertThat(r.accountNumbers()).containsExactly("010547904404", "023395613826");
        assertThat(r.transactions()).hasSize(1);
        assertThat(r.transactions().get(0).reference()).isEqualTo("FBT-1");
        assertThat(r.transactions().get(0).toAccountNumber()).isEqualTo("010547904404");
        assertThat(r.limit()).isEqualTo(200);
    }

    @Test
    void aCustomerSeesTheirOneWallet() {
        UUID customerId = UUID.randomUUID();
        UserEntity customerUser = UserEntity.builder().id(UUID.randomUUID()).build();
        WalletEntity main = wallet(WalletType.CUSTOMER_MAIN, "030000000001", "Amina Said");
        lenient().when(customerRepository.findById(customerId)).thenReturn(Optional.of(CustomerEntity.builder().id(customerId).user(customerUser).build()));
        lenient().when(walletRepository.findByUserIdAndWalletType(customerUser.getId(), WalletType.CUSTOMER_MAIN)).thenReturn(Optional.of(main));
        lenient().when(transactionRepository.findByWalletIdInWithWallets(anyList(), any(Pageable.class))).thenReturn(new PageImpl<>(List.of()));
        lenient().when(transactionRepository.countInvolving(anyList())).thenReturn(0L);
        lenient().when(transactionRepository.sumCompletedInto(anyList())).thenReturn(BigDecimal.ZERO);
        lenient().when(transactionRepository.sumCompletedOutOf(anyList())).thenReturn(BigDecimal.ZERO);

        PersonTransactionsResponse r = service.forCustomer(customerId);

        assertThat(r.accountNumbers()).containsExactly("030000000001");
        assertThat(r.transactions()).isEmpty();
    }

    @Test
    void anUnknownAgentOrCustomerIsRefused() {
        assertThatThrownBy(() -> service.forAgent(UUID.randomUUID())).isInstanceOf(BadRequestException.class).hasMessageContaining("Agent");
        assertThatThrownBy(() -> service.forCustomer(UUID.randomUUID())).isInstanceOf(BadRequestException.class).hasMessageContaining("Customer");
        verifyNoInteractions(transactionRepository);
    }
}
