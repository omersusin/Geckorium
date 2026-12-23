#!/bin/sh
# Regression tests for Gecko preference merging (SharedPreferences XML and
# profile prefs.js). User settings must move without erasing target-only keys
# or copying device/account/extension state.

set -u

HERE=$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)
COMMON="${HERE}/../../main/assets/scripts/common.sh"

TMP=$(mktemp -d "${TMPDIR:-/tmp}/prefs_merge.XXXXXX") || exit 1
trap 'rm -rf "$TMP"' EXIT HUP INT TERM

WORK_DIR="${TMP}/work"
LOG_FILE="${WORK_DIR}/migration.log"
mkdir -p "$WORK_DIR"
# shellcheck disable=SC1090
. "$COMMON" >/dev/null 2>&1 || true

FAILS=0

ok() {
    printf 'ok   %s\n' "$1"
}

fail() {
    printf 'FAIL %s\n' "$1"
    FAILS=$((FAILS + 1))
}

expect_has() {
    file="$1"
    pattern="$2"
    label="$3"
    if grep -q "$pattern" "$file" 2>/dev/null; then
        ok "$label"
    else
        fail "$label (missing: $pattern)"
    fi
}

expect_missing() {
    file="$1"
    pattern="$2"
    label="$3"
    if grep -q "$pattern" "$file" 2>/dev/null; then
        fail "$label (unexpected: $pattern)"
    else
        ok "$label"
    fi
}

# --- SharedPreferences XML merge ------------------------------------------
cat > "$TMP/src_prefs.xml" <<'EOF'
<?xml version='1.0' encoding='utf-8' standalone='yes' ?>
<map>
    <boolean name="pref_key_toolbar_bottom" value="false" />
    <boolean name="pref_key_sync_enable_sync" value="true" />
    <boolean name="pref_key_fxa_signed_in" value="true" />
    <boolean name="pref_key_default_browser" value="true" />
    <string name="pref_key_sync_device_name">Firefox &amp; Nightly</string>
    <string name="pref_key_override_fxa_server"></string>
    <string name="pref_key_empty_value" />
    <int name="pref_key_downloads_delete_behavior" value="2" />
    <set name="pref_key_search_widget_ids">
        <string>20</string>
        <string>21</string>
    </set>
</map>
EOF
cat > "$TMP/dst_prefs.xml" <<'EOF'
<?xml version='1.0' encoding='utf-8' standalone='yes' ?>
<map>
    <boolean name="pref_key_toolbar_bottom" value="true" />
    <boolean name="pref_key_sync_enable_sync" value="false" />
    <boolean name="pref_key_fxa_signed_in" value="false" />
    <boolean name="pref_key_default_browser" value="false" />
    <boolean name="setup_complete" value="true" />
    <string name="profile_ext_ids">abc</string>
    <set name="pref_key_search_widget_ids">
        <string>99</string>
    </set>
</map>
EOF

SKIP="pref_key_fxa_signed_in pref_key_default_browser pref_key_override_fxa_server"
if gecko_merge_prefs_xml "$TMP/src_prefs.xml" "$TMP/dst_prefs.xml" "$TMP/merged.xml" "$SKIP"; then
    ok "shared prefs merge succeeds"
else
    fail "shared prefs merge failed"
fi

expect_has "$TMP/merged.xml" 'name="pref_key_toolbar_bottom" value="false"' \
    "source setting overrides target value"
expect_has "$TMP/merged.xml" 'name="pref_key_sync_enable_sync" value="true"' \
    "sync toggle is migrated"
expect_has "$TMP/merged.xml" 'name="pref_key_sync_device_name">Firefox &amp; Nightly<' \
    "string value with XML entity is preserved"
expect_has "$TMP/merged.xml" 'name="pref_key_empty_value" />' \
    "self-closing source entry is copied"
expect_has "$TMP/merged.xml" 'name="pref_key_downloads_delete_behavior" value="2"' \
    "new integer preference is added"
expect_has "$TMP/merged.xml" 'name="setup_complete" value="true"' \
    "target-only setup flag survives"
expect_has "$TMP/merged.xml" 'name="profile_ext_ids">abc<' \
    "target-only fork preference survives"

# Skipped keys keep the target value and are not introduced when absent.
expect_has "$TMP/merged.xml" 'name="pref_key_fxa_signed_in" value="false"' \
    "signed-in flag is not overwritten from source"
