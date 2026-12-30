#!/usr/bin/env bash
# Build the Versa Android TV / Projector APKs (tv/android): split arm64-v8a and
# armeabi-v7a APKs plus a universal one. Unless --skip-core is given, first
# build the Go core (libversa_tv_core.so) with scripts/build-android-tv-core.sh,
# which copies it into tv/android/app/src/main/jniLibs/.
#
# Usage:
#   ./scripts/build-android-tv.sh [--api22] [--skip-core] [--test] [--version X.Y.Z] [--out-dir DIR] [--release-dir DIR] [debug|release]
#
#   --api22        build the Android 5.1 (API 22) legacy TV/projector APKs instead:
#                  package com.versa.tv.legacy, its own Go core built for API 22,
#                  output under tv/android/app/build/api22, named
#                  versa-tv-api22-<version>-<abi>.apk
#   --version      override version (default: $VERSA_VERSION or 1.3.1)
#   --out-dir      copy APKs into DIR as versa-tv[-api22]-<version>-<abi>.apk
#   --skip-core    keep whatever .so is already in jniLibs
#   --test         run the JVM unit tests (testDebugUnitTest) before assembling
#   --release-dir  copy signed release APKs into DIR/android-tv and update SHA256SUMS
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
APP="$ROOT/tv/android"

VARIANT=debug
SKIP_CORE=0
RUN_TESTS=0
RELEASE_DIR=""
OUT_DIR=""
VERSION="${VERSA_VERSION:-1.3.1}"
API22=0
while [[ $# -gt 0 ]]; do
	case "$1" in
	--api22) API22=1; shift ;;
	--skip-core) SKIP_CORE=1; shift ;;
	--test) RUN_TESTS=1; shift ;;
	--version) VERSION="$2"; shift 2 ;;
	--out-dir) OUT_DIR="$2"; shift 2 ;;
	debug|release) VARIANT="$1"; shift ;;
	--release-dir) RELEASE_DIR="$2"; shift 2 ;;
	-h|--help) sed -n '2,20p' "$0"; exit 0 ;;
	*) echo "unknown option: $1" >&2; exit 2 ;;
	esac
