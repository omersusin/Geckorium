#!/bin/sh
# Verifies release versioning/naming, trusted-ref guards and dry-run checksum
# staging for the updater publishing script.
set -u

HERE=$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)
ROOT=$(CDPATH= cd -- "$HERE/../../../.." && pwd)

TMP=$(mktemp -d "${TMPDIR:-/tmp}/updater_release.XXXXXX") || exit 1
trap 'rm -rf "$TMP"' EXIT HUP INT TERM

FAILS=0
pass() { printf 'ok   %s\n' "$1"; }
fail() { printf 'FAIL %s\n' "$1"; FAILS=$((FAILS + 1)); }

# shellcheck disable=SC1091
. "$ROOT/scripts/release_meta.sh"

code=$(updater_version_code 42)
if [ "$code" = "26000042" ]; then
    pass "version code uses base + CI run number"
else
    fail "version code expected 26000042, got '$code'"
fi

if [ "$(updater_version_code '')" = "26000000" ]; then
    pass "empty run number keeps reproducible base version code"
else
    fail "empty run number did not return base version code"
fi

if [ "$(updater_tag_for stable 26000042)" = "stable-26000042" ]; then
    pass "stable tag is unique per version code"
else
    fail "stable tag naming mismatch"
fi
if [ "$(updater_tag_for nightly 26000042)" = "nightly" ]; then
    pass "nightly uses one rolling tag"
else
    fail "nightly tag naming mismatch"
fi
if [ "$(updater_asset_name 26000042)" = "Geckorium-v26000042-universal.apk" ]; then
    pass "APK asset name encodes version code and ABI"
else
    fail "APK asset name mismatch"
fi

if grep -q '26_000_000' "$ROOT/app/build.gradle.kts" 2>/dev/null; then
    pass "Gradle config documents the same versionCode base"
else
    fail "Gradle config missing 26_000_000 versionCode base"
fi

printf 'dummy apk bytes\n' > "$TMP/app.apk"
run_publish() {
    env \
        GITHUB_REPOSITORY="$1" \
        GITHUB_REF="$2" \
        GITHUB_EVENT_NAME="$3" \
        GITHUB_SHA="0123456789abcdef0123456789abcdef01234567" \
        UPDATER_BUILD_NUMBER="${4:-42}" \
        PUBLISH_CHANNELS="${5:-both}" \
        UPDATER_PUBLISH_DRY_RUN=1 \
        APK_PATH="${6:-$TMP/app.apk}" \
        sh "$ROOT/scripts/publish_release.sh"
}

out=$(run_publish omersusin/Geckorium refs/heads/main push 42 both 2>&1)
status=$?
if [ "$status" -eq 0 ] && printf '%s\n' "$out" | grep -q 'version_code=26000042' \
    && printf '%s\n' "$out" | grep -q 'asset=Geckorium-v26000042-universal.apk' \
    && printf '%s\n' "$out" | grep -q 'stable_tag=stable-26000042' \
    && printf '%s\n' "$out" | grep -q 'nightly_tag=nightly'; then
    pass "trusted push dry-run stages both channels"
else
    fail "trusted push dry-run failed: $out"
fi

expected_sha=$(sha256sum "$TMP/app.apk" | awk '{print $1}')
if printf '%s\n' "$out" | grep -q "$expected_sha  Geckorium-v26000042-universal.apk"; then
    pass "SHA256SUMS.txt lists the final APK asset and hash"
else
    fail "SHA256SUMS.txt content mismatch: $out"
fi

out=$(run_publish omersusin/Geckorium refs/heads/main schedule 43 nightly 2>&1)
if [ $? -eq 0 ] && printf '%s\n' "$out" | grep -q 'version_code=26000043' \
    && printf '%s\n' "$out" | grep -q 'nightly_tag=nightly' \
    && ! printf '%s\n' "$out" | grep -q 'stable_tag='; then
    pass "schedule dry-run publishes nightly only"
else
    fail "schedule dry-run failed: $out"
fi

