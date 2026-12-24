#!/bin/sh
# Regression tests for backup v2 verification, safety backups, protocol events,
# exit codes, cancellation/fail-fast and standalone rollback selection.

set -u

HERE=$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)
COMMON="${HERE}/../../main/assets/scripts/common.sh"
SCRIPTS="${HERE}/../../main/assets/scripts"

TMP=$(mktemp -d "${TMPDIR:-/tmp}/protocol_backup.XXXXXX") || exit 1
trap 'rm -rf "$TMP"' EXIT HUP INT TERM

WORK_DIR="${TMP}/work"
LOG_FILE="${WORK_DIR}/migration.log"
mkdir -p "$WORK_DIR"
GECKORIUM_ALLOWED_TARGET_ROOT="$TMP"
export GECKORIUM_ALLOWED_TARGET_ROOT

# shellcheck disable=SC1090
. "$COMMON" >/dev/null 2>&1 || true

FAILS=0
FAILED_TESTS=""
pass() { printf 'ok   %s\n' "$1"; }
fail() { printf 'FAIL %s\n' "$1"; FAILS=$((FAILS + 1)); FAILED_TESTS="$FAILED_TESTS\n  $1"; }
expect_ok() {
    label="$1"; shift
    if "$@" >/dev/null 2>&1; then pass "$label"; else fail "$label"; fi
}
expect_fail() {
    label="$1"; shift
    if "$@" >/dev/null 2>&1; then fail "$label"; else pass "$label"; fi
}

# In-process rollback helpers (standalone CLI tests use PATH stubs instead).
stop_pkg() { return 0; }
get_uid() { echo 12345; }
fix_perms() { return 0; }

make_v2_backup() {
    dir="$1" pkg="$2" engine="$3" profile="$4" data="$5" base="$6" kind="$7"
    mkdir -p "$dir"
    ( BACKUP_DIR="$dir"; HASH_MODE=full; save_manifest \
        "$pkg" "$engine" "$profile" "$data" "$base" "$kind" ) >/dev/null 2>&1
}

clone_backup() {
    src="$1" dst="$2"
    rm -rf "$dst"
    cp -a "$src" "$dst"
    base=$(basename "$dst")
    sed -i "s/^BACKUP_ID=.*/BACKUP_ID=${base}/" "${dst}/manifest.txt"
}

# --- 1. Backup manifest v2 + hashes ----------------------------------------
B1="${WORK_DIR}/backup_20200101_010101"
mkdir -p "${B1}/target_files" "${B1}/target_shared_prefs"
printf 'abc' > "${B1}/target_files/places.sqlite"
printf 'defgh' > "${B1}/target_shared_prefs/prefs.xml"
mkbackup_ok=0
if ( BACKUP_DIR="$B1"; HASH_MODE=full; save_manifest \
    org.example.gecko GECKO "${TMP}/data_acc/files/mozilla/profile" \
    "${TMP}/data_acc" "" files ) >/dev/null 2>&1; then
    mkbackup_ok=1
fi
if [ "$mkbackup_ok" = "1" ]; then pass "v2 manifest saved"; else fail "v2 manifest saved"; fi
if grep -qx 'SCHEMA=GECKORIUM_BACKUP_V2' "${B1}/manifest.txt" &&
    grep -qx 'BACKUP_ID=backup_20200101_010101' "${B1}/manifest.txt" &&
    grep -qx 'FILE_COUNT=2' "${B1}/manifest.txt" &&
    grep -qx 'TOTAL_BYTES=8' "${B1}/manifest.txt" &&
    [ "$(grep -c '^FILE	' "${B1}/manifest.txt")" -eq 2 ] &&
    grep -Eq '^FILE	target_files/places\.sqlite	3	[0-9a-f]{64}$' "${B1}/manifest.txt"; then
    pass "v2 manifest fields and full SHA-256 entries"
else
    fail "v2 manifest fields and full SHA-256 entries"
fi
expect_ok "v2 backup verifies cleanly" verify_backup_dir "$B1"

