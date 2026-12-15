package org.delcom.ifs25002proyekpbo2026springboot.domain.model;

import java.time.Instant;

public record ProcurementRequest(
        Long id,
        String status,
        String periodLabel,
        long budgetAmount,
        long totalAmount,
        int itemCount,
        String requesterUsername,
        String approverUsername,
        String reason,
        Instant createdAt,
        boolean sample
) {
}