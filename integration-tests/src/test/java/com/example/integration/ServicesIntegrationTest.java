package com.example.integration;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandlers;
import java.time.Duration;
import java.time.Instant;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.Network;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.images.ImagePullPolicy;

/**
 * Runs the real images of both services on a private network, wired the same way as in
 * docker-compose.yml, and talks to them over HTTP from outside, as a client would.
 */
class ServicesIntegrationTest {

    private static final String TAG = System.getProperty("image.tag", "local");
    private static final Duration STARTUP = Duration.ofSeconds(90);

    // How far /now may be from this test's clock. They are different clocks: /now reads the
    // container's, this test reads the host's. On Linux (and CI) they are the same clock. On
    // macOS/Windows containers run in a VM whose clock can fall minutes behind after the laptop
    // sleeps. 5 minutes absorbs that, and a broken /now (e.g. "now is 0") is off by years.
    private static final long CLOCK_TOLERANCE_SECONDS = 300;

    private static final Network network = Network.newNetwork();

    // Only ever use the images `make build` produced; never pull a same-named one from a registry.
    private static final ImagePullPolicy LOCAL_ONLY = image -> false;

    private static final GenericContainer<?> epoch =
            new GenericContainer<>("epoch-service:" + TAG)
                    .withImagePullPolicy(LOCAL_ONLY)
                    .withNetwork(network)
                    // now-time-service reaches it by this name, as on the compose network.
                    .withNetworkAliases("epoch-service")
                    .withExposedPorts(8081)
                    .waitingFor(Wait.forHttp("/readyz").withStartupTimeout(STARTUP));

    private static final GenericContainer<?> now =
            new GenericContainer<>("now-time-service:" + TAG)
                    .withImagePullPolicy(LOCAL_ONLY)
                    .withNetwork(network)
                    .withEnv("EPOCH_BASEURL", "http://epoch-service:8081")
                    .withExposedPorts(8080)
                    // It has no health endpoint, and /now would depend on the epoch service.
                    .waitingFor(
                            Wait.forLogMessage(".*Started NowTimeServiceApplication.*", 1)
                                    .withStartupTimeout(STARTUP))
                    .dependsOn(epoch);

    private static final HttpClient http = HttpClient.newHttpClient();
    private static final Pattern NOW_MESSAGE =
            Pattern.compile("\\{\"message\":\"now is (-?\\d+)\"}");

    @BeforeAll
    static void start() {
        now.start(); // starts the epoch service first (dependsOn)
    }

    @AfterAll
    static void stop() {
        // Each step runs even if the one before it fails, so nothing is left behind.
        try {
            now.stop();
        } finally {
            try {
                epoch.stop();
            } finally {
                network.close();
            }
        }
    }

    @Test
    void nowTimeServiceGetsTheCurrentEpochFromEpochService() throws Exception {
        long before = Instant.now().getEpochSecond();
        HttpResponse<String> response = get(now, "/now");
        long after = Instant.now().getEpochSecond();

        assertThat(response.statusCode()).isEqualTo(200);
        Matcher message = NOW_MESSAGE.matcher(response.body());
        assertThat(message.matches()).as("body: %s", response.body()).isTrue();
        // The current time, converted for real.
        assertThat(Long.parseLong(message.group(1)))
                .isBetween(before - CLOCK_TOLERANCE_SECONDS, after + CLOCK_TOLERANCE_SECONDS);
    }

    @Test
    void epochServiceConvertsTheAssignmentExample() throws Exception {
        HttpResponse<String> response = postEpoch("{\"date\":\"2026-06-15T10:00:00Z\"}");

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.body()).isEqualTo("{\"epoch\":1781517600}");
    }

    @Test
    void epochServiceRejectsAnInvalidDateWithProblemDetails() throws Exception {
        HttpResponse<String> response = postEpoch("{\"date\":\"not-a-date\"}");

        assertThat(response.statusCode()).isEqualTo(400);
        assertThat(response.headers().firstValue("Content-Type"))
                .hasValue("application/problem+json");
        assertThat(response.body()).contains("must be an ISO-8601 date-time");
    }

    @Test
    void nowTimeServiceSurvivesAnUnresponsiveEpochServiceAndRecovers() throws Exception {
        // Pause rather than stop: a stopped Testcontainers container is removed, and a new
        // one would get a different address.
        var docker = epoch.getDockerClient();
        docker.pauseContainerCmd(epoch.getContainerId()).exec();
        try {
            assertThat(get(now, "/now").statusCode()).isEqualTo(500);
            assertThat(now.isRunning()).isTrue();
        } finally {
            docker.unpauseContainerCmd(epoch.getContainerId()).exec();
        }
        assertThat(get(now, "/now").statusCode()).isEqualTo(200);
    }

    private static HttpResponse<String> get(GenericContainer<?> container, String path)
            throws Exception {
        return http.send(request(container, path).GET().build(), BodyHandlers.ofString());
    }

    private static HttpResponse<String> postEpoch(String json) throws Exception {
        HttpRequest request =
                request(epoch, "/epoch")
                        .header("Content-Type", "application/json")
                        .POST(BodyPublishers.ofString(json))
                        .build();
        return http.send(request, BodyHandlers.ofString());
    }

    private static HttpRequest.Builder request(GenericContainer<?> container, String path) {
        URI uri =
                URI.create(
                        "http://"
                                + container.getHost()
                                + ":"
                                + container.getFirstMappedPort()
                                + path);
        // Longer than now-time-service's 5 s timeout towards the epoch service, so the pause
        // test receives its 500 instead of timing out itself.
        return HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(15));
    }
}
