#!/bin/sh
# SPDX-License-Identifier: Apache-2.0
# Build the app in a throwaway Docker container on a small Linux host.
# Usage: tools/docker-build/build.sh [options] OUT_DIR
#        tools/docker-build/build.sh --clean
set -eu

MEMORY_MB=2560
CPUS=3
CACHE_VOLUME=owui-client-build-cache
IMAGE=owui-client-build:local
CLEAN=0
OUT=""

usage() {
    cat <<'USAGE'
Usage: build.sh [options] OUT_DIR
       build.sh --clean [--image NAME] [--cache-volume NAME]

Builds tests, lint, debug APK, release APK and release AAB in a container and copies
APK/AAB, lint and test reports to OUT_DIR. Prints the sha256 of every output.

Options:
  --memory MB          container memory limit in MB (default 2560)
  --cpus N             container CPU limit (default 3)
  --cache-volume NAME  named volume for Gradle user home and Android SDK
                       (default owui-client-build-cache)
  --image NAME         image tag (default owui-client-build:local)
  --clean              remove the image and the cache volume, then exit
  -h, --help           show this help

Release signing (optional): export RELEASE_STORE_FILE (path to the keystore on this host),
RELEASE_STORE_PASSWORD, RELEASE_KEY_ALIAS and RELEASE_KEY_PASSWORD before running.
Without them the release APK/AAB are unsigned.

The build refuses to start (exit 3) unless available memory is at least the container
limit plus 1024 MB, so the host keeps at least 1 GB free.
USAGE
}

while [ $# -gt 0 ]; do
    case "$1" in
        --memory) [ $# -ge 2 ] || { usage >&2; exit 2; }; MEMORY_MB=$2; shift 2 ;;
        --cpus) [ $# -ge 2 ] || { usage >&2; exit 2; }; CPUS=$2; shift 2 ;;
        --cache-volume) [ $# -ge 2 ] || { usage >&2; exit 2; }; CACHE_VOLUME=$2; shift 2 ;;
        --image) [ $# -ge 2 ] || { usage >&2; exit 2; }; IMAGE=$2; shift 2 ;;
        --clean) CLEAN=1; shift ;;
        -h|--help) usage; exit 0 ;;
        -*) echo "unknown option: $1" >&2; usage >&2; exit 2 ;;
        *) [ -z "$OUT" ] || { echo "only one OUT_DIR allowed" >&2; exit 2; }; OUT=$1; shift ;;
    esac
done

case "$MEMORY_MB" in
    ''|*[!0-9]*) echo "--memory must be a number of MB" >&2; exit 2 ;;
esac

command -v docker > /dev/null 2>&1 || { echo "docker not found" >&2; exit 2; }

if [ "$CLEAN" -eq 1 ]; then
    echo "Removing image $IMAGE and volume $CACHE_VOLUME"
    docker image rm "$IMAGE" 2> /dev/null || echo "image $IMAGE not present"
    docker volume rm "$CACHE_VOLUME" 2> /dev/null || echo "volume $CACHE_VOLUME not present"
    exit 0
fi

[ -n "$OUT" ] || { usage >&2; exit 2; }

# --- memory guard -----------------------------------------------------------------------
free -m
AVAILABLE_MB=$(free -m | awk '/^Mem:/ { print $7 }')
NEEDED_MB=$((MEMORY_MB + 1024))
case "$AVAILABLE_MB" in
    ''|*[!0-9]*) echo "cannot read available memory from free -m; refusing to start" >&2; exit 3 ;;
esac
if [ "$AVAILABLE_MB" -lt "$NEEDED_MB" ]; then
    echo "REFUSING TO START: available memory ${AVAILABLE_MB} MB is below ${NEEDED_MB} MB" >&2
    echo "(container limit ${MEMORY_MB} MB + 1024 MB that must stay free for the host)." >&2
    echo "Free memory or use a smaller --memory value." >&2
    exit 3
fi
echo "Memory check passed: ${AVAILABLE_MB} MB available, ${NEEDED_MB} MB needed."

# --- paths and versions -----------------------------------------------------------------
SCRIPT_DIR=$(cd "$(dirname "$0")" && pwd)
REPO_DIR=$(cd "$SCRIPT_DIR/../.." && pwd)
PROPS="$REPO_DIR/gradle/wrapper/gradle-wrapper.properties"
GRADLE_VERSION=$(tr -d '\r' < "$PROPS" | sed -n 's/^distributionUrl=.*gradle-\([0-9][0-9.]*\)-bin\.zip$/\1/p')
GRADLE_SHA256=$(tr -d '\r' < "$PROPS" | sed -n 's/^distributionSha256Sum=\([0-9a-f]\{64\}\)$/\1/p')
if [ -z "$GRADLE_VERSION" ] || [ -z "$GRADLE_SHA256" ]; then
    echo "cannot read Gradle version/checksum from $PROPS" >&2
    exit 2
fi
echo "Gradle $GRADLE_VERSION (sha256 $GRADLE_SHA256)"

mkdir -p "$OUT"
OUT_DIR=$(cd "$OUT" && pwd)

# --- image ------------------------------------------------------------------------------
docker build \
    --build-arg GRADLE_VERSION="$GRADLE_VERSION" \
    --build-arg GRADLE_SHA256="$GRADLE_SHA256" \
    -t "$IMAGE" "$SCRIPT_DIR"

# --- optional signing (secrets go via environment, never via the command line) ----------
SIGN_MOUNT=""
if [ -n "${RELEASE_STORE_FILE:-}" ]; then
    [ -f "$RELEASE_STORE_FILE" ] || { echo "RELEASE_STORE_FILE not found" >&2; exit 2; }
    SIGN_MOUNT="$RELEASE_STORE_FILE"
fi

set -- docker run --rm \
    --memory="${MEMORY_MB}m" --memory-swap="${MEMORY_MB}m" --cpus="$CPUS" \
    -v "$REPO_DIR:/src:ro" \
    -v "$CACHE_VOLUME:/cache" \
    -v "$OUT_DIR:/out" \
    -e HOST_UID="$(id -u)" -e HOST_GID="$(id -g)"
if [ -n "$SIGN_MOUNT" ]; then
    set -- "$@" -v "$SIGN_MOUNT:/signing/release.keystore:ro" \
        -e RELEASE_STORE_FILE=/signing/release.keystore \
        -e RELEASE_STORE_PASSWORD -e RELEASE_KEY_ALIAS -e RELEASE_KEY_PASSWORD
fi
set -- "$@" "$IMAGE"

status=0
"$@" || status=$?
if [ "$status" -ne 0 ]; then
    echo "Build failed (exit $status). Reports (if any) are in $OUT_DIR/reports" >&2
    exit "$status"
fi
echo "Done. Outputs in $OUT_DIR"
