#!/bin/sh
# Shared release version, tag and asset naming rules for Geckorium updater CI.
# Standard builds use BASE + GitHub Actions run number (set as
# UPDATER_BUILD_NUMBER only on trusted refs). F-Droid builds never read it.
set -u

UPDATER_VERSION_CODE_BASE=26000000
UPDATER_REPOSITORY="omersusin/Geckorium"
UPDATER_STABLE_TAG_PREFIX="stable-"
UPDATER_NIGHTLY_TAG="nightly"

updater_version_code() {
    build_number="${1:-}"
    case "$build_number" in
        ''|*[!0-9]*)
            printf '%s\n' "$UPDATER_VERSION_CODE_BASE"
            ;;
        *)
            printf '%s\n' "$((UPDATER_VERSION_CODE_BASE + build_number))"
            ;;
    esac
}

updater_tag_for() {
    channel="${1:-}"
    version_code="${2:-}"
    case "$channel" in
        stable)
            [ -n "$version_code" ] || return 1
            printf '%s%s\n' "$UPDATER_STABLE_TAG_PREFIX" "$version_code"
            ;;
        nightly)
            printf '%s\n' "$UPDATER_NIGHTLY_TAG"
            ;;
        *)
            return 1
            ;;
    esac
}

updater_asset_name() {
    version_code="${1:-}"
    [ -n "$version_code" ] || return 1
    printf 'Geckorium-v%s-universal.apk\n' "$version_code"
}

updater_is_trusted_event() {
    case "${1:-}" in
        push|schedule|workflow_dispatch) return 0 ;;
        *) return 1 ;;
    esac
}

updater_is_trusted_ref() {
    event="${1:-}"
    ref="${2:-}"
    case "$event:$ref" in
        push:refs/heads/main|schedule:refs/heads/main|workflow_dispatch:refs/heads/main)
            return 0
            ;;
        push:refs/tags/v*)
            tag="${ref#refs/tags/}"
            printf '%s' "$tag" | grep -Eq '^v[0-9A-Za-z][0-9A-Za-z._-]*$'
            return $?
            ;;
        *)
            return 1
            ;;
    esac
}

updater_publish_channels_allowed() {
    event="${1:-}"
    ref="${2:-}"
    channel="${3:-}"
    case "$event:$ref:$channel" in
        push:refs/heads/main:nightly|schedule:refs/heads/main:nightly)
            return 0
            ;;
        workflow_dispatch:refs/heads/main:stable|workflow_dispatch:refs/heads/main:nightly)
            return 0
            ;;
        push:refs/tags/v*:stable)
            tag="${ref#refs/tags/}"
            printf '%s' "$tag" | grep -Eq '^v[0-9A-Za-z][0-9A-Za-z._-]*$'
            return $?
            ;;
        *)
            return 1
            ;;
    esac
}
