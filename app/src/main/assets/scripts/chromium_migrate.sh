#!/system/bin/sh
# ============================================================
#  chromium_migrate.sh v3
# ============================================================
SCRIPT_DIR="$(cd "$(dirname "$0")" 2>/dev/null && pwd)"
if [ -z "$SCRIPT_DIR" ]; then
    SCRIPT_DIR="/data/local/tmp/geckorium/scripts"
fi
. "${SCRIPT_DIR}/common.sh"

SRC="$1"
DST="$2"
# $3 = account (unused for Chromium), $4 = extensions, $5 = open tabs,
# $6 = Geckorium package, $7 = Geckorium APK, $8 = history, $9 = bookmarks,
# $10 = cookies, $11 = passwords
MIGRATE_ACCOUNT="${3:-1}"
MIGRATE_EXTENSIONS="${4:-1}"
MIGRATE_TABS="${5:-1}"
MIGRATE_HISTORY="${8:-1}"
MIGRATE_BOOKMARKS="${9:-1}"
MIGRATE_COOKIES="${10:-1}"
MIGRATE_PASSWORDS="${11:-1}"

G_BASE=""
G_PROFILE=""

# ============================================================
#  DIRECTORY DISCOVERY
# ============================================================
find_chromium_base() {
    local pkg="$1"
    G_BASE=""

    local dd
    dd=$(find_data_dir "$pkg")
    if [ -z "$dd" ]; then
        log_error "Data directory not found: $pkg"
        return 1
    fi

    for d in \
        app_chrome app_chromium app_brave app_vivaldi app_edge \
        app_sbrowser app_kiwi app_opera app_ddg app_yandex app_mi app_quark \
        app_barebrowser app_chrome_beta app_helium app_cromite \
    ; do
        if [ -d "${dd}/${d}" ]; then
            G_BASE="${dd}/${d}"
            log_ok "Chromium base: $G_BASE"
            return 0
        fi
    done

    # Profile directly under the data dir (some Chromium forks do this).
    if [ -d "${dd}/Default" ]; then
        G_BASE="$dd"
        log_ok "Chromium base: $G_BASE"
        return 0
    fi

    # Broad search: look for real profile files, not only Bookmarks (a fresh
    # Chrome install creates History/Preferences before it ever creates Bookmarks).
    local found
    found=$(find "$dd" -maxdepth 4 -type f \
        \( -name "History" -o -name "Bookmarks" -o -name "Preferences" \) \
        2>/dev/null | head -1)
    if [ -n "$found" ]; then
        G_BASE=$(dirname "$(dirname "$found")")
        log_ok "Chromium base (search): $G_BASE"
        return 0
    fi

    log_error "Chromium base not found: $pkg"
    log_info "--- Directory content ---"
    ls -la "$dd/" 2>/dev/null | while IFS= read -r l; do log_info "  $l"; done
    return 1
}

