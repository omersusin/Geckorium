#!/bin/sh
# Regression tests for rollback manifest handling and permission warnings.

set -u

HERE=$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)
COMMON="${HERE}/../../main/assets/scripts/common.sh"

TMP=$(mktemp -d "${TMPDIR:-/tmp}/rollback_guard.XXXXXX") || exit 1
trap 'rm -rf "$TMP"' EXIT HUP INT TERM

WORK_DIR="${TMP}/work"
LOG_FILE="${WORK_DIR}/migration.log"
mkdir -p "$WORK_DIR"
# The fixtures live under a private temporary root; verification must reject
# real paths outside the allowed package root, so point the test seam at TMP.
GECKORIUM_ALLOWED_TARGET_ROOT="$TMP"
# shellcheck disable=SC1090
. "$COMMON" >/dev/null 2>&1 || true

FAILS=0
FIX_CALLS="${TMP}/fix_calls"

stop_pkg() { return 0; }
get_uid() { echo 12345; }
fix_perms() {
    printf '%s\n' "$1" >> "$FIX_CALLS"
    return 0
}
# The test runs unprivileged; keep ownership commands as no-ops.
chown() { return 0; }
chmod() { return 0; }

expect_ok() {
    label="$1"
    shift
    if "$@"; then
        printf 'ok   %s\n' "$label"
    else
        printf 'FAIL %s\n' "$label"
        FAILS=$((FAILS + 1))
    fi
}

# --- Gecko rollback with no shared_prefs directory -----------------------
BACKUP_GECKO="${TMP}/backup_gecko"
DATA_GECKO="${TMP}/data_gecko"
mkdir -p "${BACKUP_GECKO}/target_files" "${DATA_GECKO}/files"
printf 'restored-places' > "${BACKUP_GECKO}/target_files/places.sqlite"
cat > "${BACKUP_GECKO}/manifest.txt" <<EOF
TARGET=org.example.gecko
TARGET_PACKAGE=org.example.gecko
ENGINE=GECKO
PROFILE=${DATA_GECKO}/files/mozilla/profile
TARGET_PROFILE=${DATA_GECKO}/files/mozilla/profile
DATA_DIR=${DATA_GECKO}
TARGET_DATA_DIR=${DATA_GECKO}
BASE_DIR=
TARGET_BASE=
BACKUP_KIND=files
PAYLOAD_FILES=1
PAYLOAD_BYTES=15
DATE=test
EOF
touch "${BACKUP_GECKO}/COMPLETE"

if perform_rollback "$BACKUP_GECKO" >/dev/null 2>&1; then
    printf 'ok   gecko rollback succeeds without shared_prefs directory\n'
else
    printf 'FAIL gecko rollback succeeds without shared_prefs directory\n'
    FAILS=$((FAILS + 1))
fi

if [ -f "${DATA_GECKO}/files/places.sqlite" ] && \
    [ "$(cat "${DATA_GECKO}/files/places.sqlite")" = "restored-places" ]; then
    printf 'ok   gecko payload restored\n'
else
    printf 'FAIL gecko payload restored\n'
    FAILS=$((FAILS + 1))
fi

if [ "$(wc -l < "$FIX_CALLS" 2>/dev/null || echo 0)" -eq 1 ]; then
    printf 'ok   absent shared_prefs is not reported as a permission failure\n'
else
    printf 'FAIL absent shared_prefs triggered an extra fix_perms call\n'
    FAILS=$((FAILS + 1))
fi

# --- Chromium rollback restores profile and Local State ------------------
BACKUP_CHROME="${TMP}/backup_chrome"
BASE_CHROME="${TMP}/app_chrome"
DATA_CHROME="${TMP}/data_chrome"
mkdir -p "${BACKUP_CHROME}/target_original_profile" \
    "${BACKUP_CHROME}/target_local_state" \
    "${BASE_CHROME}/Default" \
    "${DATA_CHROME}/files"
printf 'restored-prefs' > "${BACKUP_CHROME}/target_original_profile/Preferences"
printf 'restored-local-state' > "${BACKUP_CHROME}/target_local_state/Local State"
printf 'old-prefs' > "${BASE_CHROME}/Default/Preferences"
cat > "${BACKUP_CHROME}/manifest.txt" <<EOF
TARGET=org.example.chrome
TARGET_PACKAGE=org.example.chrome
ENGINE=CHROMIUM
PROFILE=${BASE_CHROME}/Default
TARGET_PROFILE=${BASE_CHROME}/Default
DATA_DIR=${DATA_CHROME}
TARGET_DATA_DIR=${DATA_CHROME}
BASE_DIR=${BASE_CHROME}
TARGET_BASE=${BASE_CHROME}
BACKUP_KIND=profile
PAYLOAD_FILES=2
PAYLOAD_BYTES=40
DATE=test
EOF
touch "${BACKUP_CHROME}/COMPLETE"
: > "$FIX_CALLS"

if perform_rollback "$BACKUP_CHROME" >/dev/null 2>&1; then
    printf 'ok   chromium rollback succeeds with Local State manifest\n'
else
    printf 'FAIL chromium rollback succeeds with Local State manifest\n'
    FAILS=$((FAILS + 1))
fi

if [ "$(cat "${BASE_CHROME}/Default/Preferences" 2>/dev/null)" = "restored-prefs" ] && \
    [ "$(cat "${BASE_CHROME}/Local State" 2>/dev/null)" = "restored-local-state" ]; then
    printf 'ok   chromium profile and Local State restored\n'
else
    printf 'FAIL chromium profile and Local State not restored\n'
    FAILS=$((FAILS + 1))
fi

if [ "$FAILS" -ne 0 ]; then
    printf '\n%d rollback guard test(s) failed\n' "$FAILS" >&2
    exit 1
fi
printf '\nAll rollback guard tests passed\n'
