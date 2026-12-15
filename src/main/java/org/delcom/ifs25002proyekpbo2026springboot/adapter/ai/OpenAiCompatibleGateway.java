package org.delcom.ifs25002proyekpbo2026springboot.adapter.ai;

import org.delcom.ifs25002proyekpbo2026springboot.domain.port.AiGateway;
import org.delcom.ifs25002proyekpbo2026springboot.framework.config.Siagap3kProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;

@Component
public class OpenAiCompatibleGateway implements AiGateway {
    private static final Logger LOG = LoggerFactory.getLogger(OpenAiCompatibleGateway.class);
    private static final String KEY_CONTENT = "content";

    private final Siagap3kProperties properties;
    private final ObjectMapper objectMapper;
    private final HttpClient httpClient;

    public OpenAiCompatibleGateway(Siagap3kProperties properties, ObjectMapper objectMapper) {
        this.properties = properties;
        this.objectMapper = objectMapper;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(5))
                .build();
    }

    @Override
    public Optional<String> complete(String systemPrompt, String userPrompt) {
        if (!properties.isAiConfigured()) {
            return Optional.empty();
        }
        String endpoint = resolveChatEndpoint(properties.getAiEndpoint());
        String model = (properties.getAiModel() == null || properties.getAiModel().isBlank())
                ? "gpt-4o-mini"
                : properties.getAiModel().trim();

        Map<String, Object> body = Map.of(
                "model", model,
                "temperature", 0.2,
                "max_tokens", 320,
                "messages", List.of(
                        Map.of("role", "system", KEY_CONTENT, systemPrompt),
                        Map.of("role", "user", KEY_CONTENT, userPrompt)
                )
        );

        String jsonBody;
        try {
            jsonBody = objectMapper.writeValueAsString(body);
        } catch (Exception ex) {
            LOG.warn("Gagal menyusun payload AI: {}", ex.getMessage());
            return Optional.empty();
        }

        for (int attempt = 1; attempt <= 2; attempt++) {
            try {
                HttpRequest request = HttpRequest.newBuilder()
                        .uri(URI.create(endpoint))
                        .timeout(Duration.ofSeconds(15))
                        .header("Content-Type", "application/json")
                        .header("Authorization", "Bearer " + properties.getAiKey().trim())
                        .POST(HttpRequest.BodyPublishers.ofString(jsonBody))
                        .build();

                HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
                int status = response.statusCode();
                if (status >= 200 && status < 300) {
                    return extractContent(response.body());
                }
                LOG.warn("Layanan AI mengembalikan status {} (percobaan {})", status, attempt);
                if (status != 429 && status < 500) {
                    return Optional.empty();
                }
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                return Optional.empty();
            } catch (IOException | IllegalArgumentException ex) {
                LOG.warn("Gagal menghubungi layanan AI (percobaan {}): {}", attempt, ex.getMessage());
            }
        }
        return Optional.empty();
    }

    private Optional<String> extractContent(String responseBody) {
        try {
            JsonNode root = objectMapper.readTree(responseBody);
            JsonNode contentNode = root.path("choices").path(0).path("message").path(KEY_CONTENT);
            if (contentNode.isString()) {
                String text = contentNode.asString("").trim();
                return text.isEmpty() ? Optional.empty() : Optional.of(text);
            }
        } catch (Exception ex) {
            LOG.warn("Gagal membaca respons JSON AI: {}", ex.getMessage());
        }
        return Optional.empty();
    }

    private String resolveChatEndpoint(String base) {
        String trimmed = base.trim();
        if (trimmed.endsWith("/")) {
            trimmed = trimmed.substring(0, trimmed.length() - 1);
        }
        if (trimmed.endsWith("/chat/completions")) {
            return trimmed;
        }
        return trimmed + "/chat/completions";
    }
}
