package com.fawwaz.transactionmonitor.repository;

import com.fawwaz.transactionmonitor.domain.Alert;
import com.fawwaz.transactionmonitor.domain.enums.AlertStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.util.List;
import java.util.Optional;

public interface AlertRepository extends JpaRepository<Alert, Long> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select a from Alert a where a.id = :id")
    Optional<Alert> findForReview(long id);

    Optional<Alert> findByTransaction_Id(Long transactionId);

    List<Alert> findTop8ByTransaction_IdInOrderByCreatedAtDesc(List<Long> transactionIds);

    @Query(value = "SELECT 1 FROM pg_advisory_xact_lock(70420251)", nativeQuery = true)
    int lockDemo();

    Optional<Alert> findFirstByTransaction_AccountIdStartingWithOrderByIdDesc(String prefix);

    Page<Alert> findByStatus(AlertStatus status, Pageable page);

    long countByStatus(AlertStatus status);

    List<Alert> findTop10ByOrderByCreatedAtDesc();
}
