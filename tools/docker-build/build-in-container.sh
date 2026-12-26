#!/bin/sh
# SPDX-License-Identifier: Apache-2.0
# Runs inside the build container (started by build.sh). Expects:
#   /src   repository, mounted read-only
#   /cache named volume (Gradle user home and Android SDK, kept between runs)
#   /out   output directory on the host
set -eu

# Memory (v15: the container OOM killer hit the Gradle daemon while a test worker ran):
# the build runs as separate Gradle calls, each in a fresh single-use daemon sized for its step,
# so the large compile heap and a test worker never share the container. The Gradle client stays
# small (GRADLE_OPTS); org.gradle.jvmargs sizes the daemon. Metaspace 768m for compile + lint
# (512m warned in v6-v9), workers 1, one test JVM at a time.
GRADLE_CLIENT_OPTS="-Xmx128m -Dfile.encoding=UTF-8"

# Android SDK lives on the cache volume so that components AGP installs later persist.
# The cache is re-seeded whenever the image brings a different set of SDK packages
# (platforms, build-tools, cmdline-tools, ndk, cmake), so a rebuilt image is never silently ignored
# and AGP never downloads an NDK or CMake by itself.
sdk_fingerprint() {
    (cd "$1" 2> /dev/null && ls -d platforms/* build-tools/* cmdline-tools/* ndk/* cmake/* 2> /dev/null | sort)
}
image_sdk=$(sdk_fingerprint /opt/android-sdk)
seeded_sdk=$(cat /cache/android-sdk.seeded 2> /dev/null || true)
if [ ! -d /cache/android-sdk/platforms ] || [ "$image_sdk" != "$seeded_sdk" ]; then
    echo "Seeding Android SDK into the cache volume"
    mkdir -p /cache
    rm -rf /cache/android-sdk
    cp -a /opt/android-sdk /cache/android-sdk
    printf '%s\n' "$image_sdk" > /cache/android-sdk.seeded
fi
mkdir -p /cache/gradle
export ANDROID_HOME=/cache/android-sdk
export ANDROID_SDK_ROOT=/cache/android-sdk
export GRADLE_USER_HOME=/cache/gradle
# Debug signing key on the cache volume: the Android debug key is created once and reused, so a new
# debug APK installs over the previous one (before, every container made a new key).
mkdir -p /cache/android-user
export ANDROID_USER_HOME=/cache/android-user
export GRADLE_OPTS="$GRADLE_CLIENT_OPTS"

# Work on a private copy; the source mount stays read-only.
rm -rf /work
mkdir -p /work
cp -a /src/. /work/
rm -rf /work/.gradle /work/build /work/app/build /work/local.properties /work/keystore.properties
# Files dated in the future (a commit or archive from a clock ahead of this host) make ninja
# loop ("build.ninja still dirty"): move every such date to now.
now_ref=$(mktemp)
future=$(find /work -newer "$now_ref" | wc -l)
if [ "$future" -gt 0 ]; then
    echo "resetting $future file dates that lie in the future"
    find /work -newer "$now_ref" -exec touch -c -h {} +
fi
rm -f "$now_ref"
printf 'sdk.dir=%s\n' "$ANDROID_HOME" > /work/local.properties
cd /work

if [ -n "${RELEASE_STORE_FILE:-}" ]; then
    echo "Release signing: enabled (from environment)"
else
    echo "Release signing: none (release APK/AAB are unsigned)"
fi

# Brand check first: the copied Android brand export must match firestrike-branding at the
# pinned commit (marke.py abgleichen --streng and byte-identical symbol files).
status=0
brand_status=0
sh tools/branding/check.sh || brand_status=$?

cg=/sys/fs/cgroup
oom_kills() { awk '$1 == "oom_kill" { print $2; f = 1 } END { if (!f) print 0 }' "$cg/memory.events" 2> /dev/null || echo 0; }
# Highest anonymous memory (heaps, no file cache) of the container while a step runs, every second.
sample_anon() {
    max=0
    while :; do
        a=$(awk '$1 == "anon" { print $2 }' "$cg/memory.stat" 2> /dev/null || true)
        if [ -n "$a" ] && [ "$a" -gt "$max" ]; then max=$a; echo "$max" > "$1"; fi
        sleep 1
    done
}
# run_step NAME XMX METASPACE gradle-args...: one Gradle call; reports are kept per step.
run_step() {
    name=$1 xmx=$2 meta=$3
    shift 3
    echo "== step $name: gradle daemon -Xmx$xmx, start $(date -u +%H:%M:%SZ)"
    kills_before=$(oom_kills)
    rm -f "/tmp/peak-$name"
    sample_anon "/tmp/peak-$name" &
    sampler=$!
    step_rc=0
    gradle --no-daemon --stacktrace --max-workers=1 \
        -Dorg.gradle.jvmargs="-Xmx$xmx -XX:MaxMetaspaceSize=$meta -Dfile.encoding=UTF-8" \
        -Dorg.gradle.workers.max=1 \
        -Pkotlin.compiler.execution.strategy=in-process \
        "$@" || step_rc=$?
    kill "$sampler" 2> /dev/null || true
    wait "$sampler" 2> /dev/null || true
    peak=$(cat "/tmp/peak-$name" 2> /dev/null || echo 0)
    echo "step $name: exit $step_rc, peak anon memory $((peak / 1048576)) MB, oom_kill +$(($(oom_kills) - kills_before)), end $(date -u +%H:%M:%SZ)"
    mkdir -p "/out/reports/steps/$name"
    for d in app/build/reports/tests app/build/test-results; do
        if [ -d "$d" ]; then cp -r "$d" "/out/reports/steps/$name/" 2> /dev/null || true; fi
    done
    if [ "$status" -eq 0 ]; then status=$step_rc; fi
}

# All steps run even after a failure, so one run shows every problem. No test is skipped:
# the store screenshots run in their own step (layoutlib needs a 1 GB test heap).
run_step compile 1536m 768m assembleDebug assembleRelease bundleRelease \
    compileDebugUnitTestKotlin compileReleaseUnitTestKotlin
run_step test-release 768m 512m testReleaseUnitTest
run_step test-debug 768m 512m testDebugUnitTest -PstoreScreenshots=skip
run_step screenshots 640m 512m testDebugUnitTest -PstoreScreenshots=only
run_step lint 1536m 768m lint

# Memory of this container (cgroup v2) over the whole run.
# memory.peak includes the file cache, which fills up to the limit and is reclaimed on demand;
# real pressure shows in memory.events: oom_kill > 0 (a process was killed) or many "max" hits.
if [ -r "$cg/memory.peak" ]; then
    echo "container memory peak (incl. file cache): $(( $(cat "$cg/memory.peak") / 1048576 )) MB"
fi
if [ -r "$cg/memory.events" ]; then
    awk '$1 == "max" || $1 == "oom" || $1 == "oom_kill" { printf "container memory events: %s %s\n", $1, $2 }' "$cg/memory.events"
fi

# Copy whatever was produced, also after a failure (reports explain it).
mkdir -p /out/apk /out/bundle /out/reports
find app/build/outputs/apk -name '*.apk' -exec cp {} /out/apk/ \; 2>/dev/null || true
find app/build/outputs/bundle -name '*.aab' -exec cp {} /out/bundle/ \; 2>/dev/null || true
for f in app/build/reports/lint-results*; do
    if [ -e "$f" ]; then cp -r "$f" /out/reports/; fi
done
if [ -d app/build/reports/tests ]; then cp -r app/build/reports/tests /out/reports/tests; fi
if [ -d app/build/test-results ]; then cp -r app/build/test-results /out/reports/test-results; fi
if [ -d app/build/outputs/mapping ]; then cp -r app/build/outputs/mapping /out/reports/mapping; fi
# Store screenshots from StoreScreenshotsTest (Paparazzi): <language>_<n>_<screen>.png
if [ -d app/build/reports/paparazzi/debug/store ]; then
    mkdir -p /out/screenshots
    cp app/build/reports/paparazzi/debug/store/*.png /out/screenshots/ 2>/dev/null || true
fi

if [ -n "${HOST_UID:-}" ] && [ -n "${HOST_GID:-}" ]; then
    chown -R "$HOST_UID:$HOST_GID" /out
fi

echo "sha256 of all outputs:"
(cd /out && find . -type f -exec sha256sum {} + | sort -k 2)

echo "brand check exit status: $brand_status"
echo "gradle exit status: $status"
if [ "$status" -eq 0 ] && [ "$brand_status" -ne 0 ]; then
    status=$brand_status
fi
exit "$status"