done
VERSION="${VERSION#v}"
if [[ -n $RELEASE_DIR && $RELEASE_DIR != /* ]]; then
	RELEASE_DIR="$PWD/$RELEASE_DIR"
fi
if [[ -n $OUT_DIR && $OUT_DIR != /* ]]; then
	OUT_DIR="$PWD/$OUT_DIR"
fi

if [[ -z "${JAVA_HOME:-}" ]]; then
	for cand in /opt/homebrew/opt/openjdk@21/libexec/openjdk.jdk/Contents/Home /usr/lib/jvm/temurin-21-jdk-amd64 /usr/lib/jvm/java-21-openjdk-amd64; do
		if [[ -x "$cand/bin/java" ]]; then JAVA_HOME="$cand"; break; fi
	done
fi
if [[ -z "${ANDROID_HOME:-}" ]]; then
	for cand in "${ANDROID_SDK_ROOT:-}" /opt/homebrew/share/android-commandlinetools /usr/local/lib/android/sdk "$HOME/Library/Android/sdk" "$HOME/Android/Sdk"; do
		if [[ -n "$cand" && -d "$cand/platforms" ]]; then ANDROID_HOME="$cand"; break; fi
	done
fi
export JAVA_HOME ANDROID_HOME ANDROID_SDK_ROOT="${ANDROID_HOME:-}"
[[ -x "${JAVA_HOME:-}/bin/java" ]] || { echo "JDK not found at JAVA_HOME=${JAVA_HOME:-}" >&2; exit 1; }
[[ -d "${ANDROID_HOME:-}/platforms" ]] || { echo "Android SDK not found at ANDROID_HOME=${ANDROID_HOME:-}" >&2; exit 1; }

gradle=(./gradlew --console=plain "-PversaVersion=$VERSION")
app_build="$APP/app/build"
core_libs="$APP/app/src/main/jniLibs"
asset_prefix=versa-tv
if [[ $API22 -eq 1 ]]; then
	gradle+=(-Papi22=true)
	app_build="$APP/app/build/api22"
	core_libs="$APP/app/build/api22-jni"
	asset_prefix=versa-tv-api22
fi

if [[ $SKIP_CORE -eq 0 ]]; then
	echo "==> Go core (scripts/build-android-tv-core.sh)"
	if [[ $API22 -eq 1 ]]; then
		ANDROID_API=22 "$ROOT/scripts/build-android-tv-core.sh" --abi armeabi-v7a --no-copy --out "$core_libs"
	else
		"$ROOT/scripts/build-android-tv-core.sh"
	fi
fi

check_abis=(arm64-v8a armeabi-v7a)
if [[ $API22 -eq 1 ]]; then
	check_abis=(armeabi-v7a)
fi
missing=()
for abi in "${check_abis[@]}"; do
	[[ -f "$core_libs/$abi/libversa_tv_core.so" ]] || missing+=("$abi")
done
if [[ ${#missing[@]} -gt 0 ]]; then
	echo "warning: no libversa_tv_core.so for: ${missing[*]} — the app will show the missing-core screen there" >&2
fi

cd "$APP"
chmod +x ./gradlew 2>/dev/null || true
tasks=()
[[ $RUN_TESTS -eq 1 ]] && tasks+=(testDebugUnitTest)
if [[ $VARIANT == release ]]; then tasks+=(assembleRelease); else tasks+=(assembleDebug); fi
echo "==> gradle ${tasks[*]} (version=$VERSION api22=$API22)"
"${gradle[@]}" "${tasks[@]}"

out="$app_build/outputs/apk/$VARIANT"
echo "==> APKs ($VARIANT)"
found=0
for apk in "$out"/*.apk; do
	[[ -f "$apk" ]] || continue
	found=1
	printf '  %6s MB  %s\n' "$(du -m "$apk" | cut -f1)" "${apk#"$ROOT"/}"
done
[[ $found -eq 1 ]] || { echo "no APK produced in $out" >&2; exit 1; }

if [[ -n $OUT_DIR ]]; then
	mkdir -p "$OUT_DIR"
	if [[ $API22 -eq 1 ]]; then
		apk="$out/app-armeabi-v7a-$VARIANT.apk"
		[[ -f $apk ]] || { echo "missing $apk" >&2; exit 1; }
		name="$asset_prefix-$VERSION-armeabi-v7a.apk"
		cp "$apk" "$OUT_DIR/$name"
		echo "  -> $OUT_DIR/$name"
	else
		apk="$out/app-$VARIANT.apk"
		[[ -f $apk ]] || { echo "missing $apk" >&2; exit 1; }
		name="$asset_prefix-$VERSION-universal.apk"
		cp "$apk" "$OUT_DIR/$name"
		echo "  -> $OUT_DIR/$name"
	fi
fi

if [[ -n $RELEASE_DIR ]]; then
	[[ $VARIANT == release ]] || { echo "--release-dir takes a release build" >&2; exit 2; }
	[[ -d $RELEASE_DIR ]] || { echo "no release directory $RELEASE_DIR" >&2; exit 1; }
	if ls "$out"/*-unsigned.apk >/dev/null 2>&1; then
		echo "refusing to publish unsigned APKs: a TV cannot install them" >&2
		exit 1
	fi
	mkdir -p "$RELEASE_DIR/android-tv"
	if [[ $API22 -eq 1 ]]; then
		apk="$out/app-armeabi-v7a-release.apk"
		name="$asset_prefix-$VERSION-armeabi-v7a.apk"
	else
		apk="$out/app-release.apk"
		name="$asset_prefix-$VERSION-universal.apk"
	fi
	[[ -f $apk ]] || { echo "missing $apk" >&2; exit 1; }
	cp "$apk" "$RELEASE_DIR/android-tv/$name"
	if [[ -f $RELEASE_DIR/SHA256SUMS ]]; then
		grep -v "  $name\$" "$RELEASE_DIR/SHA256SUMS" > "$RELEASE_DIR/SHA256SUMS.tmp" || true
		echo "$(shasum -a 256 "$apk" | cut -d' ' -f1)  $name" >> "$RELEASE_DIR/SHA256SUMS.tmp"
		mv "$RELEASE_DIR/SHA256SUMS.tmp" "$RELEASE_DIR/SHA256SUMS"
	fi
	echo "==> copied into ${RELEASE_DIR#"$ROOT"/}/android-tv"
fi
