#!/bin/sh
# Regression tests for the Gecko password guard.
#
# Replacing logins.json without replacing its matching key4.db makes the
# target's saved passwords unreadable, and replacing both deletes them. The
# migration may only copy the pair when the target has no saved logins.

set -u

HERE=$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)
COMMON="${HERE}/../../main/assets/scripts/common.sh"

TMP=$(mktemp -d "${TMPDIR:-/tmp}/logins_guard.XXXXXX") || exit 1
trap 'rm -rf "$TMP"' EXIT HUP INT TERM

# Keep common.sh's load-time log line out of the real migration log.
WORK_DIR="${TMP}/work"
LOG_FILE="${WORK_DIR}/migration.log"
mkdir -p "$WORK_DIR"
# shellcheck disable=SC1090
. "$COMMON" >/dev/null 2>&1 || true

FAILS=0

expect_copy() {
    local file="$1" label="$2"
    if gecko_should_copy_logins "$file"; then
        printf 'ok   %s: copy allowed\n' "$label"
    else
        printf 'FAIL %s: expected copy, got preserve\n' "$label"
        FAILS=$((FAILS + 1))
    fi
}

expect_preserve() {
    local file="$1" label="$2"
    if gecko_should_copy_logins "$file"; then
        printf 'FAIL %s: expected preserve, got copy\n' "$label"
        FAILS=$((FAILS + 1))
    else
        printf 'ok   %s: target preserved\n' "$label"
    fi
}

printf '%s\n' '{"nextId":1,"logins":[],"potentiallyVulnerablePasswords":[]}' \
    > "$TMP/empty.json"
expect_copy "$TMP/empty.json" "empty logins.json"

printf '%s\n' '{"nextId":2,"logins":[{"hostname":"https://example.com","id":1}],"potentiallyVulnerablePasswords":[]}' \
    > "$TMP/full.json"
expect_preserve "$TMP/full.json" "saved login"

printf '%s\n' '{"nextId":2,' '"logins": [' '  {"hostname":"https://example.com","id":1}' ']}' \
    > "$TMP/pretty.json"
expect_preserve "$TMP/pretty.json" "pretty-printed saved login"

# A missing target file must allow the copy; this is the fresh-profile case.
expect_copy "$TMP/does-not-exist.json" "missing logins.json"

# Be conservative: a truncated file that still contains a login object must
# not be overwritten.
printf '%s\n' '{"nextId":2,"logins":[{"hostname":"https://example.com"' \
    > "$TMP/truncated.json"
expect_preserve "$TMP/truncated.json" "truncated non-empty file"

# ------------------------------------------------------------------
# Copy behaviour: the pair moves together or not at all.
# ------------------------------------------------------------------

# 1. Fresh target: both files (and key4 sidecars) are copied.
mkdir -p "$TMP/src_fresh" "$TMP/dst_fresh"
printf '%s\n' '{"nextId":2,"logins":[{"hostname":"https://source.example","id":1}]}' \
    > "$TMP/src_fresh/logins.json"
printf '%s\n' 'source-key4' > "$TMP/src_fresh/key4.db"
printf '%s\n' 'source-key4-wal' > "$TMP/src_fresh/key4.db-wal"
if gecko_copy_logins_if_safe \
    "$TMP/src_fresh/logins.json" "$TMP/src_fresh/key4.db" \
    "$TMP/dst_fresh/logins.json" "$TMP/dst_fresh/key4.db"; then
    if cmp -s "$TMP/src_fresh/logins.json" "$TMP/dst_fresh/logins.json" &&
        cmp -s "$TMP/src_fresh/key4.db" "$TMP/dst_fresh/key4.db" &&
        cmp -s "$TMP/src_fresh/key4.db-wal" "$TMP/dst_fresh/key4.db-wal"; then
        printf 'ok   fresh target: logins.json + key4.db copied\n'
    else
        printf 'FAIL fresh target: copied files differ from source\n'
        FAILS=$((FAILS + 1))
    fi
else
    printf 'FAIL fresh target: copy refused\n'
    FAILS=$((FAILS + 1))
fi

# 2. Target already has a login: both target files stay byte-identical and
#    the warning tells the user what happened.
mkdir -p "$TMP/src_full" "$TMP/dst_full"
printf '%s\n' '{"nextId":2,"logins":[{"hostname":"https://source.example","id":1}]}' \
    > "$TMP/src_full/logins.json"
printf '%s\n' 'source-key4' > "$TMP/src_full/key4.db"
printf '%s\n' '{"nextId":2,"logins":[{"hostname":"https://target.example","id":9}]}' \
    > "$TMP/dst_full/logins.json"
printf '%s\n' 'target-key4' > "$TMP/dst_full/key4.db"
cp "$TMP/dst_full/logins.json" "$TMP/expected_logins.json"
cp "$TMP/dst_full/key4.db" "$TMP/expected_key4.db"
if OUT=$(gecko_copy_logins_if_safe \
    "$TMP/src_full/logins.json" "$TMP/src_full/key4.db" \
    "$TMP/dst_full/logins.json" "$TMP/dst_full/key4.db" 2>&1); then
    printf 'FAIL full target: copy should have been refused\n'
    FAILS=$((FAILS + 1))
else
    if cmp -s "$TMP/expected_logins.json" "$TMP/dst_full/logins.json" &&
        cmp -s "$TMP/expected_key4.db" "$TMP/dst_full/key4.db"; then
        printf 'ok   full target: both password files preserved\n'
    else
        printf 'FAIL full target: a password file changed\n'
        FAILS=$((FAILS + 1))
    fi
    case "$OUT" in
        *"target passwords preserved"*)
            printf 'ok   full target: warning explains the skip\n'
            ;;
        *)
            printf 'FAIL full target: warning missing\n'
            FAILS=$((FAILS + 1))
            ;;
    esac
fi

# 3. Source pair is incomplete: never leave a logins.json that key4.db
#    cannot decrypt.
mkdir -p "$TMP/src_broken"
printf '%s\n' '{"nextId":2,"logins":[{"hostname":"https://source.example","id":1}]}' \
    > "$TMP/src_broken/logins.json"
if gecko_copy_logins_if_safe \
    "$TMP/src_broken/logins.json" "$TMP/src_broken/key4.db" \
    "$TMP/dst_broken/logins.json" "$TMP/dst_broken/key4.db"; then
    printf 'FAIL incomplete source: copy should have been refused\n'
    FAILS=$((FAILS + 1))
elif [ -e "$TMP/dst_broken/logins.json" ]; then
    printf 'FAIL incomplete source: logins.json was copied without key4.db\n'
    FAILS=$((FAILS + 1))
else
    printf 'ok   incomplete source: nothing copied\n'
fi

if [ "$FAILS" -ne 0 ]; then
    printf '\n%d password-guard test(s) failed\n' "$FAILS" >&2
    exit 1
fi
printf '\nAll password-guard tests passed\n'