B1_SIZE="${WORK_DIR}/backup_20200101_010102"
clone_backup "$B1" "$B1_SIZE"
printf 'abcXXX' > "${B1_SIZE}/target_files/places.sqlite"
expect_fail "tampered payload size/bytes rejected" verify_backup_dir "$B1_SIZE"

B1_HASH="${WORK_DIR}/backup_20200101_010103"
clone_backup "$B1" "$B1_HASH"
printf 'abd' > "${B1_HASH}/target_files/places.sqlite"
expect_fail "tampered payload hash rejected" verify_backup_dir "$B1_HASH"

B1_LINK="${WORK_DIR}/backup_20200101_010104"
clone_backup "$B1" "$B1_LINK"
ln -s places.sqlite "${B1_LINK}/target_files/extra_link"
expect_fail "symlink inside backup rejected" verify_backup_dir "$B1_LINK"

SANITIZE_TREE="${WORK_DIR}/sanitize_tree"
mkdir -p "${SANITIZE_TREE}/target_files/profile"
printf 'payload' > "${SANITIZE_TREE}/target_files/profile/places.sqlite"
ln -s '127.0.0.1:+1234' "${SANITIZE_TREE}/target_files/profile/lock"
SANITIZE_OK=0
if sanitize_backup_tree "$SANITIZE_TREE" &&
    [ -f "${SANITIZE_TREE}/target_files/profile/places.sqlite" ] &&
    [ ! -L "${SANITIZE_TREE}/target_files/profile/lock" ] &&
    [ ! -e "${SANITIZE_TREE}/target_files/profile/lock" ]; then
    SANITIZE_OK=1
fi
if [ "$SANITIZE_OK" = "1" ]; then
    pass "backup tree sanitation removes ephemeral symlinks"
else
    fail "backup tree sanitation removes ephemeral symlinks"
fi

B1_EXTRA="${WORK_DIR}/backup_20200101_010105"
clone_backup "$B1" "$B1_EXTRA"
printf 'extra' > "${B1_EXTRA}/target_files/extra.sqlite"
expect_fail "unlisted payload file rejected by counts" verify_backup_dir "$B1_EXTRA"

B1_NOCOMPLETE="${WORK_DIR}/backup_20200101_010106"
clone_backup "$B1" "$B1_NOCOMPLETE"
rm -f "${B1_NOCOMPLETE}/COMPLETE"
expect_fail "missing COMPLETE marker rejected" verify_backup_dir "$B1_NOCOMPLETE"

B1_LINKDIR="${WORK_DIR}/backup_20200101_010107"
ln -s "$B1" "$B1_LINKDIR"
expect_fail "backup directory symlink rejected" verify_backup_dir "$B1_LINKDIR"

B1_ROOT="${WORK_DIR}/backup_20200101_010108"
clone_backup "$B1" "$B1_ROOT"
sed -i "s#^TARGET_PROFILE=.*#TARGET_PROFILE=/data/user/0/org.example.gecko/files/mozilla/profile#" \
    "${B1_ROOT}/manifest.txt"
expect_fail "target path outside allowed root rejected" verify_backup_dir "$B1_ROOT"

B1_TRAV="${WORK_DIR}/backup_20200101_010109"
clone_backup "$B1" "$B1_TRAV"
sed -i "s#^TARGET_PROFILE=.*#TARGET_PROFILE=${TMP}/data/../evil#" \
    "${B1_TRAV}/manifest.txt"
expect_fail "manifest traversal path rejected" verify_backup_dir "$B1_TRAV"

B1_SCHEMA="${WORK_DIR}/backup_20200101_010110"
clone_backup "$B1" "$B1_SCHEMA"
sed -i "s/^SCHEMA=.*/SCHEMA=GECKORIUM_BACKUP_V1/" "${B1_SCHEMA}/manifest.txt"
expect_fail "unsupported schema rejected" verify_backup_dir "$B1_SCHEMA"

B1_64="${WORK_DIR}/backup_20200101_010111"
clone_backup "$B1" "$B1_64"
sed -i "s/^CREATED_AT_MS=.*/CREATED_AT_MS=1798112049000/" "${B1_64}/manifest.txt"
expect_ok "64-bit creation timestamp accepted" verify_backup_dir "$B1_64"

