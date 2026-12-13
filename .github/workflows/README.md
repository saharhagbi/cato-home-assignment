# CI pipeline

[`ci.yml`](ci.yml) runs on every pull request and every push to `main`:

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
| `detect` (Detect affected services) | [`scripts/affected.sh`](../../scripts/affected.sh) lists the services the change touches |
| `format` (Format check) | formatting check of all code, plus validation that the Gradle wrapper jar is genuine |
| `services` (Build, test, scan and publish) | everything above, skipped when no service and no integration test changed |

## Affected services

Per changed file:

| Changed | Affected |
|---|---|
| `services/<name>/...` | that service |
| `integration-tests/...` | no service; the integration tests still run |
| `docs/...`, other `*.md` files | nothing (the services job is skipped) |
| anything else: `Dockerfile`, `Makefile`, compose, wrapper, `scripts/`, the workflow | every service |
| no usable base commit (first push, force-push) | every service |

## Integration tests

[`ServicesIntegrationTest`](../../integration-tests/src/test/java/com/example/integration/ServicesIntegrationTest.java):
Testcontainers starts the real images of both services on a private network, wired as in
`docker-compose.yml`, and calls them over HTTP from outside, as a client would:

1. `GET /now` returns the current epoch, so now-time-service reached epoch-service and
   epoch-service parsed now-time-service's real timestamp.
2. The assignment's example converts to `1781517600` inside the container.
3. An invalid date returns a 400 problem response.
4. With epoch-service paused, now-time-service answers 500 and stays up; once it is unpaused,
   `/now` works again.

The tests only use the locally built service images and never pull them from a registry.

## Tags and publishing

Images are tagged with the GitHub run number (`epoch-service:42`) and `latest`, and carry the
commit in the `org.opencontainers.image.revision` label. Publishing is simulated: on `main`,
the images are really pushed, to a registry started inside the job, and the tags are read
back from it to prove the push. The run summary lists them.

## Run the pipeline locally

Every CI step is a Makefile target:

```bash
make ci                          # format check, unit tests, build, integration tests, scan
make affected                    # what CI would test and publish for your commits vs origin/main
make integration-test            # build both images, then test them running together
make build && make registry && make publish   # the simulated publishing, to a local registry
```