expect_has "$TMP/merged.xml" 'name="pref_key_default_browser" value="false"' \
    "default-browser state is not overwritten from source"
expect_missing "$TMP/merged.xml" 'name="pref_key_override_fxa_server"' \
    "skipped source-only account server key is not added"
expect_missing "$TMP/merged.xml" '<string>99</string>' \
    "multi-line set is replaced by source"
expect_has "$TMP/merged.xml" '<string>20</string>' \
    "multi-line source set values are kept"
expect_has "$TMP/merged.xml" '<string>21</string>' \
    "all source set values are kept"

if [ "$(grep -c 'name="pref_key_toolbar_bottom"' "$TMP/merged.xml")" = "1" ]; then
    ok "overridden preference is not duplicated"
else
    fail "overridden preference is duplicated"
fi
if [ "$(grep -c '</map>' "$TMP/merged.xml")" = "1" ] &&
    grep -q '^<map>$' "$TMP/merged.xml"; then
    ok "merged XML has one map wrapper"
else
    fail "merged XML map wrapper is invalid"
fi

# Without a transferable account, sync toggles must keep target values too.
SKIP_NO_ACCOUNT="$SKIP pref_key_sync_enable_sync"
gecko_merge_prefs_xml "$TMP/src_prefs.xml" "$TMP/dst_prefs.xml" \
    "$TMP/merged_no_account.xml" "$SKIP_NO_ACCOUNT"
expect_has "$TMP/merged_no_account.xml" 'name="pref_key_sync_enable_sync" value="false"' \
    "sync toggle preserves target when no account transferred"
expect_has "$TMP/merged_no_account.xml" 'name="pref_key_toolbar_bottom" value="false"' \
    "other settings still migrate without account transfer"

# A missing target file is created from the source entries.
if gecko_merge_prefs_xml "$TMP/src_prefs.xml" "$TMP/no_such_prefs.xml" \
    "$TMP/new_prefs.xml" "$SKIP"; then
    ok "missing target preferences file is created"
else
    fail "missing target preferences file could not be created"
fi
expect_has "$TMP/new_prefs.xml" 'name="pref_key_toolbar_bottom" value="false"' \
    "new preferences file contains source settings"
expect_missing "$TMP/new_prefs.xml" 'name="pref_key_fxa_signed_in"' \
    "new preferences file does not invent a signed-in flag"
expect_missing "$TMP/new_prefs.xml" 'name="pref_key_override_fxa_server"' \
    "new preferences file omits skipped keys"

if gecko_merge_prefs_xml "$TMP/missing.xml" "$TMP/dst_prefs.xml" \
    "$TMP/should_not_exist.xml" "$SKIP"; then
    fail "missing source prefs should fail"
else
    ok "missing source prefs is refused"
fi

# --- Gecko prefs.js user preference merge ---------------------------------
cat > "$TMP/src_prefs.js" <<'EOF'
// Generated by Firefox
user_pref("intl.accept_languages", "tr, en-US, en");
user_pref("privacy.trackingprotection.content.protection.enabled", true);
user_pref("doh-rollout.mode", 2);
user_pref("browser.search.region", "TR");
user_pref("network.prefetch-next", false);
user_pref("media.autoplay.default", 5);
user_pref("services.settings.last_etag", "123");
user_pref("services.sync.username", "secret@example.com");
user_pref("extensions.webextensions.uuids", "{\"uBlock0@raymondhill.net\":\"source\"}");
user_pref("nimbus.profileId", "source-nimbus");
user_pref("gfxinfo.gl-strings.vendor", "SourceVendor");
user_pref("app.update.lastUpdateTime.x", 123);
EOF
cat > "$TMP/dst_prefs.js" <<'EOF'
user_pref("intl.accept_languages", "en-US,en");
user_pref("browser.search.region", "US");
user_pref("network.prefetch-next", true);
user_pref("services.settings.last_etag", "target");
user_pref("extensions.webextensions.uuids", "{\"uBlock0@raymondhill.net\":\"target\"}");
user_pref("nimbus.profileId", "target-nimbus");
user_pref("gfxinfo.gl-strings.vendor", "TargetVendor");
user_pref("app.update.lastUpdateTime.x", 456);
user_pref("browser.startup.homepage", "about:home");
EOF

