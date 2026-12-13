# Epoch & now-time services: monorepo

Two Spring Boot services, one repository, one command to run them, and a CI pipeline that
tests, scans and publishes only what a change affects.

```
                 GET /now                         POST /epoch {"date": "..."}
  client ───────────────────► now-time-service ─────────────────────────────► epoch-service
         ◄─────────────────── :8080              ◄───────────────────────────── :8081
     {"message":"now is 1781517600"}                     {"epoch": 1781517600}
```

- **epoch-service** (new): converts an ISO-8601 date-time into Unix epoch seconds.
- **now-time-service** (given): takes the current time, asks epoch-service to convert it,
  and answers `now is <epoch>`.

## Repository structure

```
.
├── services/
│   ├── epoch-service/          # Service A: the epoch REST service (Java 21, Spring Boot 4.1)
│   └── now-time-service/       # Service B: copied from the assignment's repository
├── integration-tests/          # Testcontainers tests of both images running together
├── scripts/                    # reusable shell scripts used by the Makefile and CI
│   ├── affected.sh             #   which services did a change touch?
│   ├── build-images.sh         #   docker build <service>:<tag>
│   ├── scan-images.sh          #   vulnerability scan (Trivy), report only
│   ├── start-registry.sh       #   throwaway local registry for simulated publishing
│   └── publish-images.sh       #   push :<tag> and :latest, verify by reading them back
├── .github/workflows/ci.yml    # the CI pipeline
├── docs/production-readiness.md
├── Dockerfile                  # one multi-stage Dockerfile for both services
├── docker-compose.yml          # local environment: both services, wired together
├── Makefile                    # single entry point for every task (`make help`)
└── gradlew, gradle/            # one Gradle wrapper (9.6.1) for all three Gradle builds
```

Each service and `integration-tests/` is an independent Gradle build with its own
`settings.gradle`, run through the shared wrapper: `./gradlew -p services/epoch-service test`.
Independence is what lets CI test and publish one service without touching the other.

## Prerequisites

