package com.application.e_wallet.treasury.service;

import com.application.e_wallet.common.exception.BadRequestException;
import com.application.e_wallet.ledger.entity.EntryType;
import com.application.e_wallet.ledger.entity.LedgerTransactionType;
import com.application.e_wallet.ledger.entity.TransactionJournalEntity;
import com.application.e_wallet.ledger.entity.TransactionJournalLineEntity;
import com.application.e_wallet.ledger.repository.TransactionJournalLineRepository;
import com.application.e_wallet.treasury.dto.StatementResponse;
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
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.lenient;

/** A company statement lists every movement with a running balance that always ends on the real wallet balance. */
@ExtendWith(MockitoExtension.class)
class TreasuryStatementServiceTest {

    private static final ZoneId ZONE = ZoneId.of("Africa/Dar_es_Salaam");

    @Mock private WalletRepository walletRepository;
    @Mock private TransactionJournalLineRepository journalLines;
    @InjectMocks private TreasuryStatementService service;

    private WalletEntity funding;
    private WalletEntity escrow;

    private static OffsetDateTime day(int d) {
        return LocalDate.of(2026, 11, d).atTime(10, 0).atZone(ZONE).toOffsetDateTime();
    }

    private static TransactionJournalLineEntity line(WalletEntity wallet, EntryType entry, String amount, String ref, int day, LedgerTransactionType type) {
        TransactionJournalEntity journal = TransactionJournalEntity.builder().referenceNumber(ref).transactionType(type)
                .description(ref + " description").createdAt(day(day)).build();
        return TransactionJournalLineEntity.builder().id(UUID.randomUUID()).journal(journal).walletId(wallet.getId())
                .entryType(entry).amount(new BigDecimal(amount)).build();
    }

    @BeforeEach
    void setUp() {
        funding = WalletEntity.builder().id(UUID.randomUUID()).walletType(WalletType.COMPANY_FUNDING).accountName("Company Funding")
                .currency("TZS").balance(new BigDecimal("200000.00")).build();
        escrow = WalletEntity.builder().id(UUID.randomUUID()).walletType(WalletType.ESCROW_BANK).accountName("Company Escrow Bank")
                .currency("TZS").balance(new BigDecimal("700000.00")).build();
        lenient().when(walletRepository.findByWalletType(WalletType.COMPANY_FUNDING)).thenReturn(Optional.of(funding));
        lenient().when(walletRepository.findByWalletType(WalletType.ESCROW_BANK)).thenReturn(Optional.of(escrow));
    }

    @Test
    void aFundingStatementShowsMoneyInAndOutWithARunningBalanceThatEndsOnTheRealBalance() {
        lenient().when(journalLines.findAllByWalletIdOrderByJournal_CreatedAtAscIdAsc(funding.getId())).thenReturn(List.of(
                line(funding, EntryType.CREDIT, "500000", "J-1", 10, LedgerTransactionType.TREASURY_ADJUSTMENT),
                line(funding, EntryType.DEBIT, "300000", "J-2", 12, LedgerTransactionType.TOPUP_COMMISSION)));

        StatementResponse s = service.statement("COMPANY_FUNDING", null, null);

        assertThat(s.openingBalance()).isEqualByComparingTo("0");
        assertThat(s.totalIn()).isEqualByComparingTo("500000");
        assertThat(s.totalOut()).isEqualByComparingTo("300000");
        assertThat(s.closingBalance()).isEqualByComparingTo("200000");
        assertThat(s.lines()).hasSize(2);
        assertThat(s.lines().get(0).reference()).isEqualTo("J-2");
        assertThat(s.lines().get(0).balance()).isEqualByComparingTo("200000");
        assertThat(s.lines().get(1).balance()).isEqualByComparingTo("500000");
    }

    @Test
    void escrowGrowsOnADebitBecauseItIsTheBankAccountItself() {
        lenient().when(journalLines.findAllByWalletIdOrderByJournal_CreatedAtAscIdAsc(escrow.getId())).thenReturn(List.of(
                line(escrow, EntryType.DEBIT, "1000000", "J-1", 10, LedgerTransactionType.FLOAT_BANK_TOPUP),
                line(escrow, EntryType.CREDIT, "300000", "J-2", 11, LedgerTransactionType.BANK_WITHDRAW)));

        StatementResponse s = service.statement("ESCROW", null, null);

        assertThat(s.totalIn()).isEqualByComparingTo("1000000");
        assertThat(s.totalOut()).isEqualByComparingTo("300000");
        assertThat(s.closingBalance()).isEqualByComparingTo("700000");
    }

    @Test
    void aBalanceThatStartedBeforeTheFirstEntryShowsAsTheOpeningBalance() {
        funding.setBalance(new BigDecimal("250000.00"));
        lenient().when(journalLines.findAllByWalletIdOrderByJournal_CreatedAtAscIdAsc(funding.getId())).thenReturn(List.of(
                line(funding, EntryType.CREDIT, "200000", "J-1", 10, LedgerTransactionType.TREASURY_ADJUSTMENT)));

        StatementResponse s = service.statement("COMPANY_FUNDING", null, null);

        assertThat(s.openingBalance()).isEqualByComparingTo("50000");
        assertThat(s.closingBalance()).isEqualByComparingTo("250000");
    }

    @Test
    void aDateRangeOpensWithTheBalanceOfTheDayBeforeAndKeepsOnlyThatPeriod() {
        lenient().when(journalLines.findAllByWalletIdOrderByJournal_CreatedAtAscIdAsc(funding.getId())).thenReturn(List.of(
                line(funding, EntryType.CREDIT, "500000", "J-1", 10, LedgerTransactionType.TREASURY_ADJUSTMENT),
                line(funding, EntryType.DEBIT, "300000", "J-2", 12, LedgerTransactionType.TOPUP_COMMISSION)));

        StatementResponse s = service.statement("COMPANY_FUNDING", LocalDate.of(2026, 11, 12), LocalDate.of(2026, 11, 12));

        assertThat(s.openingBalance()).isEqualByComparingTo("500000");
        assertThat(s.lines()).hasSize(1);
        assertThat(s.totalOut()).isEqualByComparingTo("300000");
        assertThat(s.closingBalance()).isEqualByComparingTo("200000");
    }

    @Test
    void anUnknownWalletIsRefused() {
        assertThatThrownBy(() -> service.statement("CUSTOMER", null, null)).isInstanceOf(BadRequestException.class);
    }

    @Test
    void anEndDateBeforeTheStartDateIsRefused() {
        assertThatThrownBy(() -> service.statement("ESCROW", LocalDate.of(2026, 11, 12), LocalDate.of(2026, 11, 1)))
                .isInstanceOf(BadRequestException.class);
    }
}
