#!/bin/sh
# Regression tests for Gecko account and open-tab session transfer guards.

set -u

HERE=$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)
COMMON="${HERE}/../../main/assets/scripts/common.sh"

TMP=$(mktemp -d "${TMPDIR:-/tmp}/gecko_transfer.XXXXXX") || exit 1
trap 'rm -rf "$TMP"' EXIT HUP INT TERM

WORK_DIR="${TMP}/work"
LOG_FILE="${WORK_DIR}/migration.log"
mkdir -p "$WORK_DIR"
# shellcheck disable=SC1090
. "$COMMON" >/dev/null 2>&1 || true

FAILS=0

expect_ok() {
    label="$1"
    shift
    if "$@"; then
        printf 'ok   %s\n' "$label"
    else
        printf 'FAIL %s: expected success\n' "$label"
        FAILS=$((FAILS + 1))
    fi
}

expect_fail() {
    label="$1"
    shift
    if "$@"; then
        printf 'FAIL %s: expected refusal\n' "$label"
        FAILS=$((FAILS + 1))
    else
        printf 'ok   %s\n' "$label"
    fi
}

# --- Firefox Account state detection -------------------------------------
cat > "$TMP/fxa-live.xml" <<'EOF'
<?xml version='1.0' encoding='utf-8' standalone='yes' ?>
<map>
    <string name="fxaState">{&quot;email&quot;:&quot;user@example.com&quot;}</string>
</map>
EOF
cat > "$TMP/fxa-empty.xml" <<'EOF'
<?xml version='1.0' encoding='utf-8' standalone='yes' ?>
<map>
    <string name="fxaState" />
</map>
EOF
cat > "$TMP/fxa-empty-map.xml" <<'EOF'
<?xml version='1.0' encoding='utf-8' standalone='yes' ?>
<map />
EOF
cat > "$TMP/fxa-empty-pair.xml" <<'EOF'
<?xml version='1.0' encoding='utf-8' standalone='yes' ?>
<map>
    <string name="fxaState"></string>
</map>
EOF
cat > "$TMP/fxa-padded.xml" <<'EOF'
<?xml version='1.0' encoding='utf-8' standalone='yes' ?>
<map>
    <string name="fxaState">  {&quot;email&quot;:&quot;user@example.com&quot;}  </string>
</map>
EOF
expect_ok "plaintext fxaState is transferable state" gecko_fxa_state_present "$TMP/fxa-live.xml"
expect_ok "plaintext fxaState with surrounding whitespace is transferable" gecko_fxa_state_present "$TMP/fxa-padded.xml"
expect_fail "empty Keystore marker is not an account" gecko_fxa_state_present "$TMP/fxa-empty.xml"
expect_fail "map-only preferences file is not an account" gecko_fxa_state_present "$TMP/fxa-empty-map.xml"
expect_fail "empty open/close fxaState tag is not an account" gecko_fxa_state_present "$TMP/fxa-empty-pair.xml"
expect_fail "missing fxa file is not an account" gecko_fxa_state_present "$TMP/fxa-missing.xml"

# --- Open-tab session schema compatibility --------------------------------
printf '%s\n' '{"version":2,"selectedTabId":"a","sessionStateTuples":[{"session":{"url":"https://example.com"}}]}' \
    > "$TMP/src_v2.json"
printf '%s\n' '{"version":2,"selectedTabId":"b","sessionStateTuples":[{"session":{"url":"https://target.example"}}]}' \
    > "$TMP/dst_v2.json"
printf '%s\n' '{"version":1,"selectedTabId":"c","sessionStateTuples":[]}' \
    > "$TMP/dst_v1.json"
printf '%s\n' '{"sessionStateTuples":[]}' > "$TMP/no_version.json"
printf '%s\n' '{"version":2,"tabs":[]}' > "$TMP/no_tuples.json"
printf '%s\n' 'legacy binary-ish session without version' > "$TMP/dst_legacy.json"

if [ "$(gecko_session_version "$TMP/src_v2.json")" = "2" ]; then
    printf 'ok   session schema version detected\n'
else
    printf 'FAIL session schema version not detected\n'
    FAILS=$((FAILS + 1))
fi

expect_ok "v2 source installs on fresh target (Iceraven path)" \
    gecko_session_compatible "$TMP/src_v2.json" \
    "$TMP/io.github.forkmaintainers.iceraven/files/mozilla_components_session_storage_gecko.json"
expect_ok "matching v2 schema replaces existing target session" \
    gecko_session_compatible "$TMP/src_v2.json" "$TMP/dst_v2.json"
expect_fail "different schema version is refused" \
    gecko_session_compatible "$TMP/src_v2.json" "$TMP/dst_v1.json"
expect_fail "unrecognized existing target session is refused" \
    gecko_session_compatible "$TMP/src_v2.json" "$TMP/dst_legacy.json"
expect_fail "source without version is refused" \
    gecko_session_compatible "$TMP/no_version.json" "$TMP/dst_missing.json"
expect_fail "source without sessionStateTuples is refused" \
    gecko_session_compatible "$TMP/no_tuples.json" "$TMP/dst_missing.json"

if [ "$FAILS" -ne 0 ]; then
    printf '\n%d Gecko transfer guard test(s) failed\n' "$FAILS" >&2
    exit 1
fi
printf '\nAll Gecko transfer guard tests passed\n'
