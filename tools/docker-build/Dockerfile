# SPDX-License-Identifier: Apache-2.0
# Throwaway build image: JDK 17, Android SDK (platform 36, build-tools 36.0.0, NDK, CMake), Gradle,
# plus python3 and git for the brand check (tools/branding/check.sh).
# The cmdline-tools and Gradle downloads are pinned and verified with sha256. Versions of
# Gradle are passed in by build.sh from gradle/wrapper/gradle-wrapper.properties so both
# always match.
# The base image is pinned by digest (the digest Docker resolved for this tag in build v2).
# apt packages and SDK package revisions are checked against versions.lock in the last
# layer (check-versions.sh): a changed version stops the image build.
FROM eclipse-temurin:17.0.16_8-jdk-noble@sha256:bbc959486c469c589091571ba524e6a98f27e19bd99489c683d9b465e4f8db8d

ARG CMDLINE_TOOLS_VERSION=11076708
ARG CMDLINE_TOOLS_SHA256=2d2d50857e4eb553af5a6dc3ad507a17adf43d115264b1afc116f95c92e5e258
ARG ANDROID_PLATFORM=android-36
ARG ANDROID_BUILD_TOOLS=36.0.0
ARG GRADLE_VERSION=8.14.3
ARG GRADLE_SHA256=bd71102213493060956ec229d946beee57158dbd89d0e62b91bca0fa2c5f3531

ENV ANDROID_HOME=/opt/android-sdk \
    ANDROID_SDK_ROOT=/opt/android-sdk \
    GRADLE_HOME=/opt/gradle \
    PATH=/opt/gradle/bin:/opt/android-sdk/cmdline-tools/latest/bin:${PATH}

RUN set -eux; \
    apt-get update; \
    apt-get install -y --no-install-recommends unzip curl ca-certificates git python3; \
    rm -rf /var/lib/apt/lists/*

# Android command-line tools (pinned by sha256)
RUN set -eux; \
    curl -fsSL -o /tmp/cmdline-tools.zip \
      "https://dl.google.com/android/repository/commandlinetools-linux-${CMDLINE_TOOLS_VERSION}_latest.zip"; \
    echo "${CMDLINE_TOOLS_SHA256}  /tmp/cmdline-tools.zip" | sha256sum -c -; \
    mkdir -p "${ANDROID_HOME}/cmdline-tools"; \
    unzip -q /tmp/cmdline-tools.zip -d "${ANDROID_HOME}/cmdline-tools"; \
    mv "${ANDROID_HOME}/cmdline-tools/cmdline-tools" "${ANDROID_HOME}/cmdline-tools/latest"; \
    rm /tmp/cmdline-tools.zip

# SDK packages; licenses accepted non-interactively
RUN set -eux; \
    yes | sdkmanager --licenses > /dev/null; \
    sdkmanager --install "platforms;${ANDROID_PLATFORM}" "build-tools;${ANDROID_BUILD_TOOLS}"; \
    yes | sdkmanager --licenses > /dev/null

# Gradle distribution (same version and checksum as gradle-wrapper.properties)
RUN set -eux; \
    curl -fsSL -o /tmp/gradle.zip "https://services.gradle.org/distributions/gradle-${GRADLE_VERSION}-bin.zip"; \
    echo "${GRADLE_SHA256}  /tmp/gradle.zip" | sha256sum -c -; \
    unzip -q /tmp/gradle.zip -d /opt; \
    mv "/opt/gradle-${GRADLE_VERSION}" /opt/gradle; \
    rm /tmp/gradle.zip; \
    gradle --version

# NDK and CMake for the native wake word frontend (app/src/main/cpp): AGP 8.13's default NDK and
# CMake; must match ndkVersion and externalNativeBuild.cmake.version in app/build.gradle.kts.
# Own layer after the SDK and Gradle layers, and the ARGs are declared only here, so the cache of
# the earlier layers stays valid.
ARG ANDROID_NDK=27.0.12077973
ARG ANDROID_CMAKE=3.22.1
RUN set -eux; \
    yes | sdkmanager --licenses > /dev/null; \
    sdkmanager --install "ndk;${ANDROID_NDK}" "cmake;${ANDROID_CMAKE}"; \
    test -f "${ANDROID_HOME}/ndk/${ANDROID_NDK}/source.properties"; \
    test -x "${ANDROID_HOME}/cmake/${ANDROID_CMAKE}/bin/cmake"

# Version lock check (kept after the download layers so that their cache stays valid).
COPY versions.lock check-versions.sh /opt/versions/
RUN sh /opt/versions/check-versions.sh /opt/versions/versions.lock "${ANDROID_HOME}"

COPY build-in-container.sh /opt/build-in-container.sh

CMD ["sh", "/opt/build-in-container.sh"]
