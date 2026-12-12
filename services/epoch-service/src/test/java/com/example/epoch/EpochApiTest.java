package com.example.epoch;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayInputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublisher;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandlers;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.Import;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Black-box tests over real HTTP against the embedded server, one per documented status code. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(EpochApiTest.FailingController.class)
@ExtendWith(OutputCaptureExtension.class)
class EpochApiTest {

    private static final HttpClient HTTP = HttpClient.newHttpClient();
    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Value("${local.server.port}")
    int port;

    // --- 200 -------------------------------------------------------------------------------

    @Test
    void convertsTheAssignmentExample() throws Exception {
        var response = postJson("/epoch", "{\"date\": \"2026-06-15T10:00:00Z\"}");

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.headers().firstValue("Content-Type")).hasValue("application/json");
        assertThat(json(response).get("epoch").asLong()).isEqualTo(1781517600L);
    }

    @Test
    void acceptsTheNanosecondTimestampsNowTimeServiceSends() throws Exception {
        var response = postJson("/epoch", "{\"date\": \"2026-06-15T10:00:00.123456789Z\"}");

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(json(response).get("epoch").asLong()).isEqualTo(1781517600L);
    }

    // --- 400 -------------------------------------------------------------------------------

    @Test
    void rejectsBodyThatIsNotJson() throws Exception {
        assertProblem(postJson("/epoch", "not json"), 400, ApiExceptionHandler.BAD_BODY);
    }

    @Test
    void rejectsJsonOfTheWrongShape() throws Exception {
        assertProblem(postJson("/epoch", "[1, 2]"), 400, ApiExceptionHandler.BAD_BODY);
    }

    @Test
    void rejectsEmptyBody() throws Exception {
        assertProblem(postJson("/epoch", ""), 400, ApiExceptionHandler.BAD_BODY);
    }

    @Test
    void rejectsMissingDateField() throws Exception {
        assertProblem(postJson("/epoch", "{}"), 400, EpochConverter.MISSING);
    }

    @Test
    void rejectsDateWithoutOffset() throws Exception {
        assertProblem(
                postJson("/epoch", "{\"date\": \"2026-06-15T10:00:00\"}"),
                400,
                EpochConverter.NO_OFFSET);
    }

    @Test
    void rejectsUnparseableDate() throws Exception {
        assertProblem(
                postJson("/epoch", "{\"date\": \"yesterday\"}"),
                400,
                EpochConverter.NOT_A_DATE_TIME);
    }

    // --- 404 / 405 / 411 / 413 / 415 / 500 ---------------------------------------------------

    @Test
    void unknownPathIsNotFound() throws Exception {
        assertProblem(postJson("/nope", "{}"), 404, "no endpoint matches this path");
    }

    @Test
    void wrongMethodIsNotAllowedAndListsTheAllowedOne() throws Exception {
        var response = send(request("/epoch").GET());

        assertProblem(response, 405, "Method 'GET' is not supported.");
        assertThat(response.headers().firstValue("Allow")).hasValue("POST");
    }

    @Test
    void bodyWithoutContentLengthIsRejected() throws Exception {
        // A body of unknown length is sent chunked, without Content-Length.
        BodyPublisher chunked =
                BodyPublishers.ofInputStream(
                        () -> new ByteArrayInputStream("{\"date\": \"x\"}".getBytes()));
        var response =
                send(request("/epoch").header("Content-Type", "application/json").POST(chunked));

        assertProblem(response, 411, "Content-Length header is required");
    }

    @Test
    void oversizedBodyIsRejected() throws Exception {
        String big = "{\"date\": \"" + "x".repeat(2000) + "\"}";

        assertProblem(postJson("/epoch", big), 413, "request body exceeds 1024 bytes");
    }

    @Test
    void nonJsonContentTypeIsRejected() throws Exception {
        var response =
                send(
                        request("/epoch")
                                .header("Content-Type", "text/plain")
                                .POST(BodyPublishers.ofString("2026-06-15T10:00:00Z")));

        assertProblem(response, 415, "Content-Type 'text/plain' is not supported.");
    }

    @Test
    void unexpectedErrorIsAGeneric500AndLoggedWithStackTrace(CapturedOutput output)
            throws Exception {
        var response = send(request("/test/boom").GET());

        assertProblem(response, 500, "internal server error");
        assertThat(response.body()).doesNotContain("simulated failure");
        assertThat(output.getOut())
                .contains("\"level\":\"ERROR\"")
                .contains("\"stack_trace\":\"java.lang.IllegalStateException: simulated failure");
    }

    // --- request id, access log, probes ---------------------------------------------------------

    @Test
    void echoesASafeRequestIdAndLogsItWithTheRequest(CapturedOutput output) throws Exception {
        var response =
                send(
                        request("/epoch")
                                .header("Content-Type", "application/json")
                                .header("X-Request-ID", "trace-42")
                                .POST(
                                        BodyPublishers.ofString(
                                                "{\"date\": \"2026-06-15T10:00:00Z\"}")));

        assertThat(response.headers().firstValue("X-Request-ID")).hasValue("trace-42");
        assertThat(output.getOut()).contains("trace-42").contains("POST /epoch 200");
    }

    @Test
    void generatesARequestIdWhenAbsentOrUnsafe() throws Exception {
        var absent = postJson("/epoch", "{\"date\": \"2026-06-15T10:00:00Z\"}");
        var unsafe =
                send(
                        request("/epoch")
                                .header("Content-Type", "application/json")
                                .header("X-Request-ID", "bad\"id{}" + "x".repeat(100))
                                .POST(
                                        BodyPublishers.ofString(
                                                "{\"date\": \"2026-06-15T10:00:00Z\"}")));

        assertThat(absent.headers().firstValue("X-Request-ID")).get().asString().hasSize(36);
        assertThat(unsafe.headers().firstValue("X-Request-ID")).get().asString().hasSize(36);
    }

    @Test
    void livenessAndReadinessProbesAreServedOnTheAppPortAndNotLogged(CapturedOutput output)
            throws Exception {
        var live = send(request("/livez").GET());
        var ready = send(request("/readyz").GET());
        send(request("/control").GET()); // a non-probe request, which must be logged

        assertThat(live.statusCode()).isEqualTo(200);
        assertThat(ready.statusCode()).isEqualTo(200);
        assertThat(json(ready).get("status").asString()).isEqualTo("UP");
        assertThat(output.getOut())
                .contains("GET /control 404")
                .doesNotContain("GET /livez")
                .doesNotContain("GET /readyz");
    }

    // --- helpers -------------------------------------------------------------------------------

    private HttpRequest.Builder request(String path) {
        return HttpRequest.newBuilder(URI.create("http://localhost:" + port + path));
    }

    private HttpResponse<String> send(HttpRequest.Builder builder) throws Exception {
        return HTTP.send(builder.build(), BodyHandlers.ofString());
    }

    private HttpResponse<String> postJson(String path, String body) throws Exception {
        return send(
                request(path)
                        .header("Content-Type", "application/json")
                        .POST(BodyPublishers.ofString(body)));
    }

    private static JsonNode json(HttpResponse<String> response) {
        return JSON.readTree(response.body());
    }

    /** Asserts the RFC 9457 problem-details envelope every failure must use. */
    private static void assertProblem(HttpResponse<String> response, int status, String detail) {
        assertThat(response.statusCode()).isEqualTo(status);
        assertThat(response.headers().firstValue("Content-Type"))
                .hasValue("application/problem+json");
        JsonNode body = json(response);
        assertThat(body.get("status").asInt()).isEqualTo(status);
        assertThat(body.get("detail").asString()).isEqualTo(detail);
        assertThat(body.get("title").asString()).isNotBlank();
        assertThat(body.get("instance").asString()).isEqualTo(response.uri().getPath());
    }

    /** Test-only endpoint that fails unexpectedly, to exercise the 500 path. */
    @RestController
    static class FailingController {
        @GetMapping("/test/boom")
        String boom() {
            throw new IllegalStateException("simulated failure");
        }
    }
}
