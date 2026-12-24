#!/bin/sh
# Verifies release versioning/naming, trigger/channel rules, trusted-ref
# guards and dry-run checksum staging for the updater publishing script.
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

if updater_publish_channels_allowed push refs/heads/main nightly \
    && ! updater_publish_channels_allowed push refs/heads/main stable \
    && updater_publish_channels_allowed schedule refs/heads/main nightly \
    && ! updater_publish_channels_allowed schedule refs/heads/main stable \
    && updater_publish_channels_allowed workflow_dispatch refs/heads/main stable \
    && updater_publish_channels_allowed push refs/tags/v3.0.0 stable \
    && ! updater_publish_channels_allowed push refs/tags/v3.0.0 nightly; then
    pass "channel rule matches nightlies on main/schedule and stable on dispatch/v-tag"
else
    fail "channel rule helper mismatch"
fi

printf 'dummy apk bytes\n' > "$TMP/app.apk"
run_publish() {
    env \
        GITHUB_REPOSITORY="$1" \
        GITHUB_REF="$2" \
        GITHUB_EVENT_NAME="$3" \
        GITHUB_SHA="0123456789abcdef0123456789abcdef01234567" \
        UPDATER_BUILD_NUMBER="${4:-42}" \
        PUBLISH_CHANNELS="${5:-nightly}" \
        UPDATER_PUBLISH_DRY_RUN=1 \
        APK_PATH="${6:-$TMP/app.apk}" \
        sh "$ROOT/scripts/publish_release.sh"
}

out=$(run_publish omersusin/Geckorium refs/heads/main push 42 nightly 2>&1)
status=$?
if [ "$status" -eq 0 ] && printf '%s\n' "$out" | grep -q 'version_code=26000042' \
    && printf '%s\n' "$out" | grep -q 'asset=Geckorium-v26000042-universal.apk' \
    && printf '%s\n' "$out" | grep -q 'channels=nightly' \
    && printf '%s\n' "$out" | grep -q 'nightly_tag=nightly' \
    && ! printf '%s\n' "$out" | grep -q 'stable_tag='; then
    pass "push to main dry-run publishes Nightly only"
else
    fail "push to main dry-run failed: $out"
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
    pass "schedule dry-run publishes Nightly only"
else
    fail "schedule dry-run failed: $out"
fi

out=$(run_publish omersusin/Geckorium refs/heads/main workflow_dispatch 44 stable 2>&1)
if [ $? -eq 0 ] && printf '%s\n' "$out" | grep -q 'version_code=26000044' \
    && printf '%s\n' "$out" | grep -q 'channels=stable' \
    && printf '%s\n' "$out" | grep -q 'stable_tag=stable-26000044' \
    && ! printf '%s\n' "$out" | grep -q 'nightly_tag='; then
    pass "workflow_dispatch channel=stable publishes Stable only"
else
    fail "workflow_dispatch stable dry-run failed: $out"
fi

out=$(run_publish omersusin/Geckorium refs/heads/main workflow_dispatch 45 nightly 2>&1)
if [ $? -eq 0 ] && printf '%s\n' "$out" | grep -q 'channels=nightly' \
    && printf '%s\n' "$out" | grep -q 'nightly_tag=nightly' \
    && ! printf '%s\n' "$out" | grep -q 'stable_tag='; then
    pass "workflow_dispatch channel=nightly publishes Nightly only"
else
    fail "workflow_dispatch nightly dry-run failed: $out"
fi

out=$(run_publish omersusin/Geckorium refs/tags/v3.0.0 push 46 stable 2>&1)
if [ $? -eq 0 ] && printf '%s\n' "$out" | grep -q 'version_code=26000046' \
    && printf '%s\n' "$out" | grep -q 'stable_tag=stable-26000046' \
    && ! printf '%s\n' "$out" | grep -q 'nightly_tag='; then
    pass "v* tag push publishes Stable only"
else
    fail "v* tag stable dry-run failed: $out"
fi

expect_reject() {
    desc="$1"
    if run_publish "$2" "$3" "$4" 42 "$5" >/dev/null 2>&1; then
        fail "publish was accepted: $desc"
    else
        pass "publish rejected: $desc"
    fi
}

