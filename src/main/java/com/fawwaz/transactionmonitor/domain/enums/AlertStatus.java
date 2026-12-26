package com.fawwaz.transactionmonitor.domain.enums;

import java.util.List;

public enum AlertStatus {
    OPEN, UNDER_REVIEW, RESOLVED, FALSE_POSITIVE, ESCALATED, DISMISSED;

    public List<AlertStatus> next() {
        return switch (this) {
            case OPEN -> List.of(UNDER_REVIEW, ESCALATED, DISMISSED, RESOLVED, FALSE_POSITIVE);
            case UNDER_REVIEW -> List.of(ESCALATED, DISMISSED, RESOLVED, FALSE_POSITIVE);
            default -> List.of();
        };
    }
}
