package org.delcom.ifs25002proyekpbo2026springboot.domain.model;

public record Box(
        Long id,
        String code,
        String name,
        String building,
        String floor
) {
}