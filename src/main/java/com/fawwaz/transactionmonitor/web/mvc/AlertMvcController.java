package com.fawwaz.transactionmonitor.web.mvc;

import com.fawwaz.transactionmonitor.demo.DemoService;
import com.fawwaz.transactionmonitor.demo.SeededCase;
import com.fawwaz.transactionmonitor.domain.Alert;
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
import java.util.Comparator;
import java.util.List;

@Controller
public class AlertMvcController {

    private final AlertRepository alertRepository;
    private final AlertService alertService;
    private final AccountHistory history;
    private final RiskEvidence evidence;
    private final InvestigationService investigations;
    private final DemoService demo;

    public AlertMvcController(AlertRepository alertRepository, AlertService alertService, AccountHistory history,
                              RiskEvidence evidence, InvestigationService investigations, DemoService demo) {
        this.alertRepository = alertRepository;
        this.alertService = alertService;
        this.history = history;
        this.evidence = evidence;
        this.investigations = investigations;
        this.demo = demo;
    }

    @GetMapping("/alerts")
    public String list(@RequestParam(required = false) AlertStatus status, Model model) {
        List<Alert> alerts = (status == null) ? alertRepository.findAll()
                : alertRepository.findByStatusOrderByCreatedAtDesc(status);
        alerts.sort(Comparator.comparing(Alert::getCreatedAt).reversed());
        model.addAttribute("alerts", alerts);
        model.addAttribute("statuses", AlertStatus.values());
        model.addAttribute("selectedStatus", status);
        return "alerts";
    }

    @GetMapping("/alerts/{id}")
    public String detail(@PathVariable Long id, Model model) {
        var alert = alertService.getAlert(id);
        model.addAttribute("alert", alert);
        model.addAttribute("events", alertService.history(id));
        model.addAttribute("statuses", alert.getStatus().next());
        model.addAttribute("factors", evidence.find(alert.getRiskScore().getId()));
        model.addAttribute("history", history.prior(alert.getTransaction()).stream().limit(12).toList());
        model.addAttribute("investigation", investigations.latest(id));
        model.addAttribute("seededCase", SeededCase.SUBJECT_ID.equals(alert.getTransaction().getExternalId()));
        return "alert-detail";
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
