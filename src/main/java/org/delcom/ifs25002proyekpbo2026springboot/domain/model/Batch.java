package org.delcom.ifs25002proyekpbo2026springboot.domain.model;

import java.time.LocalDate;

public record Batch(
        Long id,
        Long itemId,
        Long boxId,
        String batchNo,
        LocalDate receivedDate,
        LocalDate expiryDate,
        int qtyRemaining,
        boolean sample
) {
}