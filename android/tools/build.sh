#!/bin/sh
# Builds the Phase 3 IBOT Android wallet debug APK.
#
# On this ARM device the x86-64 aapt2 shipped with build-tools cannot run
# natively, so the build uses /opt/aapt2 (qemu-x86_64 wrapper) via Gradle's
# android.aapt2FromMavenOverride. Override AAPT2 or GRADLE if needed.
set -e
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
cd "$ROOT"

: "${ANDROID_HOME:=/opt/android-sdk}"
: "${ANDROID_SDK_ROOT:=$ANDROID_HOME}"
: "${JAVA_HOME:=/usr/lib/jvm/java-17-openjdk}"
: "${AAPT2:=/opt/aapt2}"
: "${GRADLE:=gradle}"
: "${GRADLE_ARGS:=--offline}"
export ANDROID_HOME ANDROID_SDK_ROOT JAVA_HOME

mkdir -p "$ROOT/out"
"$GRADLE" $GRADLE_ARGS :app:assembleDebug \
  -Pandroid.aapt2FromMavenOverride="$AAPT2" --console=plain "$@"

cp "$ROOT/app/build/outputs/apk/debug/app-debug.apk" "$ROOT/out/IBOT-Wallet-phase2-debug.apk"
ls -la "$ROOT/out/IBOT-Wallet-phase2-debug.apk"
