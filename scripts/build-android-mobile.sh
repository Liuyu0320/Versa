#!/usr/bin/env bash
# Build the Versa Android phone APKs (mobile/android): arm64-v8a, armeabi-v7a,
# and universal APKs. Builds libversa_core.so first unless --skip-core is passed.
#
# Usage:
#   ./scripts/build-android-mobile.sh [--skip-core] [--test] [--version X.Y.Z] [--out-dir DIR] [debug|release]
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
APP="$ROOT/mobile/android"

VARIANT=debug
SKIP_CORE=0
RUN_TESTS=0
OUT_DIR=""
VERSION="${VERSA_VERSION:-1.0.2}"

while [[ $# -gt 0 ]]; do
	case "$1" in
	--skip-core) SKIP_CORE=1; shift ;;
	--test) RUN_TESTS=1; shift ;;
	--version) VERSION="$2"; shift 2 ;;
	--out-dir) OUT_DIR="$2"; shift 2 ;;
	debug|release) VARIANT="$1"; shift ;;
	-h|--help) sed -n '2,6p' "$0"; exit 0 ;;
	*) echo "unknown option: $1" >&2; exit 2 ;;
	esac
done

VERSION="${VERSION#v}"
if [[ -n "$OUT_DIR" && "$OUT_DIR" != /* ]]; then
	OUT_DIR="$ROOT/$OUT_DIR"
fi
[[ -n "${ANDROID_HOME:-}" ]] || ANDROID_HOME="${ANDROID_SDK_ROOT:-$HOME/Android/Sdk}"
export ANDROID_HOME
export ANDROID_SDK_ROOT="$ANDROID_HOME"

if [[ $SKIP_CORE -eq 0 ]]; then
	echo "==> Building Go mobile core (scripts/build-android-mobile-core.sh)"
	"$ROOT/scripts/build-android-mobile-core.sh"
fi

cd "$APP"
chmod +x ./gradlew
tasks=()
[[ $RUN_TESTS -eq 1 ]] && tasks+=(testDebugUnitTest)
if [[ $VARIANT == release ]]; then tasks+=(assembleRelease); else tasks+=(assembleDebug); fi

echo "==> gradle -PversaVersion=$VERSION ${tasks[*]}"
./gradlew --console=plain -PversaVersion="$VERSION" "${tasks[@]}"

apk_dir="$APP/app/build/outputs/apk/$VARIANT"
echo "==> Produced APKs ($VARIANT):"
ls -lh "$apk_dir"/*.apk

if [[ -n $OUT_DIR ]]; then
	mkdir -p "$OUT_DIR"
	for abi in arm64-v8a armeabi-v7a universal; do
		src="$apk_dir/app-$abi-$VARIANT.apk"
		[[ -f "$src" ]] || src="$apk_dir/app-$abi-$VARIANT-unsigned.apk"
		[[ -f "$src" ]] || continue
		dst="$OUT_DIR/versa-android-$VERSION-$abi.apk"
		cp "$src" "$dst"
		echo "    -> $dst"
	done
fi