| To | You need |
|---|---|
| Run both services (`make up`) | Docker 23+ with Compose v2 (or Podman, see [Troubleshooting](#troubleshooting)), `make`, `curl`. Docker 23+ builds with BuildKit, which the Dockerfile needs |
| Run unit tests (`make test`) | Any JDK 17 or newer. Gradle and, if missing, JDK 21 are downloaded automatically |
| Run integration tests (`make integration-test`) | Both of the above |

Supported: macOS and Linux. **Windows is not supported.** Nothing else is installed: images are built
inside containers.

## Run it

```bash
make up        # build both images, start them, wait until GET /now answers
```

```bash
curl http://localhost:8080/now
# {"message":"now is 1797107093"}

curl -X POST http://localhost:8081/epoch \
     -H 'Content-Type: application/json' -d '{"date": "2026-06-15T10:00:00Z"}'
# {"epoch":1781517600}
```

```bash
make logs      # follow both services' logs
make down      # stop and remove everything
```

Ports are bound to `127.0.0.1` and can be changed: `NOW_PORT=9080 EPOCH_PORT=9081 make up`.

**Without Docker**, in two terminals (now-time-service finds epoch-service on `localhost:8081`
by default):

```bash
./gradlew -p services/epoch-service bootRun
./gradlew -p services/now-time-service bootRun
```

## epoch-service

### API

`POST /epoch`, `Content-Type: application/json`, body `{"date": "<ISO-8601 date-time>"}`.

- The date must carry a UTC offset: `Z` or e.g. `+02:00`. A date-time without one is ambiguous
  and rejected rather than guessed.
- Fractions of a second are dropped toward the earlier second, so `1969-12-31T23:59:59.5Z` is `-1`.
- Errors are [RFC 9457](https://www.rfc-editor.org/rfc/rfc9457) problem details
  (`application/problem+json`) with one specific message per case:

| Status | When | `detail` |
|---|---|---|
| 200 | valid request | `{"epoch": <seconds>}` |
| 400 | body missing, not JSON, or the wrong shape | request body must be a JSON object with a string field 'date' |
| 400 | `date` missing or null | field 'date' is required |
| 400 | date-time without an offset | field 'date' has no UTC offset; use 'Z' or an offset such as '+02:00' |
| 400 | anything else that is not a date-time | field 'date' must be an ISO-8601 date-time with a UTC offset, e.g. 2026-06-15T10:00:00Z |
| 404 | unknown path | no endpoint matches this path |
| 405 | method other than POST, e.g. GET (with an `Allow: POST` header) | Method 'GET' is not supported. |
| 411 | chunked body without `Content-Length` | Content-Length header is required |
| 413 | body above the size limit | request body exceeds 1024 bytes |
| 415 | `Content-Type` is not JSON, e.g. text/plain | Content-Type 'text/plain' is not supported. |
| 500 | unexpected error (stack trace in the log only) | internal server error |

Health probes on the application port: `GET /livez` (process alive) and `GET /readyz`
(ready for traffic; `503` while starting or shutting down).

### Configuration

[`application.yml`](services/epoch-service/src/main/resources/application.yml), every key
overridable by an environment variable:

| Property | Environment variable | Default | Meaning |
|---|---|---|---|
| `server.port` | `SERVER_PORT` | `8081` | listening port |
| `epoch.endpoint-path` | `EPOCH_ENDPOINT_PATH` | `/epoch` | path of the conversion endpoint |
| `epoch.max-request-bytes` | `EPOCH_MAX_REQUEST_BYTES` | `1024` | largest accepted body (413 above) |

> now-time-service always calls `/epoch`. Changing `EPOCH_ENDPOINT_PATH` breaks it unless a
> proxy in between rewrites the path.

The service logs its effective path and limit at startup.

### Logging

One JSON line per event on stdout (Elastic Common Schema), ready for any log pipeline:

- one access line per request: method, path, status, duration (the `/livez` and `/readyz` probes are not logged)
- every line of a request carries the same `requestId`. It is taken from the caller's
  `X-Request-ID` header when that is a short safe token, otherwise generated, and is echoed
  back in the `X-Request-ID` response header, so a client can quote it in a bug report
- rejected requests at WARN with the reason; server errors at ERROR with the stack trace

## now-time-service

Given code, documented in its own [README](services/now-time-service/README.md). It reads
the epoch-service address from `EPOCH_BASEURL` (`http://localhost:8081` by default; in
compose and in the integration tests it is `http://epoch-service:8081`). When epoch-service
fails or does not answer within 5 seconds, it answers that request with a 500 and keeps
running; the next request succeeds as soon as epoch-service is back.

## Tests

```bash
make test                # unit tests of both services (epoch-service: + 80% line-coverage gate)
make integration-test    # build both images, then test them running together
make fmt-check           # formatting (Spotless, google-java-format AOSP); `make fmt` fixes it
```

**Unit tests.** epoch-service tests the date conversion with each valid and invalid form, and
every status code of the table above against the real embedded server, plus the request ID,
logging, health probes and the configurable path and size limit. The build fails below 80%
line coverage. now-time-service keeps its original test.

**Integration tests** ([`ServicesIntegrationTest`](integration-tests/src/test/java/com/example/integration/ServicesIntegrationTest.java)).
Testcontainers starts the real images of both services on a private network, wired as in
`docker-compose.yml`, and calls them over HTTP from outside, as a client would:

1. `GET /now` returns the current epoch, so now-time-service reached epoch-service and
   epoch-service parsed now-time-service's real timestamp.
2. The assignment's example converts to `1781517600` inside the container.
3. An invalid date returns a 400 problem response.
4. With epoch-service paused, now-time-service answers 500 and stays up; once it is unpaused,
   `/now` works again.

The tests only use the locally built service images and never pull them from a registry.

## CI pipeline

[`.github/workflows/ci.yml`](.github/workflows/ci.yml) runs on every pull request and every
push to `main`:

```
detect ──┐
format ──┴─► services (one job)
              1. build epoch-service and now-time-service images, once
              2. unit tests + coverage gate          (affected services)
              3. integration tests                   (on the images from step 1)
              4. `make up` smoke test                (same images)
              5. vulnerability scan, report only     (affected images)
              6. publish :<run number> and :latest   (affected images, main only)
              7. run summary
```

| Job (name shown on GitHub) | Does |
|---|---|
| `detect` (Detect affected services) | `scripts/affected.sh` lists the services the change touches |
| `format` (Format check) | formatting check of all code, plus validation that the Gradle wrapper jar is genuine |
| `services` (Build, test, scan and publish) | everything above, skipped when no service and no integration test changed |

**Affected services.** Per changed file:

| Changed | Affected |
|---|---|
| `services/<name>/...` | that service |
| `integration-tests/...` | no service; the integration tests still run |
| `docs/...`, other `*.md` files | nothing (the services job is skipped) |
| anything else: `Dockerfile`, `Makefile`, compose, wrapper, `scripts/`, the workflow | every service |
| no usable base commit (first push, force-push) | every service |

**Tags and publishing.** Images are tagged with the GitHub run number (`epoch-service:42`)
and `latest`, and carry the commit in the `org.opencontainers.image.revision` label.
Publishing is simulated: on `main`, the images are really pushed, to a registry started
inside the job, and the tags are read back from it to prove the push. The run summary lists
them.

**Run the pipeline locally.** Every CI step is a Makefile target:

```bash
make ci                          # format check, unit tests, build, integration tests, scan
make affected                    # what CI would test and publish for your commits vs origin/main
make build && make registry && make publish   # the simulated publishing, to a local registry
```

## Assumptions and design decisions

**Assumption: now-time-service is given code.** I did not change what it does. It still sends
the time with fractions of a second, and still answers a plain 500 when epoch-service fails.
It was first copied as-is (commit `66655f9`), so every later change to it is easy to see.

**Decision: upgrade now-time-service to Spring Boot 4.1.** Its old version, 3.5, lost free
support on 30 June 2026. I changed only what the upgrade needs: versions, one renamed
dependency (`spring-boot-starter-web` is now `spring-boot-starter-webmvc`) and one line of code
(`bufferContent(...)`, so the request still has a `Content-Length`). Commit `5bee45c` only
formats the code. One side effect: a broken reply like `{"epoch": null}` now gives a 500
instead of `now is 0`.

**epoch-service uses Java and Spring Boot.** It is the same stack as now-time-service, so both
share one Dockerfile and one set of tools. Spring does most of the work: health checks, JSON
logs, graceful shutdown and error responses are mostly configuration.

**Strict input.** A date without a time zone offset gets a 400. Guessing UTC could give a
wrong answer, and a clear error is better. The body limit (1 KB) is checked before the body is
read. A body with no `Content-Length` gets a 411, because its size can't be checked first.

**One Dockerfile, locked-down containers.** The final image has only a Java runtime and the
app, and runs as a normal user, not root. Compose adds a read-only file system, no extra
permissions, a restart policy, and ports open only on localhost.

**Integration tests with Testcontainers.** The test starts the containers itself. It needs
only Docker and a JDK, so it runs the same on macOS, Linux and CI. The clock check allows 5 minutes,
because on macOS the containers' clock can fall behind after the laptop sleeps. A broken
`/now` is wrong by years, so the check still catches it.

**One CI job builds every image once.** The question: the integration test needs both images,
even when only one service changed. Where does the other image come from? Our registry is
thrown away after each run, so there is nothing to pull. Both images must be built every run.
The options were:

- one job per service, each also building the other service: an image can be built twice;
- one job that builds both images once and runs every step on them.

We chose the second: no image is built twice, and the tests check the exact image that gets
published. The cost: the services run one after the other, not in parallel.
**In a real production system** we would build only the changed service, and pull the other
one's latest image (e.g. `<registry>/now-time-service:latest`) from the registry.

**The vulnerability scan only reports.** A new security issue in a base image should be seen,
but should not block unrelated changes. Today (2026-12-13) it finds four HIGH issues, all in
the base image, and the fix will come with its next release.

**Supply chain.** GitHub Actions are pinned to exact commits and the tool images to exact
digests. The CI token can only read. The Gradle wrapper is checked on every run.

What a production system would also need is in
[docs/production-readiness.md](docs/production-readiness.md).

## Known limitations

- **now-time-service always calls `/epoch`.** Changing epoch-service's endpoint path breaks
  it; see [Configuration](#configuration).
- **Malformed URLs get Tomcat's plain 400.** A request line Tomcat cannot parse (e.g. `%zz`)
  is rejected before Spring sees it, so the response is not problem-details JSON.
- **Configuration values are not checked for meaning.** For example, an empty
  `EPOCH_ENDPOINT_PATH` would serve at `/`. Spring already rejects missing or wrongly typed
  values at startup.

## Troubleshooting

- **Port already in use.** Choose other host ports: `NOW_PORT=9080 EPOCH_PORT=9081 make up`.
- **Podman.** It works as a drop-in `docker` (directly or through a `docker` symlink);
  `make publish` detects it and pushes to the local registry without TLS.
  - If `docker compose` is not available, use `COMPOSE=podman-compose make up`.
  - Testcontainers needs a Docker-compatible socket. On macOS, `podman machine` provides one
    at `/var/run/docker.sock` when its helper is installed (Podman Desktop does this). If that
    file is missing, run
    `export DOCKER_HOST=unix://$(podman machine inspect --format '{{.ConnectionInfo.PodmanSocket.Path}}')`.
  - With rootless Podman on Linux, run `systemctl --user start podman.socket` and
    `export DOCKER_HOST=unix://$XDG_RUNTIME_DIR/podman/podman.sock`.
  - If the integration tests fail to start Ryuk (Testcontainers' cleanup container), run
    `export TESTCONTAINERS_RYUK_DISABLED=true`.
- **First build is slow.** Gradle and Docker download dependencies once; later builds use
  the cache.
- **CI fails with `429 Too Many Requests`.** Maven Central rate-limits GitHub runners now and
  then. Nothing is wrong with the change: re-run the failed jobs.
