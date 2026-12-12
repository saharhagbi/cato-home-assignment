#!/usr/bin/env bash
# Which services does a change touch?
#
# Usage: scripts/affected.sh <base> [<head>]   (head defaults to HEAD)
# Prints, in GitHub Actions output format (append to $GITHUB_OUTPUT):
#   services=epoch-service   space-separated services to unit-test, scan and publish (may be empty)
#   integration=true         whether the images must be built and tested together
#
# Rules, per changed file:
#   services/<name>/...   -> that service
#   integration-tests/... -> integration tests only
#   docs/..., *.md        -> nothing
#   anything else         -> every service (shared build files: Dockerfile, Makefile,
#                            compose, Gradle wrapper, scripts/, the workflow itself)
# No usable base (first push, force-push, unknown ref) -> every service, to be safe.
set -euo pipefail

base=${1:-}
head=${2:-HEAD}
cd "$(git rev-parse --show-toplevel)"

everything=false
integration=false
services=()

# An all-zero SHA is what GitHub sends as "before" for the first push of a branch.
if [[ -z $base || $base =~ ^0+$ ]] || ! merge_base=$(git merge-base "$base" "$head" 2>/dev/null); then
    echo "no usable base '$base': treating every service as affected" >&2
    everything=true
else
    # --no-renames: a moved file counts at both its old and new path.
    changed=$(git diff --name-only --no-renames "$merge_base" "$head")
    echo "changed files since ${merge_base:0:7}:" >&2
    echo "${changed:-(none)}" | sed 's/^/  /' >&2
    while IFS= read -r file; do
        case $file in
            "") ;;
            services/*) services+=("$(cut -d/ -f2 <<<"$file")") ;;
            integration-tests/*) integration=true ;;
            docs/* | *.md) ;;
            *) everything=true ;;
        esac
    done <<<"$changed"
fi

if $everything; then
    services=(services/*/)
    services=("${services[@]#services/}")
    services=("${services[@]%/}")
fi

# Unique names of services that still exist (a deleted service has nothing to build).
affected=""
for s in $(printf '%s\n' ${services[@]+"${services[@]}"} | sort -u); do
    [[ -d services/$s ]] && affected+="$s "
done
affected=${affected% }

# Any service change can break the communication between them.
[[ -n $affected ]] && integration=true

echo "services=$affected"
echo "integration=$integration"
