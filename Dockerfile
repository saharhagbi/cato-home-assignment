# One Dockerfile for every Java service in this repo.
# Build context = the service directory, e.g.:
#   docker build -f Dockerfile -t epoch-service:local services/epoch-service

# ---- Build stage: compile and package the Spring Boot jar ----
FROM gradle:9.6.1-jdk21 AS build
WORKDIR /src

COPY build.gradle settings.gradle ./
COPY src ./src
# Tests run in CI and `make test`, not here; the image build only packages.
# The cache mount keeps downloaded dependencies between builds (BuildKit and Podman).
# *-SNAPSHOT.jar matches the executable boot jar, not the "-plain" one.
RUN --mount=type=cache,target=/root/.gradle \
    gradle --no-daemon --quiet bootJar && cp build/libs/*-SNAPSHOT.jar /src/app.jar

# ---- Runtime stage: JRE only, non-root ----
FROM eclipse-temurin:21-jre
ARG REVISION=unknown
LABEL org.opencontainers.image.revision=$REVISION

WORKDIR /app
COPY --from=build /src/app.jar app.jar

# Unprivileged numeric user: needs no entry in /etc/passwd and cannot be root.
USER 10001

# Size the heap from the container's memory limit, and exit on out-of-memory so the
# restart policy replaces the process instead of leaving it half-broken.
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=75 -XX:+ExitOnOutOfMemoryError"

# Exec form: java is PID 1 and receives SIGTERM directly, so graceful shutdown works.
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
