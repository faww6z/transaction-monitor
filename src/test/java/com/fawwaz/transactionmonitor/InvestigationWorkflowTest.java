package com.fawwaz.transactionmonitor;

import com.fawwaz.transactionmonitor.demo.DemoService;
import com.fawwaz.transactionmonitor.demo.SeededCase;
import com.fawwaz.transactionmonitor.domain.enums.AlertStatus;
import com.fawwaz.transactionmonitor.investigation.InvestigationReport;
import com.fawwaz.transactionmonitor.investigation.InvestigationStore;
import com.fawwaz.transactionmonitor.service.AccountHistory;
import com.fawwaz.transactionmonitor.service.AlertService;
import com.fawwaz.transactionmonitor.service.TransactionService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@Transactional
class InvestigationWorkflowTest {
    @Autowired DemoService demo;
    @Autowired AlertService alerts;
    @Autowired AccountHistory history;
    @Autowired TransactionService transactions;
    @Autowired InvestigationStore runs;

    @Test
    void repeatedDemoPreservesOneAlertAndHistoricalEvidence() {
        long id = demo.submit();
        assertEquals(id, demo.submit());
        var alert = alerts.getAlert(id);
        assertEquals(0, alert.getRiskScore().getRuleScore());
        assertTrue(alert.getRiskScore().getStatisticalScore() >= 40);
        var later = SeededCase.payment("test-future", SeededCase.ACCOUNT,
                SeededCase.EVENT_TIME.plusSeconds(3600), 120);
        var lateArrival = SeededCase.payment("test-late", SeededCase.ACCOUNT,
                SeededCase.EVENT_TIME.minusSeconds(3600), 450);
        transactions.ingest(later);
        transactions.ingest(lateArrival);
        assertEquals(SeededCase.history().size(), history.prior(alert.getTransaction()).size());
        assertEquals(1, alerts.history(id).size());
    }

    @Test
    void onlyOneRunQueuesAndHumanDecisionRecordsItsDraft() {
        long id = demo.submit();
        long runId = runs.enqueue(id, "analyst", "fixture-model");
        assertEquals(runId, runs.enqueue(id, "analyst", "fixture-model"));
        assertEquals(runId, runs.claim().orElseThrow().id());
        runs.complete(runId, "{}", "[]");
        alerts.updateStatus(id, AlertStatus.ESCALATED, "Follow up the account history", "analyst", runId, "ACCEPTED");
        var event = alerts.history(id).getFirst();
        assertEquals(AlertStatus.ESCALATED, event.getToStatus());
        assertEquals("analyst", event.getActor());
        assertEquals(runId, event.getInvestigationRunId());
        assertEquals("ACCEPTED", event.getDraftDisposition());
        assertThrows(ResponseStatusException.class,
                () -> alerts.updateStatus(id, AlertStatus.DISMISSED, "Conflicting decision", "analyst", null, null));
    }

    @Test
    void reportValidatorRejectsUnsuppliedCitation() {
        var report = new InvestigationReport(List.of(new InvestigationReport.Observation("Observed amount", List.of("X1"))),
                "Review atypical activity", "Purpose unavailable", "REVIEW", List.of("G1"));
        assertThrows(IllegalArgumentException.class, () -> report.validate(Set.of("R0", "G1")));
        assertDoesNotThrow(() -> report.validate(Set.of("X1", "G1")));
    }
}
