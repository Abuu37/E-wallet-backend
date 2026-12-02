package com.application.e_wallet.ledger.service;

import com.application.e_wallet.common.exception.BadRequestException;
import com.application.e_wallet.ledger.dto.TrialBalanceResponse;
import com.application.e_wallet.ledger.entity.EntryType;
import com.application.e_wallet.ledger.repository.TransactionJournalLineRepository;
import com.application.e_wallet.ledger.repository.TransactionJournalRepository;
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
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.lenient;

/** The trial balance adds every debit and credit, and the reconciliation compares the bank account with what the platform owes. */
@ExtendWith(MockitoExtension.class)
class LedgerBookServiceTest {

    @Mock private TransactionJournalRepository journals;
    @Mock private TransactionJournalLineRepository lines;
    @Mock private WalletRepository wallets;
    @InjectMocks private LedgerBookService service;

    private WalletEntity escrow;
    private WalletEntity customer;

    private static WalletEntity wallet(WalletType type, String balance) {
        return WalletEntity.builder().id(UUID.randomUUID()).walletType(type).accountName(type.name()).accountNumber("000").currency("TZS").balance(new BigDecimal(balance)).build();
    }

    @BeforeEach
    void setUp() {
        escrow = wallet(WalletType.ESCROW_BANK, "100000.00");
        customer = wallet(WalletType.CUSTOMER_MAIN, "100000.00");
        lenient().when(wallets.findAll()).thenReturn(List.of(escrow, customer));
    }

    private void postings(String debitEscrow, String creditCustomer) {
        lenient().when(lines.sumByWalletAndEntry()).thenReturn(List.of(
                new Object[] { escrow.getId(), EntryType.DEBIT, new BigDecimal(debitEscrow) },
                new Object[] { customer.getId(), EntryType.CREDIT, new BigDecimal(creditCustomer) }));
    }

    @Test
    void equalDebitsAndCreditsAreBalancedAndTheBankCoversWhatIsOwed() {
        postings("100000", "100000");

        TrialBalanceResponse t = service.trialBalance();

        assertThat(t.balanced()).isTrue();
        assertThat(t.totalDebits()).isEqualByComparingTo("100000");
        assertThat(t.totalCredits()).isEqualByComparingTo("100000");
        assertThat(t.rows()).extracting(TrialBalanceResponse.Row::accountType).containsExactly("ESCROW_BANK", "CUSTOMER_MAIN");
        assertThat(t.reconciliation().matched()).isTrue();
        assertThat(t.reconciliation().difference()).isEqualByComparingTo("0");
    }

    @Test
    void aShortfallIsShownAsADifferenceNotHidden() {
        customer.setBalance(new BigDecimal("120000.00"));
        postings("100000", "100000");

        TrialBalanceResponse t = service.trialBalance();

        assertThat(t.reconciliation().matched()).isFalse();
        assertThat(t.reconciliation().difference()).isEqualByComparingTo("-20000");
    }

    @Test
    void unequalDebitsAndCreditsAreNotBalanced() {
        postings("100000", "90000");

        assertThat(service.trialBalance().balanced()).isFalse();
    }

    @Test
    void theJournalRejectsAnEndDateBeforeTheStartAndAnUnknownType() {
        assertThatThrownBy(() -> service.journal(null, null, LocalDate.of(2026, 12, 5), LocalDate.of(2026, 12, 1), 0, 20))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> service.journal("NOPE", null, null, null, 0, 20)).isInstanceOf(BadRequestException.class);
    }
}
