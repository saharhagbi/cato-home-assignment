#!/usr/bin/env bash
# Publishes each image <service>:<tag> to the registry as <tag> and latest, then reads the tags
# back from the registry to prove the push. Meant for the plain-HTTP registry started by
# scripts/start-registry.sh (simulated publishing).
#
# Usage: scripts/publish-images.sh <registry> <tag> <service>...
# Env:   DOCKER  container CLI (default: docker)
# Stdout: one "published <image>: <tags>" line per service (push progress goes to stderr).
set -euo pipefail

registry=$1
tag=$2
shift 2
docker=${DOCKER:-docker}

# Docker treats a localhost registry as plain HTTP by default; Podman has to be told.
# (`--version` cannot tell them apart: Podman called as `docker` prints "docker version".)
push_flags=()
[[ $($docker version 2> /dev/null) == *Podman* ]] && push_flags=(--tls-verify=false)

for service in "$@"; do
    for t in "$tag" latest; do
        $docker tag "$service:$tag" "$registry/$service:$t"
        $docker push ${push_flags[@]+"${push_flags[@]}"} "$registry/$service:$t" >&2
    done
    tags=$(curl -sf "http://$registry/v2/$service/tags/list")
    if [[ $tags != *"\"$tag\""* || $tags != *'"latest"'* ]]; then
        echo "registry does not list $tag and latest for $service: $tags" >&2
        exit 1
    fi
    echo "published $registry/$service: $tags"
done