B1_ZERO="${WORK_DIR}/backup_20200101_010112"
clone_backup "$B1" "$B1_ZERO"
sed -i "s/^CREATED_AT_MS=.*/CREATED_AT_MS=0/" "${B1_ZERO}/manifest.txt"
expect_fail "zero creation timestamp rejected" verify_backup_dir "$B1_ZERO"

B1_ZERO_PAD="${WORK_DIR}/backup_20200101_010113"
clone_backup "$B1" "$B1_ZERO_PAD"
sed -i "s/^CREATED_AT_MS=.*/CREATED_AT_MS=01798112049000/" "${B1_ZERO_PAD}/manifest.txt"
expect_fail "leading-zero creation timestamp rejected" verify_backup_dir "$B1_ZERO_PAD"

B1_LEGACY="${WORK_DIR}/backup_20200101_010111"
clone_backup "$B1" "$B1_LEGACY"
sed -i "s/^SCHEMA=GECKORIUM_BACKUP_V2$/SCHEMA=TRESTLE_BACKUP_V2/" "${B1_LEGACY}/manifest.txt"
expect_ok "legacy Trestle v2 manifest verifies" verify_backup_dir "$B1_LEGACY"

# --- 2. Verified rollback creates a pre-rollback safety backup -------------
SAFE_DATA="${TMP}/safe_data"
SAFE_PROFILE="${SAFE_DATA}/files/mozilla/profile"
mkdir -p "${SAFE_DATA}/files" "${SAFE_DATA}/shared_prefs"
printf 'old-target' > "${SAFE_DATA}/files/places.sqlite"
printf 'old-prefs' > "${SAFE_DATA}/shared_prefs/prefs.xml"
ROLL_WORK="${TMP}/roll_work"
mkdir -p "$ROLL_WORK"
WORK_DIR="$ROLL_WORK"
ROLL_BACKUP="${ROLL_WORK}/backup_20200101_020202"
mkdir -p "${ROLL_BACKUP}/target_files" "${ROLL_BACKUP}/target_shared_prefs"
printf 'restored-target' > "${ROLL_BACKUP}/target_files/places.sqlite"
printf 'restored-prefs' > "${ROLL_BACKUP}/target_shared_prefs/prefs.xml"
( BACKUP_DIR="$ROLL_BACKUP"; HASH_MODE=full; save_manifest \
    org.example.gecko GECKO "$SAFE_PROFILE" "$SAFE_DATA" "" files ) >/dev/null 2>&1
SAFETY_BACKUP_DIR=""
if perform_rollback "$ROLL_BACKUP" >/dev/null 2>&1; then
    pass "verified rollback succeeds"
else
    fail "verified rollback succeeds"
fi
if [ "$(cat "${SAFE_DATA}/files/places.sqlite" 2>/dev/null)" = "restored-target" ] &&
    [ "$(cat "${SAFE_DATA}/shared_prefs/prefs.xml" 2>/dev/null)" = "restored-prefs" ]; then
    pass "rollback restored files and shared_prefs"
else
    fail "rollback restored files and shared_prefs"
fi
if [ -n "$SAFETY_BACKUP_DIR" ] &&
    [ "$(cat "${SAFETY_BACKUP_DIR}/target_files/places.sqlite" 2>/dev/null)" = "old-target" ] &&
    [ "$(cat "${SAFETY_BACKUP_DIR}/target_shared_prefs/prefs.xml" 2>/dev/null)" = "old-prefs" ]; then
    pass "pre-rollback safety backup preserved current target"
else
    fail "pre-rollback safety backup preserved current target"
fi
verify_backup_dir "$SAFETY_BACKUP_DIR" >/dev/null 2>&1 \
    && pass "safety backup verifies as v2" || fail "safety backup verifies as v2"

# --- 3. log_init collision and atomic backup allocation --------------------
(
    WORK_DIR="${TMP}/collide_work"
    mkdir -p "${WORK_DIR}/backup_20200101_030303"
    date() { echo "20200101_030303"; }
    sleep() { :; }
    if allocate_backup_dir >/dev/null 2>&1; then
        exit 1
    fi
    [ -d "${WORK_DIR}/backup_20200101_030303" ]
) && pass "allocate_backup_dir refuses to reuse existing backup" \
  || fail "allocate_backup_dir refuses to reuse existing backup"

