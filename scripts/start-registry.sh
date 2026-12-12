#!/usr/bin/env bash
# Starts a throwaway image registry on localhost: the target of the simulated publishing.
# Images pushed to it are real pushes; they disappear with the container.
#
# Usage: scripts/start-registry.sh [port]   (default 5001; 5000 is often taken by macOS AirPlay)
# Env:   DOCKER  container CLI (default: docker)
set -euo pipefail

REGISTRY_IMAGE=registry:2@sha256:a3d8aaa63ed8681a604f1dea0aa03f100d5895b6a58ace528858a7b332415373
port=${1:-5001}
docker=${DOCKER:-docker}

$docker rm -f local-registry > /dev/null 2>&1 || true # a leftover from an earlier run
$docker run -d --name local-registry -p "127.0.0.1:$port:5000" "$REGISTRY_IMAGE" > /dev/null
curl -sf --retry 30 --retry-delay 1 --retry-connrefused "http://localhost:$port/v2/" > /dev/null
echo "registry ready at localhost:$port (stop with: $docker rm -f local-registry)"
