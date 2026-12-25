#!/bin/sh
# Tests of backups, rollback and the jobs of work.sh. They run the real
# scripts. Commands that only Android or only root has are replaced by stubs.

set -u

HERE=$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)
COMMON="${HERE}/../../main/assets/scripts/common.sh"
SCRIPTS="${HERE}/../../main/assets/scripts"

TMP=$(mktemp -d "${TMPDIR:-/tmp}/protocol_backup.XXXXXX") || exit 1
trap 'rm -rf "$TMP"' EXIT HUP INT TERM

WORK_DIR="${TMP}/work"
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
chown() { return 0; }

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

# --- 4. The backup holds every part that a transfer changes ----------------
part_target() {
    data="$1"
    rm -rf "$data"
    mkdir -p "${data}/app_chrome/Default" "${data}/shared_prefs"
    printf 'history-old' > "${data}/app_chrome/Default/History"
    printf 'state-old' > "${data}/app_chrome/Local State"
    printf 'prefs-old' > "${data}/shared_prefs/app_preferences.xml"
}
PART_DATA="${TMP}/part_data"
part_target "$PART_DATA"
WORK_DIR="${TMP}/part_work"
if PART_BACKUP=$(make_backup CHROMIUM org.example.chrome "${PART_DATA}/app_chrome/Default" \
    "$PART_DATA" "${PART_DATA}/app_chrome" profile 2>/dev/null) &&
    [ -f "${PART_BACKUP}/target_original_profile/History" ] &&
    [ -f "${PART_BACKUP}/target_local_state/Local State" ] &&
    [ -f "${PART_BACKUP}/target_shared_prefs/app_preferences.xml" ]; then
    pass "chromium backup holds profile, Local State and settings"
else
    fail "chromium backup holds profile, Local State and settings"
fi
if grep -qx 'ABSENT=app_tabs' "${PART_BACKUP}/manifest.txt"; then
    pass "a folder that does not exist yet is named in the manifest"
else
    fail "a folder that does not exist yet is named in the manifest"
fi
# A transfer changes all of it and creates the missing folder.
printf 'history-new' > "${PART_DATA}/app_chrome/Default/History"
printf 'prefs-new' > "${PART_DATA}/shared_prefs/app_preferences.xml"
mkdir -p "${PART_DATA}/app_tabs/0"
printf 'tabs-new' > "${PART_DATA}/app_tabs/0/tab_state0"
if ( SKIP_SAFETY_BACKUP=1; perform_rollback "$PART_BACKUP" ) >/dev/null 2>&1 &&
    [ "$(cat "${PART_DATA}/app_chrome/Default/History")" = "history-old" ] &&
    [ "$(cat "${PART_DATA}/shared_prefs/app_preferences.xml")" = "prefs-old" ] &&
    [ ! -e "${PART_DATA}/app_tabs" ]; then
    pass "rollback restores every part and removes what is new"
else
    fail "rollback restores every part and removes what is new"
fi
if [ -z "$(find "$WORK_DIR" -maxdepth 1 -name '*_safety' 2>/dev/null)" ]; then
    pass "undoing an own transfer makes no safety backup"
else
    fail "undoing an own transfer makes no safety backup"
fi
touch "${WORK_DIR}/cancel_requested"
if ! make_backup CHROMIUM org.example.chrome "${PART_DATA}/app_chrome/Default" \
    "$PART_DATA" "${PART_DATA}/app_chrome" profile >/dev/null 2>&1 &&
    [ "$(find "$WORK_DIR" -maxdepth 1 -name 'backup_*' | wc -l | tr -d ' ')" -eq 1 ]; then
    pass "a cancelled backup leaves nothing behind"
else
    fail "a cancelled backup leaves nothing behind"
fi
rm -f "${WORK_DIR}/cancel_requested"

# replace_path never leaves half a file
SWAP="${TMP}/swap"
mkdir -p "${SWAP}/from/inner" "${SWAP}/to"
printf 'new' > "${SWAP}/from/inner/a"
printf 'old' > "${SWAP}/to/b"
if replace_path "${SWAP}/from" "${SWAP}/to" && [ -f "${SWAP}/to/inner/a" ] && [ ! -e "${SWAP}/to/b" ] &&
    [ "$(ls "$SWAP" | wc -l | tr -d ' ')" -eq 2 ]; then
    pass "replace_path swaps a folder and cleans up"
else
    fail "replace_path swaps a folder and cleans up"
fi
if ! replace_path "${SWAP}/missing" "${SWAP}/to" && [ -f "${SWAP}/to/inner/a" ]; then
    pass "replace_path keeps the old folder when there is nothing to copy"
else
    fail "replace_path keeps the old folder when there is nothing to copy"
fi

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