# --- 4. Protocol lifecycle, journal and exit codes -------------------------
HELPER="${TMP}/protocol_helper.sh"
cat > "$HELPER" <<'HELPER_EOF'
#!/bin/sh
. "$COMMON_SH"
stop_pkg() { return 0; }
get_uid() { [ "${FAIL_PERMS:-0}" = "1" ] && return 0; echo 12345; }
fix_perms() { return 0; }

log_init >/dev/null 2>&1 || exit 99
BACKUP_DIR="${FIXTURE_BACKUP:-}"
protocol_init "GECKO"
case "${SCENARIO:-}" in
    validate)
        log_info "PHASE 0: DISCOVERY"
        log_error "missing profile"
        protocol_finish 20 "VALIDATION_FAILED"
        ;;
    failfast)
        log_info "PHASE 0: DISCOVERY"
        journal_set_backup "$BACKUP_DIR"
        mark_target_changed
        printf 'copy error' > "${ERROR_MARKER}"
        protocol_item_failed "FILE" "places" 0
        protocol_finish 0 "COMPLETE"
        ;;
    partial)
        log_info "PHASE 0: DISCOVERY"
        log_error "non fatal item error"
        protocol_finish 10 "PARTIAL"
        ;;
    cancel_before)
        touch "${WORK_DIR}/cancel_requested"
        check_protocol_control
        protocol_finish 0 "COMPLETE"
        ;;
    cancel_after)
        journal_set_backup "$BACKUP_DIR"
        mark_target_changed
        touch "${WORK_DIR}/cancel_requested"
        check_protocol_control
        protocol_finish 0 "COMPLETE"
        ;;
    interrupted)
        mark_target_changed
        exit 0
        ;;
esac
HELPER_EOF
chmod 755 "$HELPER"

setup_protocol_fixture() {
    base="$1" work="$2"
    rm -rf "$base" "$work"
    mkdir -p "$base" "$work"
    SAFE_DATA="$base/files"
    mkdir -p "$SAFE_DATA"
    printf 'old-target' > "$SAFE_DATA/places.sqlite"
    bk="$base/backup_20200101_040404"
    mkdir -p "$bk/target_files"
    printf 'restored' > "$bk/target_files/places.sqlite"
    ( WORK_DIR="$work" LOG_FILE="$work/migration.log" BACKUP_DIR="$bk" HASH_MODE=full \
        save_manifest org.example.gecko GECKO "$base/files/mozilla/profile" \
        "$base" "" files ) >/dev/null 2>&1
    printf '%s' "$bk"
}

check_protocol_stdout() {
    file="$1" expected_status="$2"
    [ -s "$file" ] || return 1
    awk -F '\t' -v st="$expected_status" '
        NF != 8 || $1 != "EV" ||
        $2 !~ /^[0-9]+$/ || $3 !~ /^[0-9]+$/ || $8 !~ /^[0-9]+$/ ||
        $2 != NR || $4 == "" || $5 == "" || $6 == "" || $7 == "" { bad = 1 }
        $4 == "END" {
            found++
            if ($7 != st) bad = 1
        }
        END { exit !(found == 1 && !bad) }
    ' "$file"
}

