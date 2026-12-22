#!/usr/bin/env bash
# Build an unsigned Versa iOS .ipa suitable for sideloading via TrollStore,
# SideStore, AltStore, Sideloadly, or enterprise/developer re-signing.
#
# Usage:
#   ./scripts/build-ios-ipa.sh [--version <ver>] [--skip-core] [--out <dir>]
#
# Options:
#   --version <ver>  Override MARKETING_VERSION / output version (default: 1.0.2)
#   --skip-core      Reuse existing mobile/ios/Frameworks/VersaCore.xcframework
#   --out <dir>      Directory to write versa-ios-<ver>-unsigned.ipa (default: build.noindex/ios-ipa)
#   -h, --help       Show this help
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"

VERSION="${VERSA_VERSION:-}"
SKIP_CORE=0
OUT="$ROOT/build.noindex/ios-ipa"

die() { printf 'build-ios-ipa: %s\n' "$*" >&2; exit 1; }

while [[ $# -gt 0 ]]; do
	case "$1" in
	-h|--help) sed -n '2,12p' "$0"; exit 0 ;;
	--skip-core) SKIP_CORE=1 ;;
	--version) [[ $# -ge 2 ]] || die "missing value for --version"; VERSION="$2"; shift ;;
	--version=*) VERSION="${1#*=}" ;;
	--out) [[ $# -ge 2 ]] || die "missing value for --out"; OUT="$2"; shift ;;
	--out=*) OUT="${1#*=}" ;;
	*) die "unknown option: $1" ;;
	esac
	shift
done

[[ $OUT == /* ]] || OUT="$PWD/$OUT"

if [[ -z "$VERSION" && -f "$ROOT/mobile/ios/project.yml" ]]; then
	VERSION="$(sed -n 's/^[[:space:]]*MARKETING_VERSION:[[:space:]]*"\{0,1\}\([^"[:space:]]*\)"\{0,1\}.*/\1/p' "$ROOT/mobile/ios/project.yml" | head -n 1)"
fi
VERSION="${VERSION#v}"
[[ -n "$VERSION" ]] || VERSION="1.0.2"

for cmd in xcodebuild xcodegen zip unzip plutil shasum; do
	command -v "$cmd" >/dev/null 2>&1 || die "$cmd not found"
done

if [[ $SKIP_CORE -eq 0 ]]; then
	echo "==> Building Versa iOS Go core (device slice)"
	"$SCRIPT_DIR/build-ios-core.sh" --slice device --copy-to "$ROOT/mobile/ios/Frameworks"
fi

xcf="$ROOT/mobile/ios/Frameworks/VersaCore.xcframework"
[[ -d "$xcf" ]] || die "missing $xcf (run without --skip-core or run scripts/build-ios-core.sh)"

echo "==> Generating Versa.xcodeproj via XcodeGen"
(
	cd "$ROOT/mobile/ios"
	xcodegen generate --spec project.yml
)

work="$(mktemp -d "${TMPDIR:-/tmp}/versa-ios-ipa.XXXXXX")"
trap 'rm -rf "$work"' EXIT

derived="$work/DerivedData"
echo "==> Building Versa.app (iphoneos Release, version $VERSION)"
xcodebuild \
	-project "$ROOT/mobile/ios/Versa.xcodeproj" \
	-scheme Versa \
	-sdk iphoneos \
	-configuration Release \
	-derivedDataPath "$derived" \
	"MARKETING_VERSION=$VERSION" \
	CODE_SIGNING_ALLOWED=NO \
	CODE_SIGNING_REQUIRED=NO \
	CODE_SIGN_IDENTITY="" \
	build

app="$derived/Build/Products/Release-iphoneos/Versa.app"
[[ -d "$app" ]] || die "expected Versa.app not found at $app"

stage="$work/stage"
mkdir -p "$stage/Payload"
ditto "$app" "$stage/Payload/Versa.app"
find "$stage/Payload" -name '.DS_Store' -delete

mkdir -p "$OUT"
ipa_name="versa-ios-${VERSION}-unsigned.ipa"
ipa_path="$OUT/$ipa_name"
rm -f "$ipa_path"

echo "==> Packaging $ipa_name"
(
	cd "$stage"
	zip -qry "$ipa_path" Payload
)

verify_dir="$work/verify"
mkdir -p "$verify_dir"
unzip -qq "$ipa_path" "Payload/Versa.app/Versa" "Payload/Versa.app/Info.plist" -d "$verify_dir" \
	|| die "IPA verification failed: missing Payload/Versa.app/Versa or Info.plist"
[[ -f "$verify_dir/Payload/Versa.app/Versa" ]] || die "missing Payload/Versa.app/Versa"

got_ver="$(plutil -extract CFBundleShortVersionString raw -o - "$verify_dir/Payload/Versa.app/Info.plist")"
[[ "$got_ver" == "$VERSION" ]] || die "Info.plist CFBundleShortVersionString=$got_ver, want $VERSION"

sha="$(shasum -a 256 "$ipa_path" | awk '{print $1}')"
size="$(du -h "$ipa_path" | awk '{print $1}')"
printf '%s  %s\n' "$sha" "$ipa_name" > "$OUT/SHA256SUMS"
printf '==> Verified %s (%s, CFBundleShortVersionString=%s, sha256=%s)\n' "$ipa_path" "$size" "$got_ver" "$sha"
