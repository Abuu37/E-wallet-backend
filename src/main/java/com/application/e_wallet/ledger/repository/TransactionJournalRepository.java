package com.application.e_wallet.ledger.repository;

import com.application.e_wallet.ledger.entity.TransactionJournalEntity;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import com.application.e_wallet.ledger.entity.LedgerTransactionType;

import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface TransactionJournalRepository extends JpaRepository<TransactionJournalEntity, UUID> {

    boolean existsByReferenceNumber(String referenceNumber);

    @EntityGraph(attributePaths = { "lines", "createdBy" })
    java.util.Optional<TransactionJournalEntity> findByReferenceNumber(String referenceNumber);

    /** One page of journal ids, newest first. The lines are loaded separately so paging stays in the database. */
    @Query(value = """
            SELECT j.id FROM TransactionJournalEntity j
            WHERE j.transactionType IN :types AND j.createdAt >= :start AND j.createdAt < :end
              AND (LOWER(j.referenceNumber) LIKE :like OR LOWER(j.description) LIKE :like)
            ORDER BY j.createdAt DESC, j.id DESC
            """, countQuery = """
            SELECT COUNT(j) FROM TransactionJournalEntity j
            WHERE j.transactionType IN :types AND j.createdAt >= :start AND j.createdAt < :end
              AND (LOWER(j.referenceNumber) LIKE :like OR LOWER(j.description) LIKE :like)
            """)
    Page<UUID> searchIds(@Param("types") Collection<LedgerTransactionType> types, @Param("like") String like,
                         @Param("start") OffsetDateTime start, @Param("end") OffsetDateTime end, Pageable pageable);

    @Query("SELECT DISTINCT j FROM TransactionJournalEntity j LEFT JOIN FETCH j.lines LEFT JOIN FETCH j.createdBy WHERE j.id IN :ids")
    List<TransactionJournalEntity> loadWithLines(@Param("ids") Collection<UUID> ids);

    @EntityGraph(attributePaths = "lines")
    List<TransactionJournalEntity> findAllByOrderByCreatedAtDesc();
}
