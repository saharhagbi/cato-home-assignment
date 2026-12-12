#!/usr/bin/env bash
# Builds the Docker image <service>:<tag> of each given service from the shared Dockerfile.
#
# Usage: scripts/build-images.sh <tag> <service>...
# Env:   DOCKER   container CLI (default: docker; Podman works too)
#        REVISION commit recorded in the image label (default: current HEAD)
set -euo pipefail

tag=$1
shift
docker=${DOCKER:-docker}
cd "$(git rev-parse --show-toplevel)"
revision=${REVISION:-$(git rev-parse --short HEAD)}

for service in "$@"; do
    echo "==> building $service:$tag (revision $revision)"
    $docker build -f Dockerfile --build-arg REVISION="$revision" -t "$service:$tag" "services/$service"
done
