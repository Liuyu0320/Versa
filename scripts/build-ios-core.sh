#!/usr/bin/env bash
# Build VersaCore.xcframework, the Versa iOS app's Go core (cmd/ioscore), from
# one libversa_core.a per slice (-buildmode=c-archive) with versa_core.h and
# its Clang module map. Verifies the iOS dependency graph pulls zero desktop
# packages (mygo, purego) and exports all six VersaCore C ABI symbols.
#
# Usage:
#   ./scripts/build-ios-core.sh [--out DIR] [--slice device|simulator|maccatalyst]... [--copy-to DIR]
#
# Environment: GO (default: go on PATH, else ~/.local/bin/go).
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT"

SLICES=()
OUT="$ROOT/build.noindex/ios-core"
COPY_TO=""
while [[ $# -gt 0 ]]; do
	case "$1" in
	--slice) SLICES+=("$2"); shift 2 ;;
	--out) OUT="$2"; shift 2 ;;
	--copy-to) COPY_TO="$2"; shift 2 ;;
	-h|--help) sed -n '2,10p' "$0"; exit 0 ;;
	*) echo "unknown option: $1" >&2; exit 2 ;;
	esac
done
[[ ${#SLICES[@]} -gt 0 ]] || SLICES=(device simulator)
mkdir -p "$OUT"
OUT="$(cd "$OUT" && pwd)"

GO="${GO:-$(command -v go || true)}"
[[ -n "$GO" ]] || GO="$HOME/.local/bin/go"
[[ -x "$GO" ]] || { echo "go not found (set GO=...)" >&2; exit 1; }

MIN_IOS=17.0
SYMBOLS=(
	_VersaCoreFreeString
	_VersaCoreResume
	_VersaCoreStart
	_VersaCoreStop
	_VersaCoreSuspend
	_VersaCoreTrim
)

echo "==> Checking iOS Go dependency graph"
deps="$(CGO_ENABLED=1 GOOS=ios GOARCH=arm64 "$GO" list -deps ./cmd/ioscore)"
desktop="$(grep -E '^github\.com/(egoist/mygo|ebitengine/purego)(/|$)' <<<"$deps" || true)"
if [[ -n "$desktop" ]]; then
	echo "cmd/ioscore pulls desktop packages into the iOS build:" >&2
	echo "$desktop" >&2
	exit 1
fi
echo "    $(wc -l <<<"$deps" | tr -d ' ') packages, 0 mygo, 0 purego"

HEADERS="$OUT/headers"
rm -rf "$HEADERS"
mkdir -p "$HEADERS"
cat >"$HEADERS/versa_core.h" <<'EOF'
#ifndef VERSA_CORE_H
#define VERSA_CORE_H

#ifdef __cplusplus
extern "C" {
#endif

char* VersaCoreStart(const char* dataDir, const char* cacheDir, const char* configJSON);
void VersaCoreStop(void);
void VersaCoreTrim(int level);
void VersaCoreSuspend(void);
char* VersaCoreResume(void);
void VersaCoreFreeString(char* s);

#ifdef __cplusplus
}
#endif

#endif
EOF
cat >"$HEADERS/module.modulemap" <<'EOF'
module VersaCore {
    header "versa_core.h"
    export *
    link "resolv"
    link framework "CoreFoundation"
    link framework "Security"
}
EOF

XCF_ARGS=()
WANT_IDS=()
for slice in "${SLICES[@]}"; do
	case "$slice" in
	device) sdk=iphoneos; id=ios-arm64 ;;
	simulator) sdk=iphonesimulator; id=ios-arm64-simulator ;;
	maccatalyst) sdk=macosx; id=ios-arm64-maccatalyst ;;
	*) echo "unsupported slice $slice (device, simulator or maccatalyst)" >&2; exit 2 ;;
	esac
	dir="$OUT/$slice"
	lib="$dir/libversa_core.a"
	sysroot="$(xcrun --sdk "$sdk" --show-sdk-path)"
	case "$slice" in
	device) flags="-arch arm64 -isysroot $sysroot -miphoneos-version-min=$MIN_IOS" ;;
	simulator) flags="-arch arm64 -isysroot $sysroot -mios-simulator-version-min=$MIN_IOS" ;;
	maccatalyst) flags="-target arm64-apple-ios$MIN_IOS-macabi -isysroot $sysroot -iframework $sysroot/System/iOSSupport/System/Library/Frameworks" ;;
	esac
	mkdir -p "$dir"
	echo "==> Building $slice ($sdk/arm64, iOS $MIN_IOS)"
	CGO_ENABLED=1 GOOS=ios GOARCH=arm64 \
		CC="$(xcrun --sdk "$sdk" --find clang)" CXX="$(xcrun --sdk "$sdk" --find clang++)" \
		CGO_CFLAGS="$flags" CGO_CXXFLAGS="$flags" CGO_LDFLAGS="$flags" \
		"$GO" build -trimpath -buildmode=c-archive -ldflags "-s -w" -o "$lib" ./cmd/ioscore
	rm -f "$dir/libversa_core.h"

	syms="$(nm -gU "$lib" 2>/dev/null | awk '{print $NF}' | grep '^_VersaCore' | sort -u)"
	want="$(printf '%s\n' "${SYMBOLS[@]}")"
	if [[ "$syms" != "$want" ]]; then
		echo "$lib exports:" >&2; echo "$syms" >&2
		echo "want:" >&2; echo "$want" >&2
		exit 1
	fi
	echo "    $(du -h "$lib" | cut -f1 | tr -d ' ')  ${lib#$ROOT/}  (${#SYMBOLS[@]} symbols)"
	XCF_ARGS+=(-library "$lib" -headers "$HEADERS")
	WANT_IDS+=("$id")
done

XCF="$OUT/VersaCore.xcframework"
rm -rf "$XCF"
xcodebuild -create-xcframework "${XCF_ARGS[@]}" -output "$XCF" >/dev/null
ids="$(plutil -extract AvailableLibraries json -o - "$XCF/Info.plist" | grep -o '"LibraryIdentifier":"[^"]*"' | cut -d'"' -f4 | sort)"
want="$(printf '%s\n' "${WANT_IDS[@]}" | sort)"
[[ "$ids" == "$want" ]] || { echo "$XCF has slices [$ids], want [$want]" >&2; exit 1; }
echo "==> $(du -sh "$XCF" | cut -f1 | tr -d ' ')  ${XCF#$ROOT/}  ($(tr '\n' ' ' <<<"$ids" | sed 's/ $//'))"

if [[ -n "$COPY_TO" ]]; then
	mkdir -p "$COPY_TO"
	rm -rf "$COPY_TO/VersaCore.xcframework"
	cp -R "$XCF" "$COPY_TO/"
	echo "    -> $COPY_TO/VersaCore.xcframework"
fi
