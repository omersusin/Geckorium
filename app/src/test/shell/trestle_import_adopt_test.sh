#!/bin/sh
# Regression tests for read-only legacy backup adoption.

set -u
HERE=$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)
COMMON="${HERE}/../../main/assets/scripts/common.sh"
ADOPT="${HERE}/../../main/assets/scripts/trestle_import_adopt.sh"
TMP=$(mktemp -d "${TMPDIR:-/tmp}/trestle_import_adopt.XXXXXX") || exit 1
trap 'rm -rf "$TMP"' EXIT HUP INT TERM

WORK_DIR="${TMP}/prepare"
LOG_FILE="${WORK_DIR}/prepare.log"
GECKORIUM_ALLOWED_TARGET_ROOT="$TMP"
export GECKORIUM_ALLOWED_TARGET_ROOT
mkdir -p "$WORK_DIR"
# shellcheck disable=SC1090
. "$COMMON" >/dev/null 2>&1 || { echo "cannot source common.sh" >&2; exit 1; }

fail() { printf 'FAIL %s\n' "$1"; exit 1; }
pass() { printf 'ok   %s\n' "$1"; }

OLD="${TMP}/old_work"
NEW="${TMP}/new_work"
mkdir -p "$OLD" "$NEW"

# 1. Valid legacy manifest without SCHEMA (old Trestle v1-style manifest).
B1="${OLD}/backup_20261223_010101"
mkdir -p "${B1}/target_files"
printf 'legacy-payload' > "${B1}/target_files/places.sqlite"
( BACKUP_DIR="$B1"; HASH_MODE=none; save_manifest \
    org.example.gecko GECKO "$TMP/data/files/mozilla/profile" "$TMP/data" "" files ) >/dev/null 2>&1 \
    || fail "fixture manifest save failed"
sed -i '/^SCHEMA=/d' "${B1}/manifest.txt"
touch "${B1}/COMPLETE"

# 2. Incomplete backup (no COMPLETE) must be skipped.
B2="${OLD}/backup_20261223_010102"
mkdir -p "${B2}/target_files"
printf 'incomplete' > "${B2}/target_files/places.sqlite"
cp "${B1}/manifest.txt" "${B2}/manifest.txt"
sed -i "s/^BACKUP_ID=.*/BACKUP_ID=backup_20261223_010102/" "${B2}/manifest.txt"

# 3. Malformed manifest (missing target package) must be skipped.
B3="${OLD}/backup_20261223_010103"
mkdir -p "${B3}/target_files"
cp "${B1}/target_files/places.sqlite" "${B3}/target_files/places.sqlite"
cp "${B1}/manifest.txt" "${B3}/manifest.txt"
sed -i "s/^BACKUP_ID=.*/BACKUP_ID=backup_20261223_010103/" "${B3}/manifest.txt"
sed -i '/^ENGINE=/d' "${B3}/manifest.txt"
touch "${B3}/COMPLETE"

# 4. Complete legacy backup with a Firefox lock symlink and extra old Trestle
#    scratch directories must be safely sanitized and adopted.
B4="${OLD}/backup_20261223_010105"
mkdir -p "${B4}/target_files/profile"
printf 'legacy-sanitized-payload' > "${B4}/target_files/profile/places.sqlite"
( BACKUP_DIR="$B4"; HASH_MODE=none; save_manifest \
    org.example.gecko GECKO "$TMP/data/files/mozilla/profile" "$TMP/data" "" files ) >/dev/null 2>&1 \
    || fail "sanitized fixture manifest save failed"
sed -i '/^SCHEMA=/d' "${B4}/manifest.txt"
mkdir -p "${B4}/_data_data_org.example.gecko_files_mozilla_profile_extensions"
printf 'scratch-junk' > "${B4}/_data_data_org.example.gecko_files_mozilla_profile_extensions/extra.dat"
ln -s '127.0.0.1:+1234' "${B4}/target_files/profile/lock"
touch "${B4}/COMPLETE"

# 5. Symlinked backup directory must be skipped.
ln -s "$B1" "${OLD}/backup_20261223_010104"

OUT=$(sh "$ADOPT" "$OLD" "$NEW" "$COMMON") || fail "adopt script exited nonzero"
case "$OUT" in
    *GECKORIUM_ADOPTED=2*GECKORIUM_SKIPPED=3*GECKORIUM_EXISTING=0*) pass "adopts verified legacy backups, sanitizes legacy extras, skips incomplete/malformed/symlink" ;;
    *) fail "unexpected adoption counts: $OUT" ;;
esac

[ -d "${NEW}/backup_20261223_010101" ] || fail "adopted backup missing"
[ -f "${NEW}/backup_20261223_010101/target_files/places.sqlite" ] || fail "adopted payload missing"
[ -d "$OLD/backup_20261223_010101" ] || fail "old backup directory must remain"
grep -q '^SCHEMA=' "${NEW}/backup_20261223_010101/manifest.txt" && fail "legacy manifest must remain legacy"
[ -f "${NEW}/backup_20261223_010105/target_files/profile/places.sqlite" ] || fail "sanitized legacy payload missing"
[ ! -e "${NEW}/backup_20261223_010105/_data_data_org.example.gecko_files_mozilla_profile_extensions" ] || fail "legacy scratch directory was adopted"
[ ! -L "${NEW}/backup_20261223_010105/target_files/profile/lock" ] || fail "legacy symlink was adopted"
[ -L "${B4}/target_files/profile/lock" ] || fail "old backup symlink must stay untouched"
[ -d "${B4}/_data_data_org.example.gecko_files_mozilla_profile_extensions" ] || fail "old scratch directory must stay untouched"
if find "$NEW" -maxdepth 1 -name '.import_*' | grep -q .; then fail "staged directory left behind"; fi
[ ! -e "${NEW}/backup_20261223_010102" ] || fail "incomplete backup adopted"
[ ! -e "${NEW}/backup_20261223_010103" ] || fail "malformed-manifest backup adopted"

# Repeated run is idempotent; existing adopted destination is not overwritten.
sleep 0.01 2>/dev/null || true
OUT2=$(sh "$ADOPT" "$OLD" "$NEW" "$COMMON") || fail "second adopt run failed"
case "$OUT2" in
    *GECKORIUM_ADOPTED=0*GECKORIUM_SKIPPED=3*GECKORIUM_EXISTING=2*) pass "repeat adoption is idempotent" ;;
    *) fail "unexpected second-run counts: $OUT2" ;;
esac

printf '\nAll Trestle import adoption tests passed\n'