# Simpler per-scenario execution helper.
run_case() {
    label="$1" scenario="$2" failfast="$3" failperms="$4"
    base="${TMP}/proto_${label}"
    rm -rf "$base"
    work="${base}/work"
    data="${base}/data/files"
    mkdir -p "$work" "$data"
    printf 'old-target' > "${data}/places.sqlite"
    bk="${base}/backup_20200101_040404"
    mkdir -p "${bk}/target_files"
    printf 'restored' > "${bk}/target_files/places.sqlite"
    ( WORK_DIR="$work" LOG_FILE="$work/migration.log" BACKUP_DIR="$bk" HASH_MODE=full \
        save_manifest org.example.gecko GECKO "${base}/data/files/mozilla/profile" \
        "${base}/data" "" files ) >/dev/null 2>&1
    out="${base}/stdout.txt"
    err="${base}/stderr.txt"
    COMMON_SH="$COMMON" WORK_DIR="$work" LOG_FILE="$work/migration.log" \
        GECKORIUM_ALLOWED_TARGET_ROOT="$TMP" FIXTURE_BACKUP="$bk" \
        SCENARIO="$scenario" FAIL_FAST="$failfast" FAIL_PERMS="$failperms" \
        sh "$HELPER" >"$out" 2>"$err"
    RC=$?
    OUT_FILE="$out"
    ERR_FILE="$err"
    LAST_BASE="$base"
    LAST_WORK="$work"
    LAST_DATA="$base/data"
    LAST_BACKUP="$bk"
}

# validation failed before target change: exit 20, END VALIDATION_FAILED
run_case validate validate 0 0
if [ "$RC" -eq 20 ] && check_protocol_stdout "$OUT_FILE" "VALIDATION_FAILED" 20; then
    pass "validation failure exits 20 with protocol END"
else
    fail "validation failure exits 20 with protocol END (rc=$RC)"
fi
if [ "$(cat "${LAST_DATA}/files/places.sqlite")" = "old-target" ]; then
    pass "validation failure leaves target untouched"
else
    fail "validation failure leaves target untouched"
fi
if awk -F '\t' '$1 == "END" && $3 == "20" { found = 1 } END { exit !found }' \
    "${LAST_WORK}/journal.tsv" 2>/dev/null; then
    pass "journal records END 20"
else
    fail "journal records END 20"
fi
if head -n 1 "${LAST_WORK}/journal.tsv" 2>/dev/null | \
    grep -q '^GECKORIUM_JOURNAL_V1'; then
    pass "journal uses new Geckorium header"
else
    fail "journal uses new Geckorium header"
fi

# fail-fast after target change: rollback restored target, exit 21
run_case failfast failfast 1 0
if [ "$RC" -eq 21 ] && check_protocol_stdout "$OUT_FILE" "ROLLED_BACK" 21; then
    pass "fail-fast rolls back and exits 21"
else
    fail "fail-fast rolls back and exits 21 (rc=$RC)"
fi
if [ "$(cat "${LAST_DATA}/files/places.sqlite")" = "restored" ]; then
    pass "fail-fast target restored from backup"
else
    fail "fail-fast target restored from backup"
fi
if awk -F '\t' '$1 == "END" && $3 == "21" { found = 1 } END { exit !found }' \
    "${LAST_WORK}/journal.tsv" 2>/dev/null; then
    pass "journal records END 21"
else
    fail "journal records END 21"
fi

# normal partial outcome: exit 10
run_case partial partial 0 0
if [ "$RC" -eq 10 ] && check_protocol_stdout "$OUT_FILE" "PARTIAL" 10; then
    pass "partial exits 10 with END PARTIAL"
else
    fail "partial exits 10 with END PARTIAL (rc=$RC)"
fi

# cancel before target change: exit 30 without touching target
run_case cancel_before cancel_before 0 0
if [ "$RC" -eq 30 ] && check_protocol_stdout "$OUT_FILE" "CANCELLED" 30; then
    pass "cancel before target change exits 30"
else
    fail "cancel before target change exits 30 (rc=$RC)"
fi
if [ "$(cat "${LAST_DATA}/files/places.sqlite")" = "old-target" ]; then
    pass "cancel before change preserves target"
else
    fail "cancel before change preserves target"
fi

# cancel after target change: rollback restored target, exit 30
run_case cancel_after cancel_after 0 0
if [ "$RC" -eq 30 ] && check_protocol_stdout "$OUT_FILE" "CANCELLED" 30; then
    pass "cancel after target change rolls back and exits 30"
else
    fail "cancel after target change rolls back and exits 30 (rc=$RC)"
fi
if [ "$(cat "${LAST_DATA}/files/places.sqlite")" = "restored" ]; then
    pass "cancel after change restored target"
else
    fail "cancel after change restored target"
