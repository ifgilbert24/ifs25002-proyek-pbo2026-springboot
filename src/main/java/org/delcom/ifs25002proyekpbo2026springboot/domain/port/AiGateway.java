package org.delcom.ifs25002proyekpbo2026springboot.domain.port;

import java.util.Optional;

public interface AiGateway {
    Optional<String> complete(String systemPrompt, String userPrompt);
}
