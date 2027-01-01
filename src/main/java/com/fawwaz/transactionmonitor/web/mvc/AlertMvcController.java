package com.fawwaz.transactionmonitor.web.mvc;

import com.fawwaz.transactionmonitor.demo.DemoService;
import com.fawwaz.transactionmonitor.customer.CustomerProfiles;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import com.fawwaz.transactionmonitor.domain.enums.AlertStatus;
import com.fawwaz.transactionmonitor.investigation.InvestigationService;
import com.fawwaz.transactionmonitor.repository.AlertRepository;
import com.fawwaz.transactionmonitor.risk.RiskEvidence;
import com.fawwaz.transactionmonitor.service.AccountHistory;
import com.fawwaz.transactionmonitor.service.AlertService;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;

import java.security.Principal;

@Controller
public class AlertMvcController {

    private final AlertRepository alertRepository;
    private final AlertService alertService;
    private final AccountHistory history;
    private final RiskEvidence evidence;
    private final InvestigationService investigations;
    private final DemoService demo;

    private final CustomerProfiles profiles;

    public AlertMvcController(CustomerProfiles profiles, AlertRepository alertRepository, AlertService alertService, AccountHistory history,
                              RiskEvidence evidence, InvestigationService investigations, DemoService demo) {
        this.alertRepository = alertRepository;
        this.alertService = alertService;
        this.history = history;
        this.evidence = evidence;
        this.investigations = investigations;
        this.demo = demo;
        this.profiles = profiles;
    }

    @GetMapping("/alerts")
    public String list(@RequestParam(required = false) AlertStatus status,
                       @RequestParam(defaultValue = "0") int page, Model model) {
        var request = PageRequest.of(Math.max(0, page), 25, Sort.by("riskScore.score", "createdAt", "id").descending());
        var results = status == null ? alertRepository.findAll(request) : alertRepository.findByStatus(status, request);
        model.addAttribute("results", results);
        model.addAttribute("alerts", results.getContent());
        model.addAttribute("statuses", AlertStatus.values());
        model.addAttribute("selectedStatus", status);
        return "alerts";
    }

    @GetMapping("/alerts/{id}")
    public String detail(@PathVariable Long id, @RequestParam(required = false) Long run, Model model) {
        var alert = alertService.getAlert(id);
        var txn = alert.getTransaction();
        if (txn.getAccountId() != null && txn.getOccurredAt() != null) {
            model.addAttribute("customer", profiles.identity(txn.getAccountId()).orElse(null));
            model.addAttribute("baseline", profiles.atEvent(txn));
        }
        model.addAttribute("alert", alert);
        model.addAttribute("events", alertService.history(id));
        model.addAttribute("statuses", alert.getStatus().next());
        model.addAttribute("factors", evidence.find(alert.getRiskScore().getId()));
        model.addAttribute("history", history.prior(alert.getTransaction()).stream().limit(12).toList());
        var runs = investigations.history(id);
        model.addAttribute("runs", runs);
        model.addAttribute("latest", run == null || (!runs.isEmpty() && run.equals(runs.getFirst())));
        model.addAttribute("investigation", investigations.view(id, run));
        model.addAttribute("seededCase", DemoService.isDemo(alert.getTransaction()));
        return "alert-detail";
    }

    @PostMapping("/alerts/{id}/assignment")
    public String assign(@PathVariable long id, @RequestParam boolean release, Principal principal) {
        alertService.claim(id, principal.getName(), release);
        return redirect(id);
    }

    @PostMapping("/demo")
    public String startDemo() {
        return redirect(demo.submit());
    }

    @PostMapping("/alerts/{id}/investigations")
    public String investigate(@PathVariable long id, Principal principal) {
        investigations.enqueue(id, principal.getName());
        return redirect(id);
    }

    @GetMapping("/alerts/{id}/replay-fixture")
    @ResponseBody
    public DemoService.Replay replayFixture(@PathVariable long id) {
        return demo.export(id);
    }

    @PostMapping("/alerts/{id}/status")
    public String updateStatus(@PathVariable Long id, @RequestParam AlertStatus status,
                               @RequestParam(required = false) String investigatorNote,
                               @RequestParam(required = false) Long investigationRunId,
                               @RequestParam(required = false) String draftDisposition,
                               Principal principal) {
        alertService.updateStatus(id, status, investigatorNote, principal.getName(), investigationRunId, draftDisposition);
        return redirect(id);
    }

    private String redirect(long id) {
        return "redirect:/alerts/" + id;
    }
}
