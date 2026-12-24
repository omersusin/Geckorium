#!/bin/sh
# Verifies that exported root workspace logs and journals redact URLs, tokens,
# emails and storage paths while staying root-private.

set -u

HERE=$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)
COMMON="${HERE}/../../main/assets/scripts/common.sh"

TMP=$(mktemp -d "${TMPDIR:-/tmp}/log_redaction.XXXXXX") || exit 1
trap 'rm -rf "$TMP"' EXIT HUP INT TERM

WORK_DIR="${TMP}/work"
LOG_FILE="${WORK_DIR}/migration.log"
JOURNAL_FILE="${WORK_DIR}/journal.tsv"
mkdir -p "$WORK_DIR"

# shellcheck disable=SC1090
. "$COMMON" >/dev/null 2>&1 || true

FAILS=0
FAILED_TESTS=""
pass() { printf 'ok   %s\n' "$1"; }
fail() { printf 'FAIL %s\n' "$1"; FAILS=$((FAILS + 1)); FAILED_TESTS="$FAILED_TESTS\n  $1"; }

if log_init rollback >/dev/null 2>&1; then
    pass "log_init creates workspace log"
else
    fail "log_init creates workspace log"
fi

log_info "Open https://example.com/private?token=secret password=hunter2 admin@example.com"
log_info "Saved file /storage/emulated/0/Download/private.txt"
log_warn "plain warning kept"
journal_append "$(printf 'NOTE\t%s' "$(date +%s 2>/dev/null || echo 0)")"
journal_append "URL https://example.com/a?token=secret admin@example.com"
export_log

if grep -q '^\[INFO\] Open \[url\]' "$LOG_FILE"; then
    pass "URL path and query are redacted in log"
else
    fail "URL path and query are redacted in log"
fi
if grep -q '\[email\]' "$LOG_FILE"; then
    pass "email is redacted in log"
else
    fail "email is redacted in log"
fi
if grep -q '\[path\]' "$LOG_FILE"; then
    pass "shared storage path is redacted in log"
else
    fail "shared storage path is redacted in log"
fi
if grep -q 'plain warning kept' "$LOG_FILE"; then
    pass "ordinary log line is preserved"
else
    fail "ordinary log line is preserved"
fi
if grep -qE 'secret|hunter2|example.com/private|admin@example.com|storage/emulated' "$LOG_FILE"; then
    fail "sensitive material removed from log: $(cat "$LOG_FILE")"
else
    pass "sensitive material removed from log"
fi
if grep -qE 'secret|admin@example.com' "$JOURNAL_FILE"; then
    fail "sensitive material removed from journal: $(cat "$JOURNAL_FILE")"
else
    pass "sensitive material removed from journal"
fi
if [ "$(stat -c '%a' "$LOG_FILE" 2>/dev/null)" = "600" ]; then
    pass "log stays root-private 0600"
else
    fail "log stays root-private 0600"
fi
if [ "$(stat -c '%a' "$JOURNAL_FILE" 2>/dev/null)" = "600" ]; then
    pass "journal stays root-private 0600"
else
    fail "journal stays root-private 0600"
fi

if [ "$FAILS" -ne 0 ]; then
    printf '\n%d log redaction test(s) failed%s\n' "$FAILS" "$FAILED_TESTS" >&2
    exit 1
fi
printf '\nAll log redaction tests passed\n'