# --- 5. rollback.sh from the command line (root comes from stubs) ----------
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
cat > "${STUB_BIN}/restorecon" <<'STUB'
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
    ( WORK_DIR="${root}/work" BACKUP_DIR="$bk" HASH_MODE=full; mkdir -p "${root}/work"; \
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
( WORK_DIR="${CLI3}/work" BACKUP_DIR="$CLI3_BK"; HASH_MODE=full; \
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
( WORK_DIR="${CLI4}/work" BACKUP_DIR="$CLI4_BK"; HASH_MODE=full; \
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

# --- 6. work.sh -------------------------------------------------------------
run_work() {
    PATH="$STUB_BIN:$PATH" WORK_DIR="${TMP}/w6" GECKORIUM_ALLOWED_TARGET_ROOT="$TMP" \
        sh "$SCRIPTS/work.sh" "$@" >"${TMP}/w6_out.txt" 2>"${TMP}/w6_err.txt"
    CLI_RC=$?
}
event_id() { awk -F '\t' -v code="$1" '$4 == code && $7 == "OK" { print $6 }' "${TMP}/w6_out.txt"; }

W6="${TMP}/w6_data"
part_target "$W6"
run_work backup CHROMIUM org.example.chrome "${W6}/app_chrome/Default" "$W6" "${W6}/app_chrome" profile
W6_BACKUP=$(event_id BACKUP)
if [ "$CLI_RC" -eq 0 ] && [ -f "${W6_BACKUP}/COMPLETE" ] &&
    check_protocol_stdout "${TMP}/w6_out.txt" COMPLETE; then
    pass "work.sh backup tells the app where the backup is"
else
    fail "work.sh backup tells the app where the backup is (rc=$CLI_RC)"
fi
run_work backup CHROMIUM 'org.example.chrome;reboot' "${W6}/app_chrome/Default" "$W6" "${W6}/app_chrome" profile
if [ "$CLI_RC" -eq 20 ] && [ "$(find "${TMP}/w6" -maxdepth 1 -name 'backup_*' | wc -l | tr -d ' ')" -eq 1 ]; then
    pass "work.sh backup refuses a wrong package name"
else
    fail "work.sh backup refuses a wrong package name (rc=$CLI_RC)"
fi

FROM="${TMP}/w6_from"
TO="${TMP}/w6_to"
SITE='https+++www.example.com^partitionKey=%28https%2Cexample.com%29'
mkdir -p "${FROM}/${SITE}/ls" "${FROM}/with space" "${TO}/files"
printf 'one' > "${FROM}/${SITE}/ls/data.sqlite"
printf 'two' > "${FROM}/with space/it's"
printf 'keep' > "${TO}/files/keep"
{
    printf '%s\t%s\t%s\n' "${FROM}/${SITE}" "${TO}/files/storage/default/${SITE}" "site 1"
    printf '%s\t%s\t%s\n' "${FROM}/missing" "${TO}/files/keep" "site 2"
    printf '%s\t%s\t%s\n' "${FROM}/with space" "${TO}/files/with space" "site 3"
} > "${TMP}/w6_list"
run_work copy "${TMP}/w6_list" 12345
if [ "$CLI_RC" -eq 10 ] && [ "$(event_id COPY | wc -l | tr -d ' ')" -eq 2 ] &&
    [ "$(cat "${TO}/files/storage/default/${SITE}/ls/data.sqlite")" = "one" ] &&
    [ "$(cat "${TO}/files/with space/it's")" = "two" ]; then
    pass "work.sh copy handles odd names and goes on after an error"
else
    fail "work.sh copy handles odd names and goes on after an error (rc=$CLI_RC)"
fi
if [ "$(cat "${TO}/files/keep")" = "keep" ]; then
    pass "work.sh copy keeps the old file when an item fails"
else
    fail "work.sh copy keeps the old file when an item fails"
fi
if [ "$(stat -c '%a' "${TO}/files/storage")" = "700" ] &&
    [ "$(stat -c '%a' "${TO}/files/storage/default/${SITE}/ls/data.sqlite")" = "600" ]; then
    pass "work.sh copy hands over new parent folders too"
else
    fail "work.sh copy hands over new parent folders too"
fi
if grep -q 'example' "${TMP}/w6_out.txt" "${TMP}/w6_err.txt"; then
    fail "names of websites stay out of events and log"
else
    pass "names of websites stay out of events and log"
fi
touch "${TMP}/w6/cancel_requested"
run_work copy "${TMP}/w6_list" 12345
if [ "$CLI_RC" -eq 30 ] && [ -z "$(event_id COPY)" ]; then
    pass "work.sh copy stops when the user presses Stop"
else
    fail "work.sh copy stops when the user presses Stop (rc=$CLI_RC)"
fi
rm -f "${TMP}/w6/cancel_requested"

if [ "$FAILS" -ne 0 ]; then
    printf '\n%d protocol/backup test(s) failed:%b\n' "$FAILS" "$FAILED_TESTS" >&2
    exit 1
fi
printf '\nAll protocol and backup tests passed\n'
