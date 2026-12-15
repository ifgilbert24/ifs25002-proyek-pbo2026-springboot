package org.delcom.ifs25002proyekpbo2026springboot.domain.model;

public record Item(
        Long id,
        String code,
        String name,
        String category,
        String unit,
        int packSize,
        long unitPrice,
        int parLevel,
        boolean mandatory
) {
}