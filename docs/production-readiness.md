# Production readiness

This repository is production-shaped but sized for an assignment. A production system would
also need the three items below. Each is a few lines of configuration or code, and they were
left out on purpose to keep this version small.

## Rate limiting

**What.** A limit on how many requests one client may make in a time window. Above the limit,
requests are rejected with `429 Too Many Requests` and a `Retry-After` header.

**Why.** epoch-service does cheap work, but every request still costs a thread, a parse and
a log line. Without a limit, one misbehaving or malicious client, or a traffic spike fanned out
by many now-time-service instances, can use up the service's capacity and slow it down for every
other caller. The limit also bounds log volume and cost during an incident.

**How.** Usually at the edge, in the API gateway or ingress layer (for example an Envoy or
Gateway API rate-limit policy), so the limit holds across all replicas and rejected requests
never reach the JVM. Inside the service, a token-bucket filter
(e.g. Bucket4j) can serve as a second line of defence.

## Dependabot

**What.** GitHub's bot that opens pull requests when a dependency has a new version or a
published vulnerability: Gradle libraries and plugins, Docker base images, and the GitHub
Actions used by CI.

**Why.** Security fixes only help once they are applied. The CI image scan already reports
known CVEs; Dependabot turns new versions into ready-to-merge upgrade pull requests, and the
existing pipeline (tests, integration tests, scan) proves each upgrade before it is merged.
It also keeps the SHA-pinned actions current, which pinning otherwise freezes.

**How.** A `.github/dependabot.yml` with one entry per ecosystem and directory:
`gradle` for `services/epoch-service`, `services/now-time-service` and `integration-tests`;
`docker` for `/` (the Dockerfile); `github-actions` for `/`. Run weekly, and group minor and
patch updates so the pull requests stay reviewable. Dependabot proposes a base-image update
only when the reference changes, so the Dockerfile's base images should be pinned by digest
(`eclipse-temurin:21-jre@sha256:...`); the image references inside `scripts/` are outside its
reach and need a manual update or a Renovate regex rule.

## Metrics endpoint

**What.** An HTTP endpoint, usually `/actuator/prometheus`, that exposes counters and
histograms in Prometheus format: request rate, error rate and latency per endpoint and status
code, plus JVM memory, garbage collection, threads and the Tomcat thread pool (the last with
`server.tomcat.mbeanregistry.enabled=true`).

**Why.** Logs explain a single request; metrics show the trend. Alerting on
"5xx rate above 1%" or "p99 latency above 200 ms", dashboards, capacity planning and
autoscaling all need metrics. The health probes only say whether the service is up, not
whether it is healthy.

**How.** Add the `micrometer-registry-prometheus` dependency and expose the endpoint
(`management.endpoints.web.exposure.include: health,prometheus`). Spring Boot then records
HTTP server metrics automatically, tagged with the URI pattern and status. Serve it on a
separate management port (`management.server.port`) so it is reachable by Prometheus inside
the cluster but not from the internet.
