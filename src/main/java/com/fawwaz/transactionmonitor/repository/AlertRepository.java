package com.fawwaz.transactionmonitor.repository;

import com.fawwaz.transactionmonitor.domain.Alert;
import com.fawwaz.transactionmonitor.domain.enums.AlertStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

import java.util.List;

public interface AlertRepository extends JpaRepository<Alert, Long> {
    List<Alert> findByStatusOrderByCreatedAtDesc(AlertStatus status);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select a from Alert a where a.id = :id")
    java.util.Optional<Alert> findForReview(long id);

    java.util.Optional<Alert> findByTransaction_Id(Long transactionId);

    List<Alert> findTop8ByTransaction_IdInOrderByCreatedAtDesc(List<Long> transactionIds);

    long countByStatus(AlertStatus status);

    List<Alert> findTop10ByOrderByCreatedAtDesc();
}
