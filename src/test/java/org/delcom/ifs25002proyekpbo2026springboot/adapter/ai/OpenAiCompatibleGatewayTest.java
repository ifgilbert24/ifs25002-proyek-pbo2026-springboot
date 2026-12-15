package org.delcom.ifs25002proyekpbo2026springboot.adapter.ai;

import com.sun.net.httpserver.HttpServer;
import org.delcom.ifs25002proyekpbo2026springboot.framework.config.Siagap3kProperties;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

class OpenAiCompatibleGatewayTest {
    private static final String SYSTEM_PROMPT = "system";
    private static final String USER_PROMPT = "user";

    @Test
    void returnsEmptyWhenAiIsNotConfiguredOrEndpointInsecure() {
        Siagap3kProperties props = new Siagap3kProperties();
        OpenAiCompatibleGateway gateway = new OpenAiCompatibleGateway(props, new ObjectMapper());
        assertThat(gateway.complete(SYSTEM_PROMPT, USER_PROMPT)).isEmpty();

        props.setAiEndpoint("http://example.com/v1");
        props.setAiKey("valid-test-key");
        assertThat(props.isAiConfigured()).isFalse();
        assertThat(gateway.complete(SYSTEM_PROMPT, USER_PROMPT)).isEmpty();

        props.setAiEndpoint("not a valid uri :::");
        assertThat(props.isAiConfigured()).isFalse();
    }

    @Test
    void handlesSuccessRetryBadStatusAndMalformedJson() throws IOException {
        AtomicInteger mode = new AtomicInteger(0);
        AtomicInteger calls = new AtomicInteger(0);

        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/chat/completions", exchange -> {
            int attempt = calls.incrementAndGet();
            int scenario = mode.get();
            int status = 200;
            String body = "{\"choices\":[{\"message\":{\"content\":\"  Stok aman.  \"}}]}";

            if (scenario == 1 && attempt == 1) {
                status = 429;
                body = "{\"error\":\"rate limit\"}";
            } else if (scenario == 2) {
                status = 400;
                body = "{\"error\":\"bad request\"}";
            } else if (scenario == 3) {
                status = 500;
                body = "{\"error\":\"server error\"}";
            } else if (scenario == 4) {
                body = "{\"choices\":[{\"message\":{\"content\":\"   \"}}]}";
            } else if (scenario == 5) {
                body = "{not-json";
            }

            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(status, bytes.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(bytes);
            }
        });
        server.start();

        try {
            int port = server.getAddress().getPort();
            Siagap3kProperties props = new Siagap3kProperties();
            props.setAiEndpoint("http://127.0.0.1:" + port + "/v1/");
            props.setAiKey("test-key-secret");
            props.setAiModel("test-model");
            OpenAiCompatibleGateway gateway = new OpenAiCompatibleGateway(props, new ObjectMapper());

            assertThat(props.isAiConfigured()).isTrue();
            assertThat(gateway.complete(SYSTEM_PROMPT, USER_PROMPT)).contains("Stok aman.");

            // Retry on 429 succeeds on attempt 2, also exercise explicit /chat/completions suffix.
            props.setAiEndpoint("http://127.0.0.1:" + port + "/v1/chat/completions");
            mode.set(1);
            calls.set(0);
            assertThat(gateway.complete(SYSTEM_PROMPT, USER_PROMPT)).contains("Stok aman.");
            assertThat(calls.get()).isEqualTo(2);

            // 400 does not retry.
            mode.set(2);
            calls.set(0);
            assertThat(gateway.complete(SYSTEM_PROMPT, USER_PROMPT)).isEmpty();
            assertThat(calls.get()).isEqualTo(1);

            // 500 retries once then returns empty.
            mode.set(3);
            calls.set(0);
            assertThat(gateway.complete(SYSTEM_PROMPT, USER_PROMPT)).isEmpty();
            assertThat(calls.get()).isEqualTo(2);

            // Blank content & invalid JSON return empty.
            mode.set(4);
            assertThat(gateway.complete(SYSTEM_PROMPT, USER_PROMPT)).isEmpty();

            mode.set(5);
            assertThat(gateway.complete(SYSTEM_PROMPT, USER_PROMPT)).isEmpty();
        } finally {
            server.stop(0);
        }
    }

    @Test
    void returnsEmptyWhenConnectionFails() {
        Siagap3kProperties props = new Siagap3kProperties();
        props.setAiEndpoint("http://127.0.0.1:1/v1");
        props.setAiKey("test-key-secret");
        OpenAiCompatibleGateway gateway = new OpenAiCompatibleGateway(props, new ObjectMapper());

        Optional<String> result = gateway.complete(SYSTEM_PROMPT, USER_PROMPT);
        assertThat(result).isEmpty();
    }
}
