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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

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
        var later = SeededCase.payment("test-future", alert.getTransaction().getAccountId(),
                SeededCase.EVENT_TIME.plusSeconds(3600), 120);
        var lateArrival = SeededCase.payment("test-late", alert.getTransaction().getAccountId(),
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

    @Autowired com.fawwaz.transactionmonitor.investigation.InvestigationService investigations;

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.EnumSource(value = AlertStatus.class,
            names = {"ESCALATED", "DISMISSED", "FALSE_POSITIVE", "RESOLVED"})
    void everyClosureRequiresRationale(AlertStatus state) {
        long id = demo.submit();
        assertThrows(ResponseStatusException.class,
                () -> alerts.updateStatus(id, state, "  ", "analyst", null, null));
    }

    @Test
    void closedCaseStartsFreshDemoAndCannotQueueMoreWork() {
        long id = demo.submit();
        alerts.updateStatus(id, AlertStatus.RESOLVED, "Reviewed", "analyst", null, null);
        long next = demo.submit();
        assertNotEquals(id, next);
        assertEquals(AlertStatus.OPEN, alerts.getAlert(next).getStatus());
        assertEquals(12, history.prior(alerts.getAlert(next).getTransaction()).size());
        assertThrows(ResponseStatusException.class, () -> investigations.enqueue(id, "analyst"));
    }

    @Test
    void alteredDecisionRetryIsRejected() {
        long id = demo.submit();
        long run = investigations.enqueue(id, "analyst");
        runs.claim();
        runs.complete(run, "{}", "[]");
        alerts.updateStatus(id, AlertStatus.DISMISSED, "Reviewed", "analyst", run, "ACCEPTED");
        alerts.updateStatus(id, AlertStatus.DISMISSED, "Reviewed", "analyst", run, "ACCEPTED");
        assertEquals(2, alerts.history(id).size());
        assertThrows(ResponseStatusException.class, () ->
                alerts.updateStatus(id, AlertStatus.DISMISSED, "Reviewed", "analyst", run, "REJECTED"));
    }

    @Test
    void reportsRemainScopedAndAvailableAfterRetry() {
        long id = demo.submit();
        long run = investigations.enqueue(id, "analyst");
        runs.claim();
        runs.complete(run, "{}", "[]");
        long retry = investigations.enqueue(id, "analyst");
        assertEquals(List.of(retry, run), investigations.history(id));
        assertTrue(investigations.view(id, run).run().complete());
        assertThrows(ResponseStatusException.class, () -> investigations.view(id + 1, run));
    }

    @Test
    void assignmentIsAuditedAndCannotBeStolen() {
        long id = demo.submit();
        alerts.claim(id, "analyst", false);
        assertEquals("analyst", alerts.getAlert(id).getAssignee());
        assertEquals(2, alerts.history(id).size());
        assertThrows(ResponseStatusException.class, () -> alerts.claim(id, "other", false));
    }

    @Autowired WebApplicationContext web;
    @Autowired jakarta.validation.Validator validator;

    @Test
    void apiCannotWriteDemoIdentifiersAndExportRejectsChangedHistory() {
        long id = demo.submit();
        var txn = alerts.getAlert(id).getTransaction();
        var dto = new com.fawwaz.transactionmonitor.web.api.CreateTransactionRequest();
        dto.setAccountId(txn.getAccountId());
        dto.setExternalId(txn.getExternalId());
        assertFalse(validator.validateProperty(dto, "accountId").isEmpty());
        assertFalse(validator.validateProperty(dto, "externalId").isEmpty());
        long run = investigations.enqueue(id, "analyst");
        runs.claim();
        runs.complete(run, "{}", "[]");
        assertEquals(12, demo.export(id).history().size());
        history.prior(txn).getFirst().setAmount(java.math.BigDecimal.ONE);
        assertEquals(409, assertThrows(ResponseStatusException.class,
                () -> demo.export(id)).getStatusCode().value());
    }

    @Test
    void explorerAuditDashboardAndQueueRender() throws Exception {
        long id = demo.submit();
        alerts.claim(id, "analyst", false);
        var mvc = MockMvcBuilders.webAppContextSetup(web).build();
        String account = alerts.getAlert(id).getTransaction().getAccountId();
        var trend = mvc.perform(get("/transactions").param("q", account)).andReturn().getResponse().getContentAsString();
        assertTrue(trend.contains("Daily totals"));
        for (String path : List.of("/", "/alerts", "/alerts?status=OPEN", "/alerts/" + id,
                "/transactions?q=SYN-1042&sort=score", "/audit?q=claimed", "/evaluation",
                "/evaluation?period=validation")) {
            var html = mvc.perform(get(path)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
            assertFalse(html.isBlank(), path);
            if (path.startsWith("/evaluation")) assertTrue(html.contains("Isolation Forest"));
            if (path.startsWith("/audit")) assertTrue(html.contains("Claimed case"));
            if (path.startsWith("/transactions")) assertTrue(html.contains("SYN-1042"));
        }
    }

    @Test
    void queueOrdersByPriorityAndPagesInDatabase() throws Exception {
        long first = demo.submit();
        for (int i = 0; i < 26; i++) {
            var txn = SeededCase.payment("page-" + i, "queue-" + i, SeededCase.EVENT_TIME, 50000);
            txn.setNewBalanceDest(java.math.BigDecimal.ZERO);
            transactions.ingest(txn);
        }
        var mvc = MockMvcBuilders.webAppContextSetup(web).build();
        var result = mvc.perform(get("/alerts?status=OPEN")).andReturn().getModelAndView();
        var page = (org.springframework.data.domain.Page<?>) result.getModel().get("results");
        assertEquals(25, page.getNumberOfElements());
        assertTrue(page.hasNext());
        var top = (com.fawwaz.transactionmonitor.domain.Alert) page.getContent().getFirst();
        assertTrue(top.getRiskScore().getScore() >= alerts.getAlert(first).getRiskScore().getScore());
        mvc.perform(get("/alerts?page=1&status=OPEN")).andExpect(status().isOk());
    }

    @Autowired com.fawwaz.transactionmonitor.investigation.EvidenceTools evidence;

    @Test
    void guidanceMatchesAccountAndRuleContext() {
        var alert = alerts.getAlert(demo.submit());
        var notes = evidence.read("retrieve_guidance", alert);
        assertEquals(List.of("G1", "G3"), notes.stream().map(item -> item.id()).toList());
        assertTrue(notes.stream().allMatch(item -> item.sourceUrl() != null && item.retrievedOn() != null));
    }

    @Test
    void closedCaseHidesActionsAndKeepsReportLink() throws Exception {
        long id = demo.submit();
        long run = investigations.enqueue(id, "analyst");
        runs.claim();
        runs.complete(run, """
                {"observations":[{"fact":"Stored observation","evidenceIds":["T1"]}],
                "interpretation":"Review","uncertainty":"Unknown","recommendation":"REVIEW","guidanceIds":["G1"]}
                """, "[]");
        investigations.enqueue(id, "analyst");
        alerts.updateStatus(id, AlertStatus.RESOLVED, "Reviewed", "analyst", run, "ACCEPTED");
        var mvc = MockMvcBuilders.webAppContextSetup(web).build();
        var html = mvc.perform(get("/alerts/" + id + "?run=" + run)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertTrue(html.contains("Stored observation"));
        assertFalse(html.contains("/investigations"));
        assertFalse(html.contains("Record decision"));
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(booleans = {false, true})
    void closureRetiresPendingWorkAndRejectsLateResults(boolean started) {
        long id = demo.submit();
        long run = investigations.enqueue(id, "analyst");
        if (started) runs.claim();
        alerts.updateStatus(id, AlertStatus.FALSE_POSITIVE, "Expected purchase", "analyst", null, null);
        assertTrue(runs.claim().isEmpty());
        runs.complete(run, "{}", "[]");
        var retired = runs.find(id, run).orElseThrow();
        assertEquals("FAILED", retired.status());
        assertNull(retired.reportJson());
    }

    @Test
    void sampleMonthIsIdempotentAndSeparateFromTheReplay() throws Exception {
        var mvc = MockMvcBuilders.webAppContextSetup(web).build();
        demo.loadSample();
        var first = mvc.perform(get("/").param("samplePeriod", "true")).andExpect(status().isOk())
                .andReturn().getModelAndView().getModel();
        assertEquals(true, first.get("sampleLoaded"));
        assertEquals(List.of("LAB:1040", "LAB:1041"), profiles.linked("C-1001"));
        var directory = mvc.perform(get("/customers?q=Avery")).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertTrue(directory.contains("LAB:1040") && directory.contains("LAB:1041"));
        assertFalse(directory.contains("LAB:1042"));
        assertEquals(30, ((List<?>) first.get("daily")).size());
        demo.loadSample();
        var next = mvc.perform(get("/")).andReturn().getModelAndView().getModel();
        assertEquals(first.get("totalTransactions"), next.get("totalTransactions"));
        assertEquals(first.get("totalAlerts"), next.get("totalAlerts"));
        var subject = alerts.getAlert(demo.submit()).getTransaction();
        assertEquals(12, history.prior(subject).size());
    }

    @Test
    void analystLoginFormIsAvailable() throws Exception {
        var mvc = MockMvcBuilders.webAppContextSetup(web).build();
        var page = mvc.perform(get("/login")).andExpect(status().isOk()).andReturn().getResponse();
        assertTrue(page.getContentAsString().contains("current-password"));
    }

    @Autowired com.fawwaz.transactionmonitor.customer.CustomerProfiles profiles;

    @Test
    void caseEvidenceStaysFrozenWhileProfileChanges() throws Exception {
        var subject = alerts.getAlert(demo.submit()).getTransaction();
        var id = subject.getAccountId();
        var snapshot = profiles.atEvent(subject);
        assertEquals(12L, snapshot.get("previous"));
        transactions.ingest(SeededCase.payment("late-profile", id, SeededCase.EVENT_TIME.minusSeconds(12), 540));
        assertEquals(snapshot, profiles.atEvent(subject));
        assertEquals(14L, profiles.summary(id).get("payments"));
        var mvc = MockMvcBuilders.webAppContextSetup(web).build();
        var page = mvc.perform(get("/customers/account").param("id", id)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertTrue(page.contains("Casey Ellis"));
        mvc.perform(get("/customers/account").param("id", "missing")).andExpect(status().isNotFound());
    }

    @Test
    void unidentifiedAccountsDoNotShareAnOwner() throws Exception {
        transactions.ingest(SeededCase.payment("unlinked", "NEW1", SeededCase.EVENT_TIME, 10));
        assertNull(profiles.identity("NEW1").orElseThrow().get("customer_id"));
        assertTrue(profiles.linked(null).isEmpty());
        MockMvcBuilders.webAppContextSetup(web).build().perform(get("/customers/account?id=NEW1"))
                .andExpect(status().isOk());
    }

    @Test
    void loginAndWorkspaceShareThePackagedAppearanceControls() throws Exception {
        var mvc = MockMvcBuilders.webAppContextSetup(web).build();
        for (var path : List.of("/login", "/", "/customers", "/alerts", "/transactions", "/audit", "/evaluation")) {
            var html = mvc.perform(get(path)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
            assertTrue(html.contains("data-mode=\"light\""), path);
            assertTrue(html.contains("data-mode=\"dark\""), path);
            int script = html.indexOf("/styles/theme/theme.js");
            assertTrue(script > 0 && script < html.indexOf("/styles/theme/theme.css"), path);
        }
        for (var asset : List.of("theme.css", "theme.js", "display.woff2", "body.woff2",
                "mono.woff2", "label.woff2", "monitor.svg")) {
            mvc.perform(get("/styles/theme/" + asset)).andExpect(status().isOk());
        }
    }

    @Test
    void reportValidatorRejectsUnsuppliedCitation() {
        var report = new InvestigationReport(List.of(new InvestigationReport.Observation("Observed amount", List.of("X1"))),
                "Review atypical activity", "Purpose unavailable", "REVIEW", List.of("G1"));
        assertThrows(IllegalArgumentException.class, () -> report.validate(Set.of("R0", "G1")));
        assertDoesNotThrow(() -> report.validate(Set.of("X1", "G1")));
    }

    @Test
    void networkLimitsPeersToSharedPartiesWithinFocusWindow() throws Exception {
        var time = SeededCase.EVENT_TIME;
        transactions.ingest(SeededCase.payment("net-focus", "FOCUS", time, 120));
        var incoming = SeededCase.payment("net-in", "PEER", time.minusSeconds(60), 100);
        incoming.setType(com.fawwaz.transactionmonitor.domain.enums.TransactionType.CASH_IN);
        transactions.ingest(incoming);
        transactions.ingest(SeededCase.payment("net-low", "SMALL", time, 99));
        transactions.ingest(SeededCase.payment("net-old", "PAST", time.minusSeconds(8 * 86400), 150));
        transactions.ingest(SeededCase.payment("net-ahead", "FUTURE", time.plusSeconds(1), 150));
        var unrelated = SeededCase.payment("net-other", "OTHER", time, 100);
        unrelated.setCounterpartyId("FOCUS");
        transactions.ingest(unrelated);
        var mvc = MockMvcBuilders.webAppContextSetup(web).build();
        mvc.perform(get("/network?account=FOCUS&minimum=100&days=7"))
                .andExpect(status().isOk())
                .andExpect(model().attribute("rows", org.hamcrest.Matchers.hasSize(2)))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("data-account=\"PEER\"")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("data-flow=\"in\"")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("data-flow=\"out\"")));
        mvc.perform(get("/network?account=FOCUS&minimum=130"))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("No matching connections")));
        mvc.perform(get("/network?days=0")).andExpect(status().isBadRequest());
        mvc.perform(get("/network?minimum=-1")).andExpect(status().isBadRequest());
    }

    @Test
    void networkKeepsSeededReplayIsolatedAndLinksItsAlert() throws Exception {
        var id = demo.submit();
        var account = alerts.getAlert(id).getTransaction().getAccountId();
        transactions.ingest(SeededCase.payment("net-unlinked", "OTHER", SeededCase.EVENT_TIME, 120));
        var mvc = MockMvcBuilders.webAppContextSetup(web).build();
        mvc.perform(get("/network").param("account", account))
                .andExpect(status().isOk())
                .andExpect(model().attribute("rows", org.hamcrest.Matchers.hasSize(13)))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("href=\"/alerts/" + id + "\"")));
        mvc.perform(get("/network?account=OTHER")).andExpect(model().attribute("rows", org.hamcrest.Matchers.hasSize(1)));
    }

    @Test
    void networkBoundsEachLayerAndKeepsLatestEvidence() throws Exception {
        for (int i = 0; i < 6; i++) {
            var payment = SeededCase.payment("net-party-" + i, "CENTER", SeededCase.EVENT_TIME, 100 + i);
            payment.setCounterpartyId("MER-" + i);
            transactions.ingest(payment);
            transactions.ingest(SeededCase.payment("net-peer-" + i, "PEER-" + i, SeededCase.EVENT_TIME, 100 + i));
        }
        for (int i = 0; i < 21; i++) {
            transactions.ingest(SeededCase.payment("net-history-" + i, "CENTER",
                    SeededCase.EVENT_TIME.minusSeconds(i), i == 20 ? 999 : 100));
        }
        MockMvcBuilders.webAppContextSetup(web).build().perform(get("/network"))
                .andExpect(model().attribute("focus", "CENTER"))
                .andExpect(model().attribute("rows", org.hamcrest.Matchers.hasSize(28)))
                .andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("MER-1"))))
                .andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("PEER-1"))))
                .andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("999.00"))));
    }
}
