#!/bin/sh
# Publish one signed standard APK to GitHub Releases.
#
# Nightly: one rolling pre-release tagged nightly, replaced on push to main and
# scheduled runs. Stable: non-prerelease release tagged stable-<versionCode>
# so /releases/latest points at the newest stable build, published only by an
# explicit workflow_dispatch with channel=stable or a v* tag push. Releases
# receive the raw APK and SHA256SUMS.txt; GitHub records the asset sha256 digest.
#
# Only trusted refs may publish: push to main, schedule, manual dispatch on
# main, or a v* tag push (stable only). Never pull_request or another
# repository/ref. Stable keystore signing is verified by the workflow first.
set -eu

HERE=$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)
# shellcheck disable=SC1091
. "$HERE/release_meta.sh"

fail() {
    printf 'publish_release: %s\n' "$1" >&2
    exit 1
}

REPO="${GITHUB_REPOSITORY:-}"
REF="${GITHUB_REF:-}"
EVENT="${GITHUB_EVENT_NAME:-}"

[ "$REPO" = "$UPDATER_REPOSITORY" ] || fail "refusing untrusted repository '$REPO'"
updater_is_trusted_event "$EVENT" || fail "refusing untrusted event '$EVENT'"
updater_is_trusted_ref "$EVENT" "$REF" || fail "refusing untrusted ref '$REF' for event '$EVENT'"

PUBLISH_CHANNELS="${PUBLISH_CHANNELS:-nightly}"
case "$PUBLISH_CHANNELS" in
    stable|nightly) ;;
    *) fail "invalid PUBLISH_CHANNELS '$PUBLISH_CHANNELS'" ;;
esac
updater_publish_channels_allowed "$EVENT" "$REF" "$PUBLISH_CHANNELS" \
    || fail "release rule refuses channel '$PUBLISH_CHANNELS' for $EVENT on $REF"

APK_PATH="${APK_PATH:-}"
[ -n "$APK_PATH" ] && [ -f "$APK_PATH" ] && [ -s "$APK_PATH" ] \
    || fail "APK_PATH is missing or empty"
VERSION_NAME="${VERSION_NAME:-3.0.0}"
BUILD_NUMBER="${UPDATER_BUILD_NUMBER:-${GITHUB_RUN_NUMBER:-}}"
VERSION_CODE="${VERSION_CODE:-$(updater_version_code "$BUILD_NUMBER")}"
case "$VERSION_CODE" in
    ''|*[!0-9]*) fail "invalid version code '$VERSION_CODE'" ;;
esac
[ "$VERSION_CODE" -gt "$UPDATER_VERSION_CODE_BASE" ] \
    || fail "version code $VERSION_CODE must be greater than base $UPDATER_VERSION_CODE_BASE"
DRY_RUN="${UPDATER_PUBLISH_DRY_RUN:-0}"
GIT_SHA="${GITHUB_SHA:-unknown}"

STAGE=$(mktemp -d "${TMPDIR:-/tmp}/geckorium-release.XXXXXX") || fail "mktemp failed"
cleanup() {
    rm -rf "$STAGE"
}
trap cleanup EXIT HUP INT TERM

ASSET_NAME=$(updater_asset_name "$VERSION_CODE")
cp "$APK_PATH" "$STAGE/$ASSET_NAME"
APK_SHA=$(sha256sum "$STAGE/$ASSET_NAME" | awk '{print $1}')
printf '%s  %s\n' "$APK_SHA" "$ASSET_NAME" > "$STAGE/SHA256SUMS.txt"

if [ "$DRY_RUN" = "1" ]; then
    printf 'dry-run repo=%s ref=%s event=%s\n' "$REPO" "$REF" "$EVENT"
    printf 'version_code=%s version_name=%s asset=%s channels=%s\n' \
        "$VERSION_CODE" "$VERSION_NAME" "$ASSET_NAME" "$PUBLISH_CHANNELS"
    printf 'sha256=%s\n' "$APK_SHA"
    case "$PUBLISH_CHANNELS" in
        stable) printf 'stable_tag=%s\n' "$(updater_tag_for stable "$VERSION_CODE")" ;;
        nightly) printf 'nightly_tag=%s\n' "$(updater_tag_for nightly "$VERSION_CODE")" ;;
    esac
    cat "$STAGE/SHA256SUMS.txt"
    exit 0
