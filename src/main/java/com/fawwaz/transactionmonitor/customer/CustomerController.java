package com.fawwaz.transactionmonitor.customer;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.server.ResponseStatusException;

@Controller
public class CustomerController {
    private final CustomerProfiles profiles;

    public CustomerController(CustomerProfiles profiles) {
        this.profiles = profiles;
    }

    @GetMapping("/customers")
    public String directory(@RequestParam(defaultValue = "") String q,
                            @RequestParam(defaultValue = "0") int page, Model model) {
        if (page < 0 || q.length() > 128) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        var rows = profiles.directory(q.strip(), page);
        model.addAttribute("rows", rows.stream().limit(25).toList());
        model.addAttribute("more", rows.size() > 25);
        model.addAttribute("page", page);
        model.addAttribute("q", q);
        return "customers";
    }

    @GetMapping("/customers/account")
    @Transactional(readOnly = true, isolation = org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
    public String profile(@RequestParam String id, Model model) {
        var profile = profiles.identity(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        model.addAttribute("profile", profile);
        model.addAttribute("linked", profiles.linked((String) profile.get("customer_id")));
        model.addAttribute("stats", profiles.summary(id));
        model.addAttribute("recipients", profiles.recipients(id));
        model.addAttribute("cases", profiles.cases(id));
        return "customer-profile";
    }
}
