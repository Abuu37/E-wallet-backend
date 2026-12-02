package com.application.e_wallet.ledger.repository;

import com.application.e_wallet.ledger.entity.EntryType;
import com.application.e_wallet.ledger.entity.TransactionJournalLineEntity;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface TransactionJournalLineRepository extends JpaRepository<TransactionJournalLineEntity, UUID> {

    @EntityGraph(attributePaths = "journal")
    Optional<TransactionJournalLineEntity> findFirstByWalletIdOrderByJournal_CreatedAtDesc(UUID walletId);

    @EntityGraph(attributePaths = "journal")
    List<TransactionJournalLineEntity> findTop5ByWalletIdInOrderByJournal_CreatedAtDesc(List<UUID> walletIds);

    @EntityGraph(attributePaths = "journal")
    List<TransactionJournalLineEntity> findAllByWalletIdOrderByJournal_CreatedAtAscIdAsc(UUID walletId);

    /** Lines touching any of these wallets in a time window, with their journal. */
    @EntityGraph(attributePaths = "journal")
    @Query("SELECT l FROM TransactionJournalLineEntity l WHERE l.walletId IN :walletIds AND l.journal.createdAt BETWEEN :from AND :to")
    List<TransactionJournalLineEntity> findAroundTime(@Param("walletIds") java.util.Collection<UUID> walletIds,
                                                      @Param("from") java.time.OffsetDateTime from, @Param("to") java.time.OffsetDateTime to);

    /** Total debits and credits posted to each wallet: [walletId, entryType, sum]. */
    @Query("SELECT l.walletId, l.entryType, SUM(l.amount) FROM TransactionJournalLineEntity l GROUP BY l.walletId, l.entryType")
    List<Object[]> sumByWalletAndEntry();

    @Query("SELECT COALESCE(SUM(l.amount), 0) FROM TransactionJournalLineEntity l WHERE l.entryType = :entryType")
    BigDecimal sumAmountByEntryType(@Param("entryType") EntryType entryType);
}