if gecko_merge_prefs_js "$TMP/src_prefs.js" "$TMP/dst_prefs.js" "$TMP/merged_prefs.js"; then
    ok "prefs.js merge succeeds"
else
    fail "prefs.js merge failed"
fi

expect_has "$TMP/merged_prefs.js" 'user_pref("intl.accept_languages", "tr, en-US, en");' \
    "allowlisted language preference overrides target"
expect_has "$TMP/merged_prefs.js" 'user_pref("privacy.trackingprotection.content.protection.enabled", true);' \
    "tracking protection preference is added"
expect_has "$TMP/merged_prefs.js" 'user_pref("doh-rollout.mode", 2);' \
    "DoH preference is added"
expect_has "$TMP/merged_prefs.js" 'user_pref("browser.search.region", "TR");' \
    "search region overrides target"
expect_has "$TMP/merged_prefs.js" 'user_pref("network.prefetch-next", false);' \
    "prefetch preference overrides target"
expect_has "$TMP/merged_prefs.js" 'user_pref("media.autoplay.default", 5);' \
    "autoplay preference is added"

expect_has "$TMP/merged_prefs.js" 'user_pref("services.settings.last_etag", "target");' \
    "settings cache stays target-local"
expect_missing "$TMP/merged_prefs.js" 'services.settings.last_etag", "123"' \
    "source settings cache is not copied"
expect_missing "$TMP/merged_prefs.js" 'services.sync.username' \
    "account-bound sync pref is not copied"
expect_has "$TMP/merged_prefs.js" 'uBlock0@raymondhill.net\\":\\"target\\"' \
    "target extension UUID stays intact"
expect_missing "$TMP/merged_prefs.js" 'uBlock0@raymondhill.net\\":\\"source\\"' \
    "source extension UUID does not overwrite target"
expect_has "$TMP/merged_prefs.js" 'user_pref("nimbus.profileId", "target-nimbus");' \
    "profile ID stays target-local"
expect_has "$TMP/merged_prefs.js" 'user_pref("gfxinfo.gl-strings.vendor", "TargetVendor");' \
    "GPU cache stays target-local"
expect_has "$TMP/merged_prefs.js" 'user_pref("app.update.lastUpdateTime.x", 456);' \
    "update timestamp stays target-local"
expect_has "$TMP/merged_prefs.js" 'user_pref("browser.startup.homepage", "about:home");' \
    "target-only preference survives"

if [ "$(grep -c '"intl.accept_languages"' "$TMP/merged_prefs.js")" = "1" ] &&
    [ "$(grep -c '"browser.search.region"' "$TMP/merged_prefs.js")" = "1" ]; then
    ok "overridden prefs.js entries are not duplicated"
else
    fail "overridden prefs.js entries are duplicated"
fi

# Missing target prefs.js is created with only allowlisted source entries.
if gecko_merge_prefs_js "$TMP/src_prefs.js" "$TMP/no_such_prefs.js" \
    "$TMP/new_prefs.js"; then
    ok "missing target prefs.js is created"
else
    fail "missing target prefs.js could not be created"
fi
expect_has "$TMP/new_prefs.js" 'user_pref("intl.accept_languages", "tr, en-US, en");' \
    "new prefs.js has allowlisted source preference"
expect_missing "$TMP/new_prefs.js" 'services.settings.last_etag' \
    "new prefs.js omits internal caches"
expect_missing "$TMP/new_prefs.js" 'extensions.webextensions.uuids' \
    "new prefs.js omits extension state"

# Empty source match must leave the target content unchanged.
cat > "$TMP/empty_match_prefs.js" <<'EOF'
user_pref("services.settings.last_etag", "999");
EOF
if gecko_merge_prefs_js "$TMP/empty_match_prefs.js" "$TMP/dst_prefs.js" \
    "$TMP/same_prefs.js"; then
    if cmp -s "$TMP/dst_prefs.js" "$TMP/same_prefs.js"; then
        ok "prefs.js with no user prefs leaves target untouched"
    else
        fail "prefs.js with no user prefs changed target"
    fi
else
    fail "prefs.js no-match merge failed"
fi

if [ "$FAILS" -ne 0 ]; then
    printf '\n%d preference merge test(s) failed\n' "$FAILS" >&2
    exit 1
fi
printf '\nAll preference merge tests passed\n'