for bad in \
    "omersusin/Geckorium refs/pull/12/merge pull_request" \
    "omersusin/Geckorium refs/heads/feature push" \
    "someone/fork refs/heads/main push"; do
    set -- $bad
    if run_publish "$1" "$2" "$3" 42 both >/dev/null 2>&1; then
        fail "untrusted publish was accepted: $bad"
    else
        pass "untrusted publish rejected: $3 $2 $1"
    fi
done

if run_publish omersusin/Geckorium refs/heads/main push 0 both >/dev/null 2>&1; then
    fail "zero build number publish was accepted"
else
    pass "publish requires a real CI build number"
fi

if run_publish omersusin/Geckorium refs/heads/main push 42 both "$TMP/missing.apk" >/dev/null 2>&1; then
    fail "missing APK was accepted"
else
    pass "publish rejects missing APK"
fi

# Stub gh to exercise immutable-release gating and release creation calls.
STUB="$TMP/bin"
mkdir -p "$STUB"
cat > "$STUB/gh" <<'GH'
#!/bin/sh
if [ "${1:-}" = "api" ]; then
    printf '%s\n' "${IMMUTABLE_MOCK:-false}"
    exit 0
fi
printf '%s\n' "$*" >> "$GH_CALL_LOG"
if [ "${1:-}" = "release" ] && [ "${2:-}" = "view" ]; then
    exit 1
fi
exit 0
GH
chmod +x "$STUB/gh"
GH_CALL_LOG="$TMP/gh-calls.log"
: > "$GH_CALL_LOG"
if env PATH="$STUB:$PATH" GH_CALL_LOG="$GH_CALL_LOG" IMMUTABLE_MOCK=true \
    GH_TOKEN=test SIGNING_MODE=stable GITHUB_REPOSITORY=omersusin/Geckorium \
    GITHUB_REF=refs/heads/main GITHUB_EVENT_NAME=push GITHUB_SHA=abc \
    UPDATER_BUILD_NUMBER=42 PUBLISH_CHANNELS=both APK_PATH="$TMP/app.apk" \
    sh "$ROOT/scripts/publish_release.sh" >/dev/null 2>&1; then
    fail "immutable releases enabled did not block publish"
else
    pass "publish refuses immutable releases"
fi
if env PATH="$STUB:$PATH" GH_CALL_LOG="$GH_CALL_LOG" IMMUTABLE_MOCK=false \
    GH_TOKEN=test SIGNING_MODE=stable GITHUB_REPOSITORY=omersusin/Geckorium \
    GITHUB_REF=refs/heads/main GITHUB_EVENT_NAME=push GITHUB_SHA=abc \
    UPDATER_BUILD_NUMBER=42 PUBLISH_CHANNELS=both APK_PATH="$TMP/app.apk" \
    sh "$ROOT/scripts/publish_release.sh" >/dev/null 2>&1 \
    && grep -q 'release create stable-26000042' "$GH_CALL_LOG" \
    && grep -q 'release create nightly' "$GH_CALL_LOG" \
    && grep -q -- '--prerelease' "$GH_CALL_LOG"; then
    pass "publish creates stable release and rolling nightly pre-release"
else
    fail "publish release creation calls missing: $(cat "$GH_CALL_LOG" 2>/dev/null)"
fi

WORKFLOW="$ROOT/.github/workflows/build.yml"
for needle in \
    "actions/checkout@v7.0.1" \
    "actions/setup-java@v6.3.0" \
    "gradle/actions/setup-gradle@v6.5.0" \
    "actions/upload-artifact@v7.0.2" \
    "actions/download-artifact@v8.0.2" \
    "contents: write" \
    "publish_release.sh" \
    "testStandardDebugUnitTest testFdroidDebugUnitTest" \
    "assembleStandardDebug assembleStandardRelease assembleFdroidRelease"; do
    if grep -qF "$needle" "$WORKFLOW"; then
        pass "workflow contains $needle"
    else
        fail "workflow missing $needle"
    fi
done

if [ "$FAILS" -ne 0 ]; then
    printf '\n%s updater release check(s) failed\n' "$FAILS"
    exit 1
fi
printf '\nall updater release checks passed\n'
