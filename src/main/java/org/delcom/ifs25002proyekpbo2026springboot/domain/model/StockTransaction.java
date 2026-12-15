package org.delcom.ifs25002proyekpbo2026springboot.domain.model;

import java.time.Instant;

public record StockTransaction(
        Long id,
        String txType,
        Long itemId,
        Long boxId,
        Long batchId,
        int qty,
        String reasonCategory,
        String actorUsername,
        Instant createdAt,
        boolean sample
) {
}