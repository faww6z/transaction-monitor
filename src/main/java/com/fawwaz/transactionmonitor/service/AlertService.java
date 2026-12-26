package com.fawwaz.transactionmonitor.service;

import com.fawwaz.transactionmonitor.domain.Alert;
import com.fawwaz.transactionmonitor.domain.AlertEvent;
import com.fawwaz.transactionmonitor.domain.RiskScore;
import com.fawwaz.transactionmonitor.domain.Transaction;
import com.fawwaz.transactionmonitor.domain.enums.AlertStatus;
import com.fawwaz.transactionmonitor.investigation.InvestigationStore;
import com.fawwaz.transactionmonitor.repository.AlertEventRepository;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import com.fawwaz.transactionmonitor.repository.AlertRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Objects;
import java.util.Set;

@Service
public class AlertService {

    private final AlertRepository alertRepository;
    private final AlertEventRepository alertEventRepository;

    private final InvestigationStore investigations;

    public AlertService(AlertRepository alertRepository, AlertEventRepository alertEventRepository,
                        InvestigationStore investigations) {
        this.alertRepository = alertRepository;
        this.alertEventRepository = alertEventRepository;
        this.investigations = investigations;
    }

    @Transactional
    public Alert createOpenAlert(Transaction txn, RiskScore riskScore) {
        Alert alert = new Alert();
        alert.setTransaction(txn);
        alert.setRiskScore(riskScore);
        alert.setStatus(AlertStatus.OPEN);
        alert.setInvestigatorNote(null);
        Alert saved = alertRepository.save(alert);

        // First audit entry: the alert coming into existence (from nothing -> OPEN).
        alertEventRepository.save(
                new AlertEvent(saved, null, AlertStatus.OPEN, "Alert opened automatically", "system"));
        return saved;
    }

    public Alert lockActive(long id) {
        Alert alert = alertRepository.findForReview(id).orElseThrow(() -> new AlertNotFoundException(id));
        if (alert.getStatus().next().isEmpty()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "This case is closed");
        }
        return alert;
    }

    @Transactional
    public void claim(long id, String actor, boolean release) {
        Alert alert = lockActive(id);
        if (alert.getAssignee() != null && !actor.equals(alert.getAssignee())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Already assigned");
        }
        String next = release ? null : actor;
        if (Objects.equals(next, alert.getAssignee())) return;
        alert.setAssignee(next);
        alertEventRepository.save(new AlertEvent(alert, alert.getStatus(), alert.getStatus(),
                release ? "Released assignment" : "Claimed case", actor));
    }

    @Transactional(readOnly = true)
    public Alert getAlert(Long id) {
        return alertRepository.findById(id)
                .orElseThrow(() -> new AlertNotFoundException(id));
    }

    @Transactional(readOnly = true)
    public List<AlertEvent> history(Long alertId) {
        return alertEventRepository.findByAlertIdOrderByCreatedAtDesc(alertId);
    }

    @Transactional
    public Alert updateStatus(Long id, AlertStatus newStatus, String note, String actor,
                              Long investigationRunId, String draftDisposition) {
        Alert alert = alertRepository.findForReview(id).orElseThrow(() -> new AlertNotFoundException(id));
        AlertStatus previous = alert.getStatus();
        if (previous == newStatus && Objects.equals(note, alert.getInvestigatorNote())) {
            var last = alertEventRepository.findFirstByAlertIdOrderByIdDesc(id);
            boolean independent = draftDisposition == null || draftDisposition.isBlank();
            if (last != null && actor.equals(last.getActor())
                    && Objects.equals(last.getDraftDisposition(), independent ? null : draftDisposition)
                    && Objects.equals(last.getInvestigationRunId(), independent ? null : investigationRunId)) return alert;
        }
        if (!previous.next().contains(newStatus)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Alert state changed or transition is unavailable");
        }
        if (newStatus.next().isEmpty()
                && (note == null || note.isBlank())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Add a rationale for the decision");
        }
        if (note != null && note.length() > 2000) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Note exceeds 2,000 characters");
        }
        if (draftDisposition != null && !draftDisposition.isBlank()) {
            if (!Set.of("ACCEPTED", "REJECTED").contains(draftDisposition) || investigationRunId == null
                    || !investigations.completedForAlert(investigationRunId, id)) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Select a valid draft from this alert");
            }
        } else {
            draftDisposition = null;
            investigationRunId = null;
        }
        if (newStatus.next().isEmpty()) investigations.retireActive(id);
        alert.setStatus(newStatus);
        alert.setInvestigatorNote(note);
        alertEventRepository.save(new AlertEvent(alert, previous, newStatus, note, actor,
                investigationRunId, draftDisposition));
        return alert;
    }
}