fi

[ "${SIGNING_MODE:-}" = "stable" ] || fail "refusing to publish non-stable signing mode '${SIGNING_MODE:-}'"
command -v gh >/dev/null 2>&1 || fail "gh CLI is required"
[ -n "${GH_TOKEN:-${GITHUB_TOKEN:-}}" ] || fail "GitHub token is required"

# Immutable releases forbid replacing rolling nightly assets/tags. We require
# immutable releases to be disabled before publishing anything. The workflow
# GITHUB_TOKEN usually cannot read repository administration settings, so an
# inaccessible setting is noted and the owner-verified disabled state is used;
# if immutable releases are actually enabled, the rolling release replacement
# below fails safely instead of publishing broken metadata.
IMMUTABLE=""
if ! IMMUTABLE=$(gh api "repos/$REPO/immutable-releases" --jq '.enabled' 2>&1); then
    if printf '%s' "$IMMUTABLE" | grep -qiE '403|404|forbidden|not found|not accessible|requires authentication'; then
        printf 'publish_release: immutable-releases setting is not readable by this token; continuing with owner-verified disabled state\n' >&2
        IMMUTABLE="unknown"
    else
        fail "could not read immutable-releases setting"
    fi
fi
case "$IMMUTABLE" in
    false|unknown) ;;
    true) fail "immutable releases are enabled; rolling nightly publishing is incompatible" ;;
    *) fail "unexpected immutable-releases value '$IMMUTABLE'" ;;
esac

NOTES_FILE="$STAGE/release-notes.md"
{
    printf 'Geckorium %s (build %s)\n\n' "$VERSION_NAME" "$VERSION_CODE"
    printf -- '- Version name: `%s`\n' "$VERSION_NAME"
    printf -- '- Unified versionCode: `%s`\n' "$VERSION_CODE"
    printf -- '- Commit: `%s`\n' "$GIT_SHA"
    printf -- '- APK asset: `%s`\n' "$ASSET_NAME"
    printf -- '- SHA-256: `%s`\n\n' "$APK_SHA"
    printf 'Install over an existing Geckorium build signed with the same stable key. '
    printf 'The in-app updater verifies `SHA256SUMS.txt`, the GitHub asset digest, '
    printf 'package name, versionCode and signing certificate before installing.\n'
} > "$NOTES_FILE"

publish_one() {
    channel="$1"
    tag=$(updater_tag_for "$channel" "$VERSION_CODE") || fail "bad channel '$channel'"
    # Recreate idempotently. Stable tags are unique per CI run number; the
    # nightly tag is intentionally a single rolling pre-release.
    if gh release view "$tag" --repo "$REPO" >/dev/null 2>&1; then
        gh release delete "$tag" --repo "$REPO" --yes --cleanup-tag
    fi
    if [ "$channel" = "stable" ]; then
        gh release create "$tag" \
            --repo "$REPO" \
            --target "$GIT_SHA" \
            --title "Geckorium $VERSION_NAME (build $VERSION_CODE)" \
            --notes-file "$NOTES_FILE" \
            --latest \
            "$STAGE/$ASSET_NAME" \
            "$STAGE/SHA256SUMS.txt"
    else
        gh release create "$tag" \
            --repo "$REPO" \
            --target "$GIT_SHA" \
            --prerelease \
            --title "Geckorium Nightly (build $VERSION_CODE)" \
            --notes-file "$NOTES_FILE" \
            "$STAGE/$ASSET_NAME" \
            "$STAGE/SHA256SUMS.txt"
    fi
}

case "$PUBLISH_CHANNELS" in
    stable)
        publish_one stable
        ;;
    nightly)
        publish_one nightly
        ;;
    *)
        fail "invalid PUBLISH_CHANNELS '$PUBLISH_CHANNELS'"
        ;;
esac
