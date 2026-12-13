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

**What.** A GitHub bot that opens a pull request when a dependency has a new version or a
known vulnerability. It covers Gradle libraries, Docker base images and GitHub Actions.

**Why.** A security fix helps only once it is applied. The image scan shows known CVEs;
Dependabot opens the upgrade, and the CI pipeline tests it before merge. It also keeps the
SHA-pinned actions up to date.

**How.** Add `.github/dependabot.yml` with one entry per ecosystem: `gradle` for each of the
three Gradle builds, `docker` and `github-actions` for `/`. Run it weekly and group minor and
patch updates. Pin the Dockerfile's base images by digest so Dependabot can update them.
Dependabot does not read the image names in `scripts/`; update those by hand.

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
