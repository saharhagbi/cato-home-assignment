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

# Trivy scans a saved copy of the image, not the Docker socket: the socket's path differs
# between Docker, rootless Docker and Podman, and giving a container the socket gives it root.
dir=$(mktemp -d)
trap 'rm -rf "$dir"' EXIT

for service in "$@"; do
    echo "==> scanning $service:$tag"
    $docker save -o "$dir/image.tar" "$service:$tag"
    # label=disable: lets the scanner read the mounted file under SELinux; no-op elsewhere.
    $docker run --rm --security-opt label=disable -v "$dir:/in:ro" "$TRIVY" \
        image --quiet --severity HIGH,CRITICAL --ignore-unfixed --exit-code 0 --input /in/image.tar
    rm "$dir/image.tar"
done
