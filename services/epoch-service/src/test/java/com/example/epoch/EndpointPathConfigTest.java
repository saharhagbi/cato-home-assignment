package com.example.epoch;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse.BodyHandlers;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

/** The endpoint path and body limit come from configuration, not code. */
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"epoch.endpoint-path=/v2/epoch", "epoch.max-request-bytes=64"})
@ExtendWith(OutputCaptureExtension.class)
class EndpointPathConfigTest {

    @Value("${local.server.port}")
    int port;

    @Test
    void servesTheConfiguredPathOnly() throws Exception {
        assertThat(post("/v2/epoch", VALID)).isEqualTo(200);
        assertThat(post("/epoch", VALID)).isEqualTo(404);
    }

    @Test
    void enforcesTheConfiguredBodyLimit() throws Exception {
        assertThat(post("/v2/epoch", "{\"date\": \"" + "x".repeat(60) + "\"}")).isEqualTo(413);
    }

    @Test
    void logsTheEffectiveConfigurationAtStartup(CapturedOutput output) {
        assertThat(output.getOut()).contains("serving POST /v2/epoch, max request body 64 bytes");
    }

    private static final String VALID = "{\"date\": \"2026-06-15T10:00:00Z\"}";

    private int post(String path, String body) throws Exception {
        var request =
                HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                        .header("Content-Type", "application/json")
                        .POST(BodyPublishers.ofString(body))
                        .build();
        return HttpClient.newHttpClient().send(request, BodyHandlers.discarding()).statusCode();
    }
}