find_chromium_profile() {
    local base="$1"
    G_PROFILE=""
    if [ -z "$base" ]; then return 1; fi

    # Chromium records the profile the user last selected in Local State.
    # Prefer it over file-size scoring: a large stale profile must not win over
    # the profile that is actually in use.
    if [ -f "${base}/Local State" ]; then
        local active
        active=$(grep -o '"last_used"[[:space:]]*:[[:space:]]*"[^"]*"' \
            "${base}/Local State" 2>/dev/null | head -1 | \
            sed 's/.*"last_used"[[:space:]]*:[[:space:]]*"\([^"]*\)".*/\1/')
        case "$active" in
            ""|*/*|..|.) active="" ;;
        esac
        if [ -n "$active" ] && [ -d "${base}/${active}" ]; then
            G_PROFILE="${base}/${active}"
            log_ok "Chromium profile (active, Local State last_used): $G_PROFILE"
            return 0
        fi
        [ -n "$active" ] && log_warn "Local State last_used points to a missing profile: $active"
    fi

    # Fallback: pick the profile that contains the most real data. Chrome can
    # have Default, Profile 1, Profile 2, ... and "Default" is not always the
    # one the user actually uses.
    local best="" best_score=-1 d f score
    for d in "$base"/Default "$base"/Profile*; do
        [ -d "$d" ] || continue
        score=0
        for f in History Bookmarks Preferences "Web Data"; do
            if [ -f "$d/$f" ]; then
                score=$((score + $(stat -c '%s' "$d/$f" 2>/dev/null || echo 0)))
            fi
        done
        if [ "$score" -gt "$best_score" ]; then
            best="$d"
            best_score="$score"
        fi
    done

    if [ -z "$best" ] && [ -d "${base}/Default" ]; then
        best="${base}/Default"
    fi

    if [ -n "$best" ]; then
        G_PROFILE="$best"
        log_warn "Chromium profile (fallback, largest data): $G_PROFILE"
        return 0
    fi

    return 1
}

guess_chromium_base() {
    case "$1" in
        *brave*) echo "app_brave" ;;
        *vivaldi*) echo "app_vivaldi" ;;
        *emmx*|*edge*) echo "app_edge" ;;
        *sbrowser*) echo "app_sbrowser" ;;
        *kiwi*) echo "app_kiwi" ;;
        *opera*) echo "app_opera" ;;
        *duckduckgo*) echo "app_ddg" ;;
        *barebrowser*) echo "app_barebrowser" ;;
        *helium*) echo "app_helium" ;;
        *cromite*) echo "app_cromite" ;;
        *) echo "app_chrome" ;;
    esac
}

ensure_chromium_profile() {
    local pkg="$1"

    find_chromium_base "$pkg"
    if [ -n "$G_BASE" ]; then
        find_chromium_profile "$G_BASE"
        if [ -n "$G_PROFILE" ]; then
            return 0
        fi
    fi

    log_info "Target profile missing, starting browser..."
    local attempt=1
    while [ "$attempt" -le 3 ]; do
        local intent
        intent=$(cmd package resolve-activity --brief "$pkg" 2>/dev/null | tail -1)
        if [ -n "$intent" ]; then
            am start -n "$intent" >/dev/null 2>&1
        else
            log_info "Starting with monkey (attempt $attempt)"
            monkey -p "$pkg" -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1
        fi
        sleep 8
        stop_pkg "$pkg"
        sleep 2

        find_chromium_base "$pkg"
        if [ -n "$G_BASE" ]; then
            find_chromium_profile "$G_BASE"
            if [ -n "$G_PROFILE" ]; then
                log_ok "Target profile created by browser: $G_PROFILE"
                return 0
            fi
        fi
        attempt=$((attempt + 1))
    done

    # Do not invent an empty profile. Chromium will create its real profile on
    # first launch; writing into a synthetic directory makes the migration look
    # successful while the browser never reads the data. This was the same
    # failure mode as Gecko's old migrator.* profiles.
    log_error "TARGET PROFILE NOT INITIALIZED: $pkg"
    log_error "Open $pkg once and finish its first-run/setup screen, then run this migration again."
    log_error "Geckorium stopped before copying data into an unused profile."
    G_PROFILE=""
    return 1
}

copy_chromium_extension_entries() {
    local src_root="$1" dst_root="$2" label="$3" entry id
    [ -d "$src_root" ] || return 0
    for entry in "$src_root"/*; do
        [ -e "$entry" ] || continue
        id=$(basename "$entry")
        if ! extension_selected "$id"; then
            log_info "Extension not selected, skipped: $id"
            continue
        fi
        safe_cp "$entry" "${dst_root}/${id}" "${label}/${id}"
    done
}

# ============================================================
#  MAIN FLOW
# ============================================================
main() {
    if ! log_init; then
        echo "[ERR] Could not initialize migration workspace" >&2
        exit 20
    fi
    protocol_init "CHROMIUM"

    log_info "============================================"
    log_info "  Chromium Migration v4"
    log_info "  Source: $SRC"
    log_info "  Target: $DST"
    log_info "  Options: history=$MIGRATE_HISTORY bookmarks=$MIGRATE_BOOKMARKS cookies=$MIGRATE_COOKIES passwords=$MIGRATE_PASSWORDS extensions=$MIGRATE_EXTENSIONS tabs=$MIGRATE_TABS"
    log_info "============================================"

    check_root
    check_package "$SRC" || protocol_finish 20 "VALIDATION_FAILED"
    check_package "$DST" || protocol_finish 20 "VALIDATION_FAILED"

    stop_pkg "$DST"

    # ---- PHASE 0 ----
    log_info "PHASE 0: DISCOVERY"

    # Chromium writes Current Session/Current Tabs and profile preferences from
    # onStop(). Force-stopping first loses the newest tabs and settings.
    graceful_stop_pkg "$SRC"

    find_chromium_base "$SRC"
    local src_base="$G_BASE"
    if [ -z "$src_base" ]; then
        protocol_finish 20 "VALIDATION_FAILED"
    fi

    find_chromium_profile "$src_base"
    local src_profile="$G_PROFILE"
    if [ -z "$src_profile" ]; then
        log_error "Source profile not found!"
        protocol_finish 20 "VALIDATION_FAILED"
    fi
    log_ok "Source profile: $src_profile"

    check_disk "$src_profile"

    if ! ensure_chromium_profile "$DST"; then
        protocol_finish 20 "VALIDATION_FAILED"
    fi
    local dst_profile="$G_PROFILE"
    local dst_base="$G_BASE"
    local dst_dd
    dst_dd=$(find_data_dir "$DST")

    if [ -z "$dst_profile" ] || [ -z "$dst_base" ] || [ -z "$dst_dd" ]; then
        log_error "Target preparation failed!"
        protocol_finish 20 "VALIDATION_FAILED"
    fi
    log_ok "Target profile: $dst_profile"

    # Backup
    if ! mkdir -p "${BACKUP_DIR}/target_original_profile" \
        "${BACKUP_DIR}/target_local_state" 2>/dev/null; then
        log_error "Target backup directory could not be created; migration aborted before changing the target"
        protocol_finish 20 "VALIDATION_FAILED"
    fi
    if ! cp -rf "$dst_profile/." "${BACKUP_DIR}/target_original_profile/" 2>/dev/null; then
        log_error "Target backup failed; migration aborted before changing the target"
        protocol_finish 20 "VALIDATION_FAILED"
    fi
    if [ -f "${dst_base}/Local State" ]; then
        if ! cp -f "${dst_base}/Local State" "${BACKUP_DIR}/target_local_state/Local State" 2>/dev/null; then
            log_error "Target Local State backup failed; migration aborted before changing the target"
            protocol_finish 20 "VALIDATION_FAILED"
        fi
    fi
    if ! sanitize_backup_tree "$BACKUP_DIR"; then
        log_error "Target backup symlink cleanup failed; migration aborted before changing the target"
        protocol_finish 20 "VALIDATION_FAILED"
    fi
    if ! save_manifest "$DST" "CHROMIUM" "$dst_profile" "$dst_dd" "$dst_base" "profile"; then
        log_error "Target manifest could not be written; migration aborted before changing the target"
        protocol_finish 20 "VALIDATION_FAILED"
    fi
    if ! verify_backup_dir "$BACKUP_DIR"; then
        log_error "Target backup verification failed; migration aborted before changing the target"
        protocol_finish 20 "VALIDATION_FAILED"
    fi
    journal_set_backup "$BACKUP_DIR"
    protocol_item_ok "BACKUP" "$BACKUP_DIR" "OK" \
        "$(manifest_get "${BACKUP_DIR}/manifest.txt" TOTAL_BYTES)"
    log_ok "Backup: $BACKUP_DIR"

    stop_pkg "$DST"
    sleep 1
    mark_target_changed
    check_protocol_control

    # ---- PHASE 1 ----
    log_info "PHASE 1: DATABASE MIGRATION"
    check_protocol_control

    # Keep the target's original preference file so the post-copy merge can
    # put back target-only extension registrations (the source file replaces
    # the whole JSON document). Secure Preferences is never copied from the
    # source: its HMACs are bound to the source package/OS crypt key and a
    # transplanted file makes Chromium drop protected settings.
    local pref_backup_ok=1
    if [ -f "${dst_profile}/Preferences" ]; then
        if ! cp -f "${dst_profile}/Preferences" "${dst_profile}/Preferences.geckorium-target" 2>/dev/null; then
            pref_backup_ok=0
        fi
    fi
    if [ "$pref_backup_ok" = "1" ]; then
        safe_cp "${src_profile}/Preferences" "${dst_profile}/Preferences" "Preferences"
    else
        log_error "Could not preserve target Preferences before replacement; target Preferences kept unchanged"
    fi

    if [ -f "${src_profile}/Secure Preferences" ]; then
        log_warn "Secure Preferences not copied: its HMACs are bound to the source package. Target settings stay valid."
    fi
    if [ "$MIGRATE_PASSWORDS" = "1" ] && [ -f "${src_profile}/Login Data" ]; then
        log_warn "Chromium passwords (Login Data) not copied: password_value is encrypted with Android Keystore and cannot be decrypted in another app. Use the browser's own export/import or Google Password Manager."
    elif [ "$MIGRATE_PASSWORDS" != "1" ]; then
        log_info "Passwords not selected; target passwords preserved"
    fi

    # Chrome moved cookies to Default/Network/Cookies years ago. A source
    # Chrome and a target fork can disagree about which layout is current, so
    # write the newest source database into every target layout that exists.
    if [ "$MIGRATE_COOKIES" = "1" ]; then
    local src_ck_modern="${src_profile}/Network/Cookies"
    local src_ck_legacy="${src_profile}/Cookies"
    local dst_ck_modern="${dst_profile}/Network/Cookies"
    local dst_ck_legacy="${dst_profile}/Cookies"
    local had_modern=0
    local had_legacy=0
    [ -f "$dst_ck_modern" ] && had_modern=1
    [ -f "$dst_ck_legacy" ] && had_legacy=1
    if [ -f "$src_ck_modern" ]; then
        copy_db_with_sidecars "$src_ck_modern" "$dst_ck_modern" "Network/Cookies"
        if [ "$had_legacy" = "1" ] || [ "$had_modern" = "0" ]; then
            copy_db_with_sidecars "$src_ck_modern" "$dst_ck_legacy" "Cookies (legacy layout)"
        fi
    elif [ -f "$src_ck_legacy" ]; then
        copy_db_with_sidecars "$src_ck_legacy" "$dst_ck_legacy" "Cookies"
        if [ "$had_modern" = "1" ] || [ "$had_legacy" = "0" ]; then
            copy_db_with_sidecars "$src_ck_legacy" "$dst_ck_modern" "Network/Cookies (modern layout)"
        fi
    fi
    else
        log_info "Cookies not selected; target cookies preserved"
    fi

    if [ "$MIGRATE_BOOKMARKS" = "1" ]; then
        safe_cp "${src_profile}/Bookmarks" "${dst_profile}/Bookmarks" "Bookmarks"

        # Chrome writes Bookmarks.bak on the first edit. If Bookmarks is absent
        # (fresh sync, interrupted write), the .bak is still a valid source.
        if [ ! -f "${dst_profile}/Bookmarks" ] && [ -f "${src_profile}/Bookmarks.bak" ]; then
            safe_cp "${src_profile}/Bookmarks.bak" "${dst_profile}/Bookmarks" "Bookmarks (from .bak)"
        fi

        # A stale target .bak can make Chromium discard the newly written
        # Bookmarks file on next launch. The original is already in BACKUP_DIR.
        rm -f "${dst_profile}/Bookmarks.bak" "${dst_profile}/Bookmarks.tmp" 2>/dev/null
    else
        log_info "Bookmarks not selected; target bookmarks preserved"
    fi

    if [ "$MIGRATE_HISTORY" = "1" ]; then
    for f in \
        History "Web Data" \
        Favicons "Top Sites" Shortcuts \
        "Network Action Predictor" \
    ; do
        copy_db_with_sidecars "${src_profile}/${f}" "${dst_profile}/${f}" "$f"
    done
    else
        log_info "History not selected; target history preserved"
    fi

    # ---- PHASE 2 ----
    log_info "PHASE 2: OPEN-TAB / SESSION MIGRATION"
    check_protocol_control

    if [ "$MIGRATE_TABS" = "1" ]; then
    # Chromium keeps the live session in Sessions/Session_* (modern) or in
    # Current Session/Current Tabs (older forks). Copying these files is safe
    # only engine-to-engine; cross-engine tab transfer is handled in Kotlin by
    # reading the source session and opening its URLs in the target.
    #
    # Stage every replacement and keep the target session until the source has
    # been copied successfully. A missing/empty source session must never
    # delete the target's open tabs.
    if [ -d "${src_profile}/Sessions" ] && \
       [ -n "$(find "${src_profile}/Sessions" -type f 2>/dev/null | head -1)" ]; then
        if ! replace_path_transactionally "${src_profile}/Sessions" \
            "${dst_profile}/Sessions" "Sessions/"; then
            log_error "Sessions/ was not replaced; target sessions preserved"
        fi
    else
        log_info "Source Sessions/ is empty or missing; target sessions preserved"
    fi
    for sf in "Current Session" "Current Tabs" "Last Session" "Last Tabs"; do
        if [ -f "${src_profile}/${sf}" ] && [ -s "${src_profile}/${sf}" ]; then
            if ! replace_path_transactionally "${src_profile}/${sf}" \
                "${dst_profile}/${sf}" "$sf"; then
                log_error "$sf was not replaced; target session file preserved"
            fi
        fi
    done
    else
        log_info "Open-tab migration disabled; target tabs preserved"
    fi

    # ---- PHASE 3 ----
    log_info "PHASE 3: EXTENSION MIGRATION"
    check_protocol_control

    if [ "$MIGRATE_EXTENSIONS" = "1" ]; then
    copy_chromium_extension_entries "${src_profile}/Extensions" "${dst_profile}/Extensions" "Extensions"
    copy_chromium_extension_entries "${src_profile}/Local Extension Settings" "${dst_profile}/Local Extension Settings" "Local Extension Settings"
    copy_chromium_extension_entries "${src_profile}/Sync Extension Settings" "${dst_profile}/Sync Extension Settings" "Sync Extension Settings"
    copy_chromium_extension_entries "${src_profile}/Extension State" "${dst_profile}/Extension State" "Extension State"
    copy_chromium_extension_entries "${src_profile}/Extension Rules" "${dst_profile}/Extension Rules" "Extension Rules"

    if [ -d "${src_profile}/IndexedDB" ]; then
        for idb in "${src_profile}/IndexedDB/chrome-extension_"*; do
            if [ -d "$idb" ]; then
                local idb_name idb_id
                idb_name=$(basename "$idb")
                idb_id="${idb_name#chrome-extension_}"
                idb_id="${idb_id%%_*}"
                if ! extension_selected "$idb_id"; then
                    log_info "Extension IndexedDB not selected, skipped: $idb_id"
                    continue
                fi
                safe_cp "$idb" "${dst_profile}/IndexedDB/${idb_name}" "ext-idb"
            fi
        done
    fi
    else
        log_info "Extension migration disabled; target extensions preserved"
    fi

    # ---- PHASE 4 ----
    log_info "PHASE 4: JSON PATCHING"
    check_protocol_control

    local src_bn dst_bn
    src_bn=$(basename "$src_base")
    dst_bn=$(basename "$dst_base")

    # Local State is deliberately never copied. It contains target- and
    # package-scoped state (OS crypt key, variations seed, sign-in metadata)
    # that Chromium expects to keep in sync with its own package. Keep the
    # target's file and only patch path references below.
    if [ ! -f "${dst_base}/Local State" ]; then
        log_info "Target Local State is absent; the target will create its own on first launch"
    fi

    # Secure Preferences is deliberately not rewritten here. Its extension
    # entries are covered by HMACs; changing the JSON invalidates them and
    # Chromium then removes the very extensions we are migrating.
    local json_patch_failed=0
    for jf in "${dst_base}/Local State" "${dst_profile}/Preferences"; do
        check_protocol_control
        if [ -f "$jf" ] && grep -Fq "$SRC" "$jf" 2>/dev/null; then
            cp -f "$jf" "${jf}.bak" 2>/dev/null || true
            local staged_jf="${jf}.geckorium-new"
            rm -f "$staged_jf" 2>/dev/null
            if ! cp -f "$jf" "$staged_jf" 2>/dev/null; then
                json_patch_failed=1
                log_error "Could not stage $(basename "$jf") for path patching"
                continue
            fi
            local jf_ok=1
            sed_replace_literal "$staged_jf" "/data/data/${SRC}/" "/data/data/${DST}/" || jf_ok=0
            sed_replace_literal "$staged_jf" "/data/user/0/${SRC}/" "/data/user/0/${DST}/" || jf_ok=0
            sed_replace_literal "$staged_jf" "${SRC}" "${DST}" || jf_ok=0
            if [ "$src_bn" != "$dst_bn" ]; then
                sed_replace_literal "$staged_jf" "${src_bn}" "${dst_bn}" || jf_ok=0
            fi
            if [ "$jf_ok" = "1" ] && mv -f "$staged_jf" "$jf" 2>/dev/null; then
                log_ok "Patched: $(basename "$jf")"
            else
                rm -f "$staged_jf" 2>/dev/null
                json_patch_failed=1
                log_error "Could not patch paths in $(basename "$jf"); original preserved"
            fi
        fi
    done
    [ "$json_patch_failed" -eq 0 ] || log_error "One or more Chromium JSON files kept their original paths"

    if [ -f "${dst_profile}/Secure Preferences" ]; then
        # Validate only. Blanking the HMACs or deleting "protection" makes
        # every protected preference untrusted, including extensions.settings,
        # so Chromium resets migrated extensions on first launch.
        if command -v python3 >/dev/null 2>&1; then
            python3 -c 'import json,sys; json.load(open(sys.argv[1], encoding="utf-8"))' \
                "${dst_profile}/Secure Preferences" 2>/dev/null \
                && log_ok "Secure Prefs JSON valid" \
                || log_warn "Secure Prefs is not valid JSON; leaving it for the Kotlin repair pass"
        fi
    fi

    # ---- PHASE 5 ----
    # Package-name rewriting and SQLite integrity checks run in the Kotlin
    # post-copy pass (DataMover.patchChromiumPathReferences). Android ships
    # no sqlite3 binary, so the old shell path always skipped this silently.
    log_info "PHASE 5: SQLITE PATCHING (handled by the Kotlin post-copy pass)"
    check_protocol_control

    # ---- PHASE 6 ----
    log_info "PHASE 6: WEB STORAGE"
    check_protocol_control

    if [ "$MIGRATE_COOKIES" = "1" ]; then
        safe_cp "${src_profile}/Local Storage" "${dst_profile}/Local Storage" "Local Storage/"
        safe_cp "${src_profile}/IndexedDB" "${dst_profile}/IndexedDB" "IndexedDB/"
        safe_cp "${src_profile}/databases" "${dst_profile}/databases" "WebSQL/"
        safe_cp "${src_profile}/Session Storage" "${dst_profile}/Session Storage" "Session Storage/"
    else
        log_info "Cookies and web storage not selected; target web storage preserved"
    fi

    # ---- PHASE 7 ----
    log_info "PHASE 7: CLEANUP"
    check_protocol_control

    for cd in GPUCache "Code Cache" Cache; do
        rm -rf "${dst_profile}/${cd}" 2>/dev/null
    done

    local dst_dd
    dst_dd=$(find_data_dir "$DST")
    [ -n "$dst_dd" ] && rm -rf "${dst_dd}/cache" 2>/dev/null

    local uid=$(get_uid "$DST")
    if [ -n "$uid" ]; then
        if ! fix_perms "$dst_base" "$uid"; then
            log_error "Permissions could not be fully restored for $dst_base"
        fi
    else
        log_error "Could not get UID!"
    fi

    stop_pkg "$DST"

    log_info "============================================"
    log_ok   "CHROMIUM MIGRATION COMPLETED!"
    log_info "============================================"
    if [ -f "$ERROR_MARKER" ] || [ "$ITEM_ERRORS" -gt 0 ]; then
        protocol_finish 10 "PARTIAL"
    fi
    protocol_finish 0 "COMPLETE"
}

if [ -z "$SRC" ] || [ -z "$DST" ]; then
    echo "Usage: $0 <source> <target>" >&2
    exit 20
fi

main
