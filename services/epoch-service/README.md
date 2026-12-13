# epoch-service

Converts an ISO-8601 date-time into Unix epoch seconds. Java 21, Spring Boot 4.1.

```bash
curl -X POST http://localhost:8081/epoch \
     -H 'Content-Type: application/json' -d '{"date": "2026-06-15T10:00:00Z"}'
# {"epoch":1781517600}
```

Run it alone, without Docker: `./gradlew -p services/epoch-service bootRun` (from the repository root).

## API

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

## Configuration

[`application.yml`](src/main/resources/application.yml), every key overridable by an
environment variable:

| Property | Environment variable | Default | Meaning |
|---|---|---|---|
| `server.port` | `SERVER_PORT` | `8081` | listening port |
| `epoch.endpoint-path` | `EPOCH_ENDPOINT_PATH` | `/epoch` | path of the conversion endpoint |
| `epoch.max-request-bytes` | `EPOCH_MAX_REQUEST_BYTES` | `1024` | largest accepted body (413 above) |

> now-time-service always calls `/epoch`. Changing `EPOCH_ENDPOINT_PATH` breaks it unless a
> proxy in between rewrites the path.

The service logs its effective path and limit at startup.

## Logging

One JSON line per event on stdout (Elastic Common Schema), ready for any log pipeline:

- one access line per request: method, path, status, duration (the `/livez` and `/readyz` probes are not logged)
- every line of a request carries the same `requestId`. It is taken from the caller's
  `X-Request-ID` header when that is a short safe token, otherwise generated, and is echoed
  back in the `X-Request-ID` response header, so a client can quote it in a bug report
- rejected requests at WARN with the reason; server errors at ERROR with the stack trace

## Tests

```bash
./gradlew -p services/epoch-service check   # from the repository root; `make test` runs it too
```

The unit tests cover the date conversion with each valid and invalid form, and every status
code of the table above against the real embedded server, plus the request ID, logging,
health probes and the configurable path and size limit. The build fails below 80% line
coverage.

## Known limitations

- **now-time-service always calls `/epoch`.** Changing the endpoint path breaks it; see
  [Configuration](#configuration).
- **Malformed URLs get Tomcat's plain 400.** A request line Tomcat cannot parse (e.g. `%zz`)
  is rejected before Spring sees it, so the response is not problem-details JSON.
- **Configuration values are not checked for meaning.** For example, an empty
  `EPOCH_ENDPOINT_PATH` would serve at `/`. Spring already rejects missing or wrongly typed
  values at startup.