fi

# cancel after target change with permission failure: rollback incomplete 31
run_case cancel_fail cancel_after 0 1
if [ "$RC" -eq 31 ] && check_protocol_stdout "$OUT_FILE" "CANCEL_ROLLBACK_INCOMPLETE" 31; then
    pass "incomplete cancel rollback exits 31"
else
    fail "incomplete cancel rollback exits 31 (rc=$RC)"
fi

# interrupted run leaves no END; next protocol_init archives it
run_case interrupted interrupted 0 0
if [ "$RC" -eq 0 ] && ! grep -q '^END' "${LAST_WORK}/journal.tsv" 2>/dev/null; then
    pass "interrupted run leaves journal without END"
else
    fail "interrupted run leaves journal without END (rc=$RC)"
fi
# A later run in the same workspace archives the interrupted journal first.
COMMON_SH="$COMMON" WORK_DIR="${LAST_WORK}" LOG_FILE="${LAST_WORK}/migration.log" \
    GECKORIUM_ALLOWED_TARGET_ROOT="$TMP" FIXTURE_BACKUP="${LAST_BACKUP}" \
    SCENARIO=validate FAIL_FAST=0 FAIL_PERMS=0 \
    sh "$HELPER" >"${LAST_BASE}/next_out.txt" 2>"${LAST_BASE}/next_err.txt"
if [ "$(find "${LAST_WORK}" -maxdepth 1 -name 'journal_interrupted_*.tsv' 2>/dev/null | wc -l | tr -d ' ')" -ge 1 ]; then
    pass "next protocol_init archives interrupted journal"
else
    fail "next protocol_init archives interrupted journal"
fi
# Verify that archived journal preserved its header and STATE lines.
if grep -lq "$(printf '^STATE\t')" "${LAST_WORK}"/journal_interrupted_*.tsv 2>/dev/null; then
    pass "archived journal preserves target-changed state"
else
    fail "archived journal preserves target-changed state"
fi

# --- 5. Standalone rollback.sh CLI (root via PATH stubs) -------------------
STUB_BIN="${TMP}/bin"
mkdir -p "$STUB_BIN"
cat > "${STUB_BIN}/id" <<'STUB'
#!/bin/sh
case "${1:-}" in
    -u) echo 0 ;;
    *) echo "uid=0(root) gid=0(root)" ;;
esac
STUB
cat > "${STUB_BIN}/dumpsys" <<'STUB'
#!/bin/sh
if [ -n "${GECKORIUM_TEST_DATA_DIR:-}" ]; then
    printf '  dataDir=%s\n' "$GECKORIUM_TEST_DATA_DIR"
