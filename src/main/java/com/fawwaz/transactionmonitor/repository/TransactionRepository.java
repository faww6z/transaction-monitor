package com.fawwaz.transactionmonitor.repository;

import com.fawwaz.transactionmonitor.domain.Transaction;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface TransactionRepository extends JpaRepository<Transaction, Long> {
    Optional<Transaction> findByExternalId(String externalId);

    @Query("""
            select t from Transaction t
            where t.accountId = :accountId and t.createdAt <= :availableAt
              and t.occurredAt >= :start
              and (t.occurredAt < :eventTime or (t.occurredAt = :eventTime and t.id < :id))
            order by t.occurredAt desc, t.id desc
            """)
    List<Transaction> findPriorAccountActivity(
            @Param("accountId") String accountId,
            @Param("availableAt") Instant availableAt,
            @Param("start") Instant start,
            @Param("eventTime") Instant eventTime,
            @Param("id") Long id,
            Pageable limit);
}
