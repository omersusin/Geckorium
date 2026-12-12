#!/bin/sh
# Regression tests for the Gecko password guard.
#
# Replacing logins.json without replacing its matching key4.db makes the
# target's saved passwords unreadable, and replacing both deletes them. The
# migration may only copy the pair when the target has no saved logins.

set -u

HERE=$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)
COMMON="${HERE}/../../main/assets/scripts/common.sh"

# common.sh logs at load time; suppress it and do not fail the test when
# /data/local/tmp is not writable (the functions are still defined).
# shellcheck disable=SC1090
. "$COMMON" >/dev/null 2>&1 || true

TMP=$(mktemp -d "${TMPDIR:-/tmp}/logins_guard.XXXXXX") || exit 1
trap 'rm -rf "$TMP"' EXIT HUP INT TERM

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

if [ "$FAILS" -ne 0 ]; then
    printf '\n%d password-guard test(s) failed\n' "$FAILS" >&2
    exit 1
fi
printf '\nAll password-guard tests passed\n'
