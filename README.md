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

now-time-service reads epoch-service's address from `EPOCH_BASEURL` (`http://localhost:8081`
by default, `http://epoch-service:8081` in compose). When epoch-service fails or does not
answer within 5 seconds, it answers that request with a 500 and keeps running.

## Docs

| Doc | Covers |
|---|---|
| [epoch-service](services/epoch-service/README.md) | API, errors, configuration, logging, tests, known limitations |
| [now-time-service](services/now-time-service/README.md) | the given service: endpoint and how it calls epoch-service |
| [CI pipeline](.github/workflows/README.md) | jobs, affected services, integration tests, publishing, running it locally |
| [Production readiness](docs/production-readiness.md) | what a production system would also need |

## Repository structure

```
.
├── services/
│   ├── epoch-service/          # Service A: the epoch REST service (Java 21, Spring Boot 4.1)
│   └── now-time-service/       # Service B: copied from the assignment's repository
├── integration-tests/          # Testcontainers tests of both images running together
├── scripts/                    # shell scripts used by the Makefile and CI
├── .github/workflows/ci.yml    # the CI pipeline
├── docs/production-readiness.md
├── Dockerfile                  # one multi-stage Dockerfile for both services
├── docker-compose.yml          # local environment: both services, wired together
├── Makefile                    # single entry point for every task (`make help`)
└── gradlew, gradle/            # one Gradle wrapper (9.6.1) for all three Gradle builds
```

Each service and `integration-tests/` is an independent Gradle build, run through the shared
wrapper: `./gradlew -p services/epoch-service test`. This lets CI test and publish one service
without touching the other.

## Local setup and run

| To | You need |
|---|---|
| Run both services (`make up`) | Docker 23+ with Compose v2 (or Podman), `make`, `curl`. Docker 23+ builds with BuildKit, which the Dockerfile needs |
| Run unit tests (`make test`) | Any JDK 17 or newer. Gradle and, if missing, JDK 21 are downloaded automatically |
| Run integration tests (`make integration-test`) | Both of the above |

Supported: macOS and Linux. **Windows is not supported.**

```bash
make up        # build both images, start them, wait until GET /now answers
curl http://localhost:8080/now
# {"message":"now is 1797107093"}
make logs      # follow both services' logs
make down      # stop and remove everything
```

Ports are bound to `127.0.0.1` and can be changed: `NOW_PORT=9080 EPOCH_PORT=9081 make up`.

```bash
make test                # unit tests of both services
make integration-test    # build both images, then test them running together
make fmt-check           # formatting (Spotless); `make fmt` fixes it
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
