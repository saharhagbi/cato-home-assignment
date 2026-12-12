#!/usr/bin/env bash
# Scans the images <service>:<tag> for HIGH/CRITICAL vulnerabilities that have a fix available.
# Report only: findings never fail the run (a new CVE in a base image must not block unrelated
# changes), but a scanner error does. Trivy runs as a digest-pinned container, nothing to install.
#
# Usage: scripts/scan-images.sh <tag> <service>...
# Env:   DOCKER  container CLI (default: docker)
set -euo pipefail

TRIVY=aquasec/trivy:0.77.0@sha256:6c905f47039ccead7e05e9c452b9a880e02d5a410d7eb6b70fa71fd9f7f54a36
tag=$1
shift
docker=${DOCKER:-docker}

for service in "$@"; do
    echo "==> scanning $service:$tag"
    # label=disable: lets the scanner reach the socket under SELinux (Podman's VM); no-op elsewhere.
    $docker run --rm --security-opt label=disable -v /var/run/docker.sock:/var/run/docker.sock "$TRIVY" \
        image --quiet --severity HIGH,CRITICAL --ignore-unfixed --exit-code 0 "$service:$tag"
done
