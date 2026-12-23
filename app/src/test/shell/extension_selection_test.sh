#!/bin/sh
# Regression tests for per-extension selection filtering in common.sh.

set -u

HERE=$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)
COMMON="${HERE}/../../main/assets/scripts/common.sh"

TMP=$(mktemp -d "${TMPDIR:-/tmp}/extension_selection.XXXXXX") || exit 1
trap 'rm -rf "$TMP"' EXIT HUP INT TERM

WORK_DIR="${TMP}/work"
LOG_FILE="${WORK_DIR}/migration.log"
EXTENSION_SELECTION_FILE="${WORK_DIR}/extension_selection.tsv"
mkdir -p "$WORK_DIR"
# shellcheck disable=SC1090
. "$COMMON" >/dev/null 2>&1 || true

FAILS=0
check() {
    label="$1"; expected="$2"; shift 2
    if "$@"; then
        actual=0
    else
        actual=1
    fi
    if [ "$actual" = "$expected" ]; then
        printf 'ok   %s\n' "$label"
    else
        printf 'FAIL %s\n' "$label"
        FAILS=$((FAILS + 1))
    fi
}

# No selection file means every extension is selected.
check "missing file selects all" 0 extension_selected "anything@example"

printf 'MODE=include\nID=keep@example\n' > "$EXTENSION_SELECTION_FILE"
check "include mode keeps listed extension" 0 extension_selected "keep@example"
check "include mode skips unlisted extension" 1 extension_selected "other@example"

printf 'MODE=exclude\nID=skip@example\n' > "$EXTENSION_SELECTION_FILE"
check "exclude mode selects unlisted extension" 0 extension_selected "keep@example"
check "exclude mode skips listed extension" 1 extension_selected "skip@example"

rm -f "$EXTENSION_SELECTION_FILE"
check "removed file selects all" 0 extension_selected "anything@example"

if [ "$FAILS" -ne 0 ]; then
    printf '\n%d extension selection test(s) failed\n' "$FAILS" >&2
    exit 1
fi
printf '\nAll extension selection tests passed\n'
