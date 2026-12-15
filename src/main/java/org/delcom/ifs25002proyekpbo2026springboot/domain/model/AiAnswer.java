package org.delcom.ifs25002proyekpbo2026springboot.domain.model;

import java.util.List;

public record AiAnswer(
        String answer,
        String basis,
        boolean aiGenerated,
        boolean blockedMedical,
        List<String> suggestions
) {
}