expect_reject "pull request event" omersusin/Geckorium refs/pull/12/merge pull_request nightly
expect_reject "feature branch push" omersusin/Geckorium refs/heads/feature push nightly
expect_reject "fork repository" someone/fork refs/heads/main push nightly
expect_reject "push main requesting stable" omersusin/Geckorium refs/heads/main push stable
expect_reject "push main requesting both" omersusin/Geckorium refs/heads/main push both
expect_reject "schedule requesting stable" omersusin/Geckorium refs/heads/main schedule stable
expect_reject "v-tag requesting nightly" omersusin/Geckorium refs/tags/v3.0.0 push nightly
expect_reject "malformed v tag" omersusin/Geckorium refs/tags/v push stable
expect_reject "non-v tag stable" omersusin/Geckorium refs/tags/test push stable
expect_reject "workflow_dispatch requesting both" omersusin/Geckorium refs/heads/main workflow_dispatch both
expect_reject "workflow_dispatch on tag" omersusin/Geckorium refs/tags/v3.0.0 workflow_dispatch stable

if run_publish omersusin/Geckorium refs/heads/main push 0 nightly >/dev/null 2>&1; then
    fail "zero build number publish was accepted"
else
    pass "publish requires a real CI build number"
fi

if run_publish omersusin/Geckorium refs/heads/main push 42 nightly "$TMP/missing.apk" >/dev/null 2>&1; then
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

run_full_publish() {
    env PATH="$STUB:$PATH" GH_CALL_LOG="$GH_CALL_LOG" \
        IMMUTABLE_MOCK="${IMMUTABLE_MOCK:-false}" \
        GH_TOKEN=test SIGNING_MODE=stable GITHUB_REPOSITORY=omersusin/Geckorium \
        GITHUB_REF="$1" GITHUB_EVENT_NAME="$2" GITHUB_SHA=abc \
        UPDATER_BUILD_NUMBER=42 PUBLISH_CHANNELS="$3" APK_PATH="$TMP/app.apk" \
        sh "$ROOT/scripts/publish_release.sh"
}

if IMMUTABLE_MOCK=true run_full_publish refs/heads/main push nightly >/dev/null 2>&1; then
    fail "immutable releases enabled did not block publish"
else
    pass "publish refuses immutable releases"
fi

: > "$GH_CALL_LOG"
if run_full_publish refs/heads/main push nightly >/dev/null 2>&1 \
    && grep -q 'release create nightly' "$GH_CALL_LOG" \
    && ! grep -q 'release create stable-' "$GH_CALL_LOG" \
    && grep -q -- '--prerelease' "$GH_CALL_LOG"; then
    pass "push to main creates only the rolling Nightly pre-release"
else
    fail "push main release calls wrong: $(cat "$GH_CALL_LOG" 2>/dev/null)"
fi

: > "$GH_CALL_LOG"
if run_full_publish refs/tags/v3.0.0 push stable >/dev/null 2>&1 \
    && grep -q 'release create stable-26000042' "$GH_CALL_LOG" \
    && ! grep -q 'release create nightly' "$GH_CALL_LOG" \
    && ! grep -q -- '--prerelease' "$GH_CALL_LOG"; then
    pass "v* tag push creates only the Stable release"
else
    fail "v-tag release calls wrong: $(cat "$GH_CALL_LOG" 2>/dev/null)"
fi

: > "$GH_CALL_LOG"
if run_full_publish refs/heads/main workflow_dispatch stable >/dev/null 2>&1 \
    && grep -q 'release create stable-26000042' "$GH_CALL_LOG" \
    && ! grep -q 'release create nightly' "$GH_CALL_LOG"; then
    pass "explicit workflow_dispatch channel=stable creates only Stable"
else
    fail "dispatch stable release calls wrong: $(cat "$GH_CALL_LOG" 2>/dev/null)"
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
    "assembleStandardDebug assembleStandardRelease assembleFdroidRelease" \
    "tags:" \
    "- 'v*'" \
    "channel:" \
    "inputs.channel" \
    "CHANNELS=nightly" \
    "CHANNELS=stable" \
    "refs/tags/v"; do
    if grep -qF -- "$needle" "$WORKFLOW"; then
        pass "workflow contains $needle"
    else
        fail "workflow missing $needle"
    fi
done

if grep -qF 'inputs.channels' "$WORKFLOW"; then
    fail "workflow still uses old inputs.channels"
else
    pass "workflow removed old inputs.channels input"
fi
if grep -qF 'CHANNELS=both' "$WORKFLOW"; then
    fail "workflow still has combined both channel path"
else
    pass "workflow has no combined both channel path on push"
fi

if [ "$FAILS" -ne 0 ]; then
    printf '\n%s updater release check(s) failed\n' "$FAILS"
    exit 1
fi
printf '\nall updater release checks passed\n'
