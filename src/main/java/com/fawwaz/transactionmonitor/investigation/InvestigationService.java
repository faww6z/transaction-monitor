package com.fawwaz.transactionmonitor.investigation;

import com.fawwaz.transactionmonitor.service.AlertService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

import java.util.List;

@Service
public class InvestigationService {
    private static final Logger log = LoggerFactory.getLogger(InvestigationService.class);

    public record View(InvestigationStore.Run run, InvestigationReport report,
                       List<EvidenceTools.Item> evidence, List<InvestigationStore.ToolEvent> events) {}

    private final InvestigationStore store;
    private final AlertService alerts;
    private final OllamaInvestigator investigator;
    private final ObjectMapper json;
    private final String model;

    public InvestigationService(InvestigationStore store, AlertService alerts, OllamaInvestigator investigator,
                                ObjectMapper json, @Value("${app.investigation.model}") String model) {
        this.store = store;
        this.alerts = alerts;
        this.investigator = investigator;
        this.json = json;
        this.model = model;
    }

    @org.springframework.transaction.annotation.Transactional
    public long enqueue(long alertId, String actor) {
        alerts.lockActive(alertId);
        return store.enqueue(alertId, actor, model);
    }

    public View latest(long alertId) {
        return view(alertId, null);
    }

    public List<Long> history(long alertId) {
        return store.history(alertId);
    }

    public View view(long alertId, Long runId) {
        var selected = runId == null ? store.latest(alertId) : store.find(alertId, runId);
        if (runId != null && selected.isEmpty()) {
            throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.NOT_FOUND);
        }
        return selected.map(run -> {
            var report = run.complete() ? json.readValue(run.reportJson(), InvestigationReport.class) : null;
            List<EvidenceTools.Item> evidence = run.complete()
                    ? json.readValue(run.evidenceJson(), new TypeReference<>() {}) : List.of();
            return new View(run, report, evidence, store.events(run.id()));
        }).orElse(null);
    }

    @Scheduled(fixedDelay = 2000, initialDelay = 2000)
    public void processNext() {
        store.recoverStaleRuns();
        store.claim().ifPresent(this::execute);
    }

    private void execute(InvestigationStore.Run run) {
        try {
            var result = investigator.investigate(run, alerts.getAlert(run.alertId()));
            store.complete(run.id(), json.writeValueAsString(result.report()), json.writeValueAsString(result.evidence()));
        } catch (RuntimeException error) {
            log.warn("Investigation {} did not complete ({})", run.id(), error.getClass().getSimpleName());
            store.fail(run.id(), "The local model did not return a verified draft. Review the evidence or start another run.");
        }
    }
}
