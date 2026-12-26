package com.fawwaz.transactionmonitor.investigation;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

@Repository
public class InvestigationStore {
    public record Run(long id, long alertId, String requestedBy, String status, String model,
                      Instant requestedAt, Instant startedAt, Instant finishedAt,
                      String reportJson, String evidenceJson, String failureMessage) {
        public boolean active() { return "QUEUED".equals(status) || "RUNNING".equals(status); }
        public boolean complete() { return "COMPLETE".equals(status); }
    }

    public record ToolEvent(String tool, String origin, String outcome, String evidenceIds, long elapsedMs, Instant createdAt) {}

    private final JdbcClient jdbc;

    public InvestigationStore(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public long enqueue(long alertId, String actor, String model) {
        return jdbc.sql("""
                INSERT INTO investigation_runs (alert_id, requested_by, status, model)
                VALUES (?, ?, 'QUEUED', ?) ON CONFLICT DO NOTHING RETURNING id
                """).params(alertId, actor, model).query(Long.class).optional()
                .or(() -> jdbc.sql("""
                        SELECT id FROM investigation_runs WHERE alert_id = ? ORDER BY id DESC LIMIT 1
                        """).param(alertId).query(Long.class).optional())
                .orElseThrow();
    }

    public Optional<Run> claim() {
        return jdbc.sql("""
                UPDATE investigation_runs SET status = 'RUNNING', started_at = CURRENT_TIMESTAMP
                WHERE id = (SELECT id FROM investigation_runs WHERE status = 'QUEUED'
                            ORDER BY id LIMIT 1 FOR UPDATE SKIP LOCKED)
                RETURNING *
                """).query(Run.class).optional();
    }

    public void retireActive(long alertId) {
        jdbc.sql("""
                UPDATE investigation_runs SET status = 'FAILED', finished_at = CURRENT_TIMESTAMP,
                    failure_message = 'Case closed before the draft completed.'
                WHERE alert_id = ? AND status IN ('QUEUED', 'RUNNING')
                """).param(alertId).update();
    }

    public void recoverStaleRuns() {
        jdbc.sql("""
                UPDATE investigation_runs SET status = 'FAILED', finished_at = CURRENT_TIMESTAMP,
                    failure_message = 'The previous worker stopped. Start another run to retry.'
                WHERE status = 'RUNNING' AND started_at < CURRENT_TIMESTAMP - INTERVAL '5 minutes'
                """).update();
    }

    public boolean completedForAlert(long runId, long alertId) {
        return jdbc.sql("SELECT EXISTS (SELECT 1 FROM investigation_runs WHERE id = ? AND alert_id = ? AND status = 'COMPLETE')")
                .params(runId, alertId).query(Boolean.class).single();
    }

    public List<Long> history(long alertId) {
        return jdbc.sql("SELECT id FROM investigation_runs WHERE alert_id = ? ORDER BY id DESC")
                .param(alertId).query(Long.class).list();
    }

    public Optional<Run> find(long alertId, long runId) {
        return jdbc.sql("SELECT * FROM investigation_runs WHERE alert_id = ? AND id = ?")
                .params(alertId, runId).query(Run.class).optional();
    }

    public Optional<Run> latest(long alertId) {
        return jdbc.sql("SELECT * FROM investigation_runs WHERE alert_id = ? ORDER BY id DESC LIMIT 1")
                .param(alertId).query(Run.class).optional();
    }

    public List<ToolEvent> events(long runId) {
        return jdbc.sql("""
                SELECT tool, origin, outcome, evidence_ids, elapsed_ms, created_at
                FROM investigation_tool_events WHERE run_id = ? ORDER BY id
                """).param(runId).query(ToolEvent.class).list();
    }

    public void toolEvent(long runId, String tool, String origin, String outcome, String evidenceIds, long elapsedMs) {
        jdbc.sql("""
                INSERT INTO investigation_tool_events (run_id, tool, origin, outcome, evidence_ids, elapsed_ms)
                VALUES (?, ?, ?, ?, ?, ?)
                """).params(runId, tool, origin, outcome, evidenceIds, elapsedMs).update();
    }

    public void complete(long id, String report, String evidence) {
        jdbc.sql("""
                UPDATE investigation_runs SET status = 'COMPLETE', report_json = ?, evidence_json = ?,
                    finished_at = CURRENT_TIMESTAMP WHERE id = ? AND status = 'RUNNING'
                """).params(report, evidence, id).update();
    }

    public void fail(long id, String message) {
        jdbc.sql("""
                UPDATE investigation_runs SET status = 'FAILED', failure_message = ?,
                    finished_at = CURRENT_TIMESTAMP WHERE id = ? AND status = 'RUNNING'
                """).params(message, id).update();
    }
}