fi
STUB
cat > "${STUB_BIN}/pm" <<'STUB'
#!/bin/sh
exit 0
STUB
cat > "${STUB_BIN}/chown" <<'STUB'
#!/bin/sh
exit 0
STUB
cat > "${STUB_BIN}/am" <<'STUB'
#!/bin/sh
exit 0
STUB
cat > "${STUB_BIN}/input" <<'STUB'
#!/bin/sh
exit 0
STUB
cat > "${STUB_BIN}/sleep" <<'STUB'
#!/bin/sh
exit 0
STUB
cat > "${STUB_BIN}/pidof" <<'STUB'
#!/bin/sh
exit 1
STUB
chmod 755 "$STUB_BIN"/*

make_cli_fixture() {
    root="$1" stamp="$2" old_content="$3"
    data="${root}/data"
    mkdir -p "${data}/files"
    printf '%s' "$old_content" > "${data}/files/places.sqlite"
    bk="${root}/work/backup_${stamp}"
    mkdir -p "$bk/target_files"
    printf 'cli-restored' > "$bk/target_files/places.sqlite"
    ( WORK_DIR="${root}/work" LOG_FILE="${root}/work/migration.log" \
        BACKUP_DIR="$bk" HASH_MODE=full; mkdir -p "${root}/work"; \
        save_manifest org.example.gecko GECKO "${data}/files/mozilla/profile" \
        "$data" "" files ) >/dev/null 2>&1
    printf '%s' "$bk"
}

run_cli() {
    root="$1" data_override="$2"; shift 2
    work="${root}/work"
    PATH="$STUB_BIN:$PATH" WORK_DIR="$work" GECKORIUM_ALLOWED_TARGET_ROOT="$TMP" \
        GECKORIUM_TEST_DATA_DIR="$data_override" \
        sh "$SCRIPTS/rollback.sh" "$@" >"${root}/cli_out.txt" 2>"${root}/cli_err.txt"
    CLI_RC=$?
}

CLI1="${TMP}/cli_ok"
mkdir -p "${CLI1}/work"
CLI1_BK=$(make_cli_fixture "$CLI1" 20200101_050000 "cli-old")
run_cli "$CLI1" "${CLI1}/data" "$CLI1_BK"
if [ "$CLI_RC" -eq 0 ] && check_protocol_stdout "${CLI1}/cli_out.txt" "COMPLETE" 0; then
    pass "rollback.sh success exits 0 with protocol END"
else
    fail "rollback.sh success exits 0 with protocol END (rc=$CLI_RC)"
fi
if [ "$(cat "${CLI1}/data/files/places.sqlite" 2>/dev/null)" = "cli-restored" ]; then
    pass "rollback.sh restored target"
else
    fail "rollback.sh restored target"
fi
SAFETY1=$(ls -dt "${CLI1}/work"/backup_*_safety 2>/dev/null | head -1)
if [ -n "$SAFETY1" ] && [ "$(cat "${SAFETY1}/target_files/places.sqlite" 2>/dev/null)" = "cli-old" ]; then
    pass "rollback.sh created verified safety backup"
else
    fail "rollback.sh created verified safety backup"
fi
if [ -f "${CLI1}/work/migration.log" ] &&
    [ "$(stat -c '%a' "${CLI1}/work/migration.log" 2>/dev/null)" = "600" ]; then
    pass "rollback log stays root-private 0600"
else
    fail "rollback log stays root-private 0600"
fi

# Tampered backup rejected before touching target: exit 20
CLI2="${TMP}/cli_tamper"
mkdir -p "${CLI2}/work"
CLI2_BK=$(make_cli_fixture "$CLI2" 20200101_050100 "cli-old")
printf 'cli-restored-tampered' > "${CLI2_BK}/target_files/places.sqlite"
run_cli "$CLI2" "${CLI2}/data" "$CLI2_BK"
if [ "$CLI_RC" -eq 20 ] && check_protocol_stdout "${CLI2}/cli_out.txt" "VALIDATION_FAILED" 20; then
    pass "rollback.sh rejects tampered backup with exit 20"
else
    fail "rollback.sh rejects tampered backup with exit 20 (rc=$CLI_RC)"
fi
if [ "$(cat "${CLI2}/data/files/places.sqlite" 2>/dev/null)" = "cli-old" ]; then
    pass "tampered rollback leaves target untouched"
else
    fail "tampered rollback leaves target untouched"
fi

# Symlinked target path component rejected before touching: exit 20
CLI3="${TMP}/cli_symlink"
mkdir -p "${CLI3}/work" "${CLI3}/real"
printf 'cli-old' > "${CLI3}/real/places.sqlite"
mkdir -p "${CLI3}/real/files"
mv "${CLI3}/real/places.sqlite" "${CLI3}/real/files/places.sqlite"
ln -s "${CLI3}/real" "${CLI3}/symdata"
CLI3_BK="${CLI3}/work/backup_20200101_050200"
mkdir -p "${CLI3_BK}/target_files"
printf 'cli-restored' > "${CLI3_BK}/target_files/places.sqlite"
( WORK_DIR="${CLI3}/work" LOG_FILE="${CLI3}/work/migration.log" \
    BACKUP_DIR="$CLI3_BK"; HASH_MODE=full; \
    save_manifest org.example.symlink GECKO "${CLI3}/symdata/files/mozilla/profile" \
    "${CLI3}/symdata" "" files ) >/dev/null 2>&1
run_cli "$CLI3" "${CLI3}/symdata" "$CLI3_BK"
if [ "$CLI_RC" -eq 20 ] && check_protocol_stdout "${CLI3}/cli_out.txt" "VALIDATION_FAILED" 20; then
    pass "rollback.sh rejects symlinked target component"
else
    fail "rollback.sh rejects symlinked target component (rc=$CLI_RC)"
fi
if [ "$(cat "${CLI3}/real/files/places.sqlite" 2>/dev/null)" = "cli-old" ]; then
    pass "symlink rejection leaves real target untouched"
else
    fail "symlink rejection leaves real target untouched"
fi

# Path outside allowed root rejected: exit 20
CLI4="${TMP}/cli_root"
mkdir -p "${CLI4}/work" "${CLI4}/data/files"
printf 'cli-old' > "${CLI4}/data/files/places.sqlite"
CLI4_BK="${CLI4}/work/backup_20200101_050300"
mkdir -p "${CLI4_BK}/target_files"
printf 'cli-restored' > "${CLI4_BK}/target_files/places.sqlite"
( WORK_DIR="${CLI4}/work" LOG_FILE="${CLI4}/work/migration.log" \
    BACKUP_DIR="$CLI4_BK"; HASH_MODE=full; \
    save_manifest org.example.outside GECKO "/data/user/0/org.example.outside/files/mozilla/profile" \
    "/data/user/0/org.example.outside" "" files ) >/dev/null 2>&1
run_cli "$CLI4" "${CLI4}/data" "$CLI4_BK"
if [ "$CLI_RC" -eq 20 ]; then
    pass "rollback.sh rejects backup outside allowed root"
else
    fail "rollback.sh rejects backup outside allowed root (rc=$CLI_RC)"
fi

# rollback incomplete after target touched (UID lookup fails): exit 22
CLI5="${TMP}/cli_incomplete"
mkdir -p "${CLI5}/work"
CLI5_BK=$(make_cli_fixture "$CLI5" 20200101_050400 "cli-old")
run_cli "$CLI5" "" "$CLI5_BK"
if [ "$CLI_RC" -eq 22 ] && check_protocol_stdout "${CLI5}/cli_out.txt" "ROLLBACK_INCOMPLETE" 22; then
    pass "rollback incomplete exits 22"
else
    fail "rollback incomplete exits 22 (rc=$CLI_RC)"
fi
if [ "$(cat "${CLI5}/data/files/places.sqlite" 2>/dev/null)" = "cli-restored" ]; then
    pass "incomplete rollback still restored payload before permission failure"
else
    fail "incomplete rollback still restored payload before permission failure"
fi

# latest complete backup selection skips a newer incomplete directory
CLI6="${TMP}/cli_select"
mkdir -p "${CLI6}/work"
CLI6_BK=$(make_cli_fixture "$CLI6" 20200101_050500 "cli-old")
# Newer but incomplete directory.
mkdir -p "${CLI6}/work/backup_20200101_050600/target_files"
printf 'incomplete' > "${CLI6}/work/backup_20200101_050600/target_files/places.sqlite"
sleep 1
run_cli "$CLI6" "${CLI6}/data"
if [ "$CLI_RC" -eq 0 ] && grep -q 'backup_20200101_050500' "${CLI6}/cli_err.txt" &&
    [ "$(cat "${CLI6}/data/files/places.sqlite" 2>/dev/null)" = "cli-restored" ]; then
    pass "rollback.sh selects latest complete backup, skipping incomplete"
else
    fail "rollback.sh selects latest complete backup, skipping incomplete (rc=$CLI_RC)"
fi

# No backup at all: exit 20
CLI7="${TMP}/cli_none"
mkdir -p "${CLI7}/work"
run_cli "$CLI7" ""
if [ "$CLI_RC" -eq 20 ]; then
    pass "rollback.sh with no backup exits 20"
else
    fail "rollback.sh with no backup exits 20 (rc=$CLI_RC)"
fi

if [ "$FAILS" -ne 0 ]; then
    printf '\n%d protocol/backup test(s) failed:%b\n' "$FAILS" "$FAILED_TESTS" >&2
    exit 1
fi
printf '\nAll protocol and backup tests passed\n'
