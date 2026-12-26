package com.fawwaz.transactionmonitor.investigation;

import java.util.List;
import java.util.Set;

public record InvestigationReport(List<Observation> observations, String interpretation, String uncertainty,
                                  String recommendation, List<String> guidanceIds) {
    public record Observation(String fact, List<String> evidenceIds) {}

    public void validate(Set<String> available) {
        if (observations == null || observations.isEmpty() || observations.size() > 4
                || !text(interpretation, 600) || !text(uncertainty, 450)
                || !("REVIEW".equals(recommendation) || "INSUFFICIENT_EVIDENCE".equals(recommendation))
                || guidanceIds == null || guidanceIds.isEmpty()
                || guidanceIds.stream().anyMatch(id -> id == null || !available.contains(id))) {
            throw new IllegalArgumentException("Invalid draft fields");
        }
        for (Observation observation : observations) {
            if (observation == null || !text(observation.fact(), 360) || observation.evidenceIds() == null
                    || observation.evidenceIds().isEmpty() || observation.evidenceIds().size() > 4
                    || observation.evidenceIds().stream().anyMatch(id -> id == null || !available.contains(id))) {
                throw new IllegalArgumentException("Draft refers to missing evidence");
            }
        }
    }

    private static boolean text(String value, int max) {
        return value != null && !value.isBlank() && value.length() <= max;
    }
}
