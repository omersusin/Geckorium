#!/system/bin/sh
# ============================================================
#  common.sh v3 — stdout/stderr separation fixed
# ============================================================

# Allow tests to source this file with an isolated work/log directory. The
# migration scripts never set these variables, so production paths are kept.
WORK_DIR="${WORK_DIR:-/data/local/tmp/browser_relay}"
LOG_FILE="${LOG_FILE:-${WORK_DIR}/migration.log}"
PUBLIC_LOG_DIR="${PUBLIC_LOG_DIR:-/sdcard/Download/BrowserRelay}"
BACKUP_DIR=""
SQLITE3_BIN=""
# Written by the Gecko script, consumed by Kotlin after the script exits.
# Each line is: kind<TAB>staged-source<TAB>target.
MERGE_MANIFEST="${MERGE_MANIFEST:-${WORK_DIR}/gecko_merge_pending.tsv}"

# ============================================================
#  LOG — ALWAYS write to stderr (don't pollute stdout)
#  Since it's merged with 2>&1 on the Kotlin side,
#  the user sees everything.
# ============================================================
# The app can show this log, but a normal user cannot copy it out of
# /data/local/tmp. Mirror a redacted copy to shared storage so a failed
# migration can be diagnosed without adb or a root file manager.
# Never leave a world-readable log: URLs may contain session tokens.
redact_log() {
    sed -E \
        -e 's#https?://[^[:space:]"'"'"']+#[url]#g' \
        -e 's/(sxsrf|sca_esv|ei|ved|usg|gclid|fbclid|token|access_token|refresh_token|id_token|auth|authorization|api_key|apikey|key|secret|password|passwd|session|sessionid|sid|sig|signature|code|email)=[^&[:space:]"'"'"']*/\1=[redacted]/g' \
        "$1" 2>/dev/null
}

export_log() {
    [ -f "$LOG_FILE" ] || return 0
    chmod 600 "$LOG_FILE" 2>/dev/null || true
    local stamp
    stamp=$(date +%Y%m%d_%H%M%S 2>/dev/null || echo unknown)
    (
        umask 077
        mkdir -p "$PUBLIC_LOG_DIR" 2>/dev/null || exit 0
        local redacted="${WORK_DIR}/.migration_redacted.$$"
        rm -f "$redacted" 2>/dev/null
        if redact_log "$LOG_FILE" > "$redacted" 2>/dev/null; then
            chmod 600 "$redacted" 2>/dev/null || true
            cp -f "$redacted" "${PUBLIC_LOG_DIR}/migration-latest.log" 2>/dev/null || true
            cp -f "$redacted" "${PUBLIC_LOG_DIR}/migration-${stamp}.log" 2>/dev/null || true
        fi
        rm -f "$redacted" 2>/dev/null
    )
    chmod 600 "${PUBLIC_LOG_DIR}/migration-latest.log" 2>/dev/null || true
    chmod 600 "${PUBLIC_LOG_DIR}"/migration-*.log 2>/dev/null || true
}

log_init() {
    mkdir -p "$WORK_DIR" 2>/dev/null
    BACKUP_DIR="${WORK_DIR}/backup_$(date +%Y%m%d_%H%M%S 2>/dev/null || echo unknown)"
    mkdir -p "$BACKUP_DIR" 2>/dev/null
    echo "=== Migration Log — $(date) ===" > "$LOG_FILE" 2>/dev/null
    trap export_log EXIT
}

log_info() {
    echo "[INFO] $*" >&2
    echo "[INFO] $*" >> "$LOG_FILE" 2>/dev/null
}

log_ok() {
    echo "[OK]   $*" >&2
    echo "[OK]   $*" >> "$LOG_FILE" 2>/dev/null
}

log_warn() {
    echo "[WARN] $*" >&2
    echo "[WARN] $*" >> "$LOG_FILE" 2>/dev/null
}

log_error() {
    echo "[ERR]  $*" >&2
    echo "[ERR]  $*" >> "$LOG_FILE" 2>/dev/null
}

log_phase() {
    echo "[PHASE] $*" >&2
    echo "[PHASE] $*" >> "$LOG_FILE" 2>/dev/null
}

# ============================================================
#  FIND PACKAGE DATA DIRECTORY
#  /data/data symlink might not work — try multiple paths
# ============================================================
find_data_dir() {
    local pkg="$1"

    # Method 1: /data/data (most common)
    if [ -d "/data/data/$pkg" ]; then
        echo "/data/data/$pkg"
        return 0
    fi

    # Method 2: /data/user/0 (real path)
    if [ -d "/data/user/0/$pkg" ]; then
        echo "/data/user/0/$pkg"
        return 0
    fi

    # Method 3: Ask via dumpsys
    local dd
    dd=$(dumpsys package "$pkg" 2>/dev/null | grep "dataDir=" | head -1 | sed 's/.*dataDir=//' | tr -d ' \r')
    if [ -n "$dd" ] && [ -d "$dd" ]; then
        echo "$dd"
        return 0
    fi

    # Method 4: Ask via pm
    dd=$(pm dump "$pkg" 2>/dev/null | grep "dataDir=" | head -1 | sed 's/.*dataDir=//' | tr -d ' \r')
    if [ -n "$dd" ] && [ -d "$dd" ]; then
        echo "$dd"
        return 0
    fi

    # Method 5: Search under /data/user
    for uid_dir in /data/user/*/; do
        if [ -d "${uid_dir}${pkg}" ]; then
            echo "${uid_dir}${pkg}"
            return 0
        fi
    done

    echo ""
    return 1
}

# ============================================================
#  ROOT
# ============================================================
check_root() {
    if [ "$(id -u)" -ne 0 ]; then
        log_error "Root access required!"
        exit 1
    fi
    log_ok "Root verified"
}

# ============================================================
#  SQLITE3
# ============================================================
check_sqlite3() {
    for p in \
        "${WORK_DIR}/sqlite3" \
        /system/bin/sqlite3 \
        /system/xbin/sqlite3 \
        /data/local/tmp/sqlite3 \
        /data/adb/magisk/sqlite3 \
    ; do
        if [ -x "$p" ] 2>/dev/null; then
            SQLITE3_BIN="$p"
            log_ok "sqlite3: $p"
            return 0
        fi
    done

    if command -v sqlite3 >/dev/null 2>&1; then
        SQLITE3_BIN="sqlite3"
        log_ok "sqlite3: $(command -v sqlite3)"
        return 0
    fi

    log_info "sqlite3 not found — advanced SQLite path rewriting skipped (data is still copied)"
    SQLITE3_BIN=""
    return 1
}

# ============================================================
#  PACKAGE
# ============================================================
check_package() {
    if pm list packages 2>/dev/null | grep -q "package:${1}$"; then
        log_ok "Package exists: $1"
        return 0
    fi
    log_error "Package missing: $1"
    return 1
}

get_uid() {
    local dd
    dd=$(find_data_dir "$1")
    if [ -n "$dd" ]; then
        stat -c '%u' "$dd" 2>/dev/null
    fi
}

stop_pkg() {
    log_info "Stopping: $1"
    am force-stop "$1" 2>/dev/null
    sleep 1
    if command -v pidof >/dev/null 2>&1 && pidof "$1" >/dev/null 2>&1; then
        log_warn "Still running after force-stop: $1 (copy may be overwritten)"
    else
        log_ok "Stopped: $1"
    fi
}

# Browsers flush their live session and preference stores from onStop().
# am force-stop kills the process without delivering that callback, which is
# why a freshly used tab can be missing even though the session file exists.
# Send the app to the background first, give it time to write, then stop it.
graceful_stop_pkg() {
    log_info "Pausing for flush: $1"
    input keyevent 3 >/dev/null 2>&1 || true
    am start -a android.intent.action.MAIN -c android.intent.category.HOME \
        >/dev/null 2>&1 || true
    sleep 3
    am force-stop "$1" 2>/dev/null
    sleep 1
    if command -v pidof >/dev/null 2>&1 && pidof "$1" >/dev/null 2>&1; then
        log_warn "Still running after flush: $1"
    else
        log_ok "Stopped after flush: $1"
    fi
}

# ============================================================
#  DISK SPACE
# ============================================================
check_disk() {
    local src_path="$1"
    if [ ! -d "$src_path" ]; then return 0; fi

    local src_kb
    src_kb=$(du -sk "$src_path" 2>/dev/null | awk '{print $1}')
    if [ -z "$src_kb" ]; then return 0; fi

    local need_mb=$(( (src_kb / 1024) + 50 ))
    local avail_kb
    avail_kb=$(df /data 2>/dev/null | tail -1 | awk '{print $4}')
    if [ -z "$avail_kb" ]; then return 0; fi

    local avail_mb=$((avail_kb / 1024))
    log_info "Disk: ${avail_mb}MB available, ${need_mb}MB required"

    if [ "$avail_mb" -lt "$need_mb" ] 2>/dev/null; then
        log_error "INSUFFICIENT DISK SPACE!"
        exit 1
    fi
    return 0
}

# ============================================================
#  COPYING
# ============================================================
# Quote a value as a single shell word, including embedded single quotes.
shell_single_quote() {
    local escaped
    escaped=$(printf '%s' "$1" | sed "s/'/'\\\\''/g" 2>/dev/null) || return 1
    printf "'%s'" "$escaped"
}

# Escape a literal string for use inside a sed BRE pattern or replacement.
# Use '#' as the s-command delimiter in sed_replace_literal; both helpers also
# escape '#' so arbitrary package names and profile paths stay literal.
sed_regex_escape() {
    printf '%s' "$1" | sed 's/[][\\.*^$#]/\\&/g' 2>/dev/null
}

sed_replacement_escape() {
    printf '%s' "$1" | sed 's/[\\&#]/\\&/g' 2>/dev/null
}

# Replace a fixed string globally in a file without the source string ever
# being interpreted as a regular expression or replacement pattern.
sed_replace_literal() {
    local file="$1" from="$2" to="$3"
    [ -f "$file" ] || return 1
    local pattern replacement tmp
    pattern=$(sed_regex_escape "$from") || return 1
    replacement=$(sed_replacement_escape "$to") || return 1
    [ -n "$pattern" ] || return 0
    tmp="${file}.trestle-sed.$$"
    rm -f "$tmp" 2>/dev/null
    if ! sed "s#${pattern}#${replacement}#g" "$file" > "$tmp" 2>/dev/null; then
        rm -f "$tmp" 2>/dev/null
        return 1
    fi
    if ! mv -f "$tmp" "$file" 2>/dev/null; then
        rm -f "$tmp" 2>/dev/null
        return 1
    fi
    return 0
}

# Copy an existing path into BACKUP_DIR before modifying it. A failed backup
# must stop the caller before the target is touched.
backup_path_checked() {
    local path="$1" desc="${2:-$1}"
    [ -e "$path" ] || [ -L "$path" ] || return 0
    [ -n "$BACKUP_DIR" ] || return 0
    local bk="${BACKUP_DIR}/$(printf '%s' "$path" | tr '/' '_')"
    rm -rf "$bk" 2>/dev/null
    if [ -d "$path" ]; then
        mkdir -p "$bk" 2>/dev/null || {
            log_error "Backup failed: $desc"
            return 1
        }
        if ! cp -rf "$path/." "$bk/" 2>/dev/null; then
            rm -rf "$bk" 2>/dev/null
            log_error "Backup failed: $desc"
            return 1
        fi
    else
        mkdir -p "$(dirname "$bk")" 2>/dev/null || {
            log_error "Backup failed: $desc"
            return 1
        }
        if ! cp -f "$path" "$bk" 2>/dev/null; then
            rm -f "$bk" 2>/dev/null
            log_error "Backup failed: $desc"
            return 1
        fi
    fi
    return 0
}

# Replace one or more paths as a group: stage1 dst1 [stage2 dst2 ...].
# Existing targets are moved aside first; if any move fails, every original is
# restored and any installed replacement is removed. All stage paths must
# already exist and be fully written.
atomic_replace_pairs() {
    local desc="$1"
    shift
    if [ "$#" -lt 2 ] || [ $(( $# % 2 )) -ne 0 ]; then
        log_error "Internal swap error: $desc"
        return 2
    fi
    mkdir -p "$WORK_DIR" 2>/dev/null || true
    local list="${WORK_DIR}/.trestle_swap.$$"
    : > "$list" 2>/dev/null || {
        log_error "Could not prepare swap: $desc"
        return 2
    }
    local stage dst
    while [ "$#" -ge 2 ]; do
        stage="$1"
        dst="$2"
        shift 2
        if [ ! -e "$stage" ] && [ ! -L "$stage" ]; then
            rm -f "$list" 2>/dev/null
            log_error "Staged copy missing: $desc"
            return 2
        fi
        printf '%s\t%s\n' "$stage" "$dst" >> "$list"
    done

    local old failed=0
    while IFS="$(printf '\t')" read -r stage dst; do
        [ -n "$dst" ] || continue
        old="${dst}.trestle-old"
        rm -rf "$old" 2>/dev/null
        if [ -e "$dst" ] || [ -L "$dst" ]; then
            if ! mv -f "$dst" "$old" 2>/dev/null; then
                failed=1
                log_error "Could not set aside target for: $desc"
                break
            fi
        fi
    done < "$list"

    if [ "$failed" -eq 0 ]; then
        while IFS="$(printf '\t')" read -r stage dst; do
            [ -n "$dst" ] || continue
            if ! mv -f "$stage" "$dst" 2>/dev/null; then
                failed=1
                log_error "Could not install staged copy: $desc"
                break
            fi
        done < "$list"
    fi

    if [ "$failed" -ne 0 ]; then
        while IFS="$(printf '\t')" read -r stage dst; do
            [ -n "$dst" ] || continue
            old="${dst}.trestle-old"
            if [ -e "$old" ] || [ -L "$old" ]; then
                rm -rf "$dst" 2>/dev/null
                mv -f "$old" "$dst" 2>/dev/null || \
                    log_error "Could not restore target: $desc"
            elif [ ! -e "$stage" ]; then
                # The stage was already moved into dst; remove it.
                rm -rf "$dst" 2>/dev/null
            fi
        done < "$list"
        rm -f "$list" 2>/dev/null
        return 2
    fi

    while IFS="$(printf '\t')" read -r stage dst; do
        [ -n "$dst" ] || continue
        rm -rf "${dst}.trestle-old" 2>/dev/null
    done < "$list"
    rm -f "$list" 2>/dev/null
    return 0
}

safe_cp() {
    local src="$1" dst="$2" desc="$3"

    if [ ! -e "$src" ]; then
        # Optional files are normal to miss (Secure Preferences, Login Data,
        # extension folders, ...). Do not turn every one into a scary warning.
        log_info "Not present, skipped: $desc"
        return 1
    fi

    if ! mkdir -p "$(dirname "$dst")" 2>/dev/null; then
        log_error "Copy failed: $desc"
        return 2
    fi
    local staged="${dst}.trestle-new"
    rm -rf "$staged" 2>/dev/null
    if [ -d "$src" ]; then
        mkdir -p "$staged" 2>/dev/null || {
            log_error "Copy failed: $desc"
            return 2
        }
        if [ -d "$dst" ]; then
            # Keep target-only entries when merging a directory, but build the
            # merged result aside so a failed copy never leaves it half-written.
            if ! cp -rf "$dst/." "$staged/" 2>/dev/null; then
                rm -rf "$staged" 2>/dev/null
                log_error "Copy failed: $desc"
                return 2
            fi
        fi
        if ! cp -rf "$src/." "$staged/" 2>/dev/null; then
            rm -rf "$staged" 2>/dev/null
            log_error "Copy failed: $desc"
            return 2
        fi
    else
        if ! cp -f "$src" "$staged" 2>/dev/null; then
            rm -f "$staged" 2>/dev/null
            log_error "Copy failed: $desc"
            return 2
        fi
    fi

    if ! backup_path_checked "$dst" "$desc"; then
        rm -rf "$staged" 2>/dev/null
        return 2
    fi
    if ! atomic_replace_pairs "$desc" "$staged" "$dst"; then
        rm -rf "$staged" 2>/dev/null
        return 2
    fi
    log_ok "Copied: $desc"
    return 0
}

# Remove target-side WAL/journal files while the browser is stopped. If a
# source DB has no matching sidecar, leaving an old target sidecar behind can
# make SQLite replay stale pages against the newly copied database.
remove_sidecars() {
    local path="$1"
    rm -f "${path}-wal" "${path}-shm" "${path}-journal" 2>/dev/null || true
}

# Copy a SQLite database and whichever sidecars actually exist in the source
# as one transactional set. The target database and its old sidecars stay in
# place unless every source file was staged successfully.
copy_db_with_sidecars() {
    local src="$1" dst="$2" desc="$3" sfx
    if [ ! -e "$src" ]; then
        log_info "Not present, skipped: $desc"
        return 1
    fi

    if ! mkdir -p "$(dirname "$dst")" 2>/dev/null; then
        log_error "Copy failed: $desc"
        return 2
    fi
    local staged="${dst}.trestle-new"
    rm -f "$staged" "${staged}-wal" "${staged}-shm" "${staged}-journal" 2>/dev/null
    if ! cp -f "$src" "$staged" 2>/dev/null; then
        rm -f "$staged" 2>/dev/null
        log_error "Copy failed: $desc"
        return 2
    fi
    for sfx in -wal -shm -journal; do
        if [ -e "${src}${sfx}" ]; then
            if ! cp -f "${src}${sfx}" "${staged}${sfx}" 2>/dev/null; then
                rm -f "$staged" "${staged}-wal" "${staged}-shm" "${staged}-journal" 2>/dev/null
                log_error "Copy failed: ${desc}${sfx}"
                return 2
            fi
        fi
    done

    for sfx in "" -wal -shm -journal; do
        if [ -e "${dst}${sfx}" ] || [ -L "${dst}${sfx}" ]; then
            if ! backup_path_checked "${dst}${sfx}" "${desc}${sfx}"; then
                rm -f "$staged" "${staged}-wal" "${staged}-shm" "${staged}-journal" 2>/dev/null
                return 2
            fi
        fi
    done

    set -- "$staged" "$dst"
    for sfx in -wal -shm -journal; do
        if [ -e "${staged}${sfx}" ]; then
            set -- "$@" "${staged}${sfx}" "${dst}${sfx}"
        fi
    done
    if ! atomic_replace_pairs "$desc" "$@"; then
        rm -f "$staged" "${staged}-wal" "${staged}-shm" "${staged}-journal" 2>/dev/null
        return 2
    fi

    # Stale target sidecars from an older layout must not survive next to the
    # newly installed main database.
    for sfx in -wal -shm -journal; do
        if [ ! -e "${src}${sfx}" ]; then
            rm -f "${dst}${sfx}" 2>/dev/null || {
                log_error "Could not remove stale sidecar: ${desc}${sfx}"
                return 2
            }
        fi
    done
    log_ok "Copied: $desc"
    return 0
}

# A Firefox logins.json is non-empty when "logins" contains at least one
# object. Most builds write compact JSON, but tolerate whitespace and line
# breaks so a pretty-printed file is not mistaken for an empty one.
gecko_logins_json_has_entries() {
    local file="$1"
    [ -f "$file" ] || return 1
    tr -d '[:space:]' < "$file" 2>/dev/null | grep -q '"logins":\[{' 2>/dev/null
}

# 0 = source logins.json/key4.db may be copied, 1 = keep the target's
# passwords. key4.db decrypts logins.json, so the two files must always move
# together: replacing only key4.db would make the target's saved passwords
# unreadable.
gecko_should_copy_logins() {
    local dst_logins="$1"
    if gecko_logins_json_has_entries "$dst_logins"; then
        return 1
    fi
    return 0
}

# A Firefox Account shared_prefs XML carries a usable state only when the
# fxaState key has a value. An empty `<string name="fxaState" />` is a marker
# left behind after the account moved to another store.
gecko_fxa_state_present() {
    [ -f "$1" ] || return 1
    grep -q 'name="fxaState"[^>]*>[[:space:]]*[^[:space:]<]' "$1" 2>/dev/null
}

# Top-level schema version of a Fenix open-tab session file. The file is a
# large single-line JSON object that starts with {"version":N,...}.
gecko_session_version() {
    local file="$1"
    [ -f "$file" ] || return 1
    head -c 512 "$file" 2>/dev/null | tr -d '\r\n' | \
        sed -n 's/^[[:space:]]*{[[:space:]]*"version"[[:space:]]*:[[:space:]]*\([0-9][0-9]*\).*/\1/p' | \
        head -n 1
}

# 0 = the source open-tab session may be installed on this target.
# Older Iceraven/Fennec/Tor builds crashed when a session from a newer schema
# replaced theirs, so refuse only a real version mismatch. A target with no
# session yet (fresh install, first migration) accepts a valid source file.
gecko_session_compatible() {
    local src="$1" dst="$2"
    [ -f "$src" ] && [ -s "$src" ] || return 1
    grep -q '"sessionStateTuples"' "$src" 2>/dev/null || return 1
    local src_ver
    src_ver=$(gecko_session_version "$src") || return 1
    [ -n "$src_ver" ] || return 1
    if [ -f "$dst" ] && [ -s "$dst" ]; then
        local dst_ver
        dst_ver=$(gecko_session_version "$dst" 2>/dev/null) || dst_ver=""
        [ -n "$dst_ver" ] || return 1
        [ "$dst_ver" = "$src_ver" ] || return 1
    fi
    return 0
}

# Merge an Android SharedPreferences XML file without dropping keys that
# belong only to the target app. Source entries replace target entries with
# the same name; keys in skip-keys keep the target value (and are not added
# when the target does not have them). Handles one-line values and multi-line
# <set> blocks.
gecko_merge_prefs_xml() {
    local src="$1" dst="$2" out="$3" skip="${4:-}"
    [ -f "$src" ] || return 1
    grep -q '<map' "$src" 2>/dev/null || return 1
    grep -q '</map>' "$src" 2>/dev/null || return 1
    local header="<?xml version='1.0' encoding='utf-8' standalone='yes' ?>"
    local tmp="${out}.trestle-tmp.$$"
    rm -f "$tmp" 2>/dev/null
    awk -v skip="$skip" -v srcfile="$src" -v dstfile="$dst" -v header="$header" '
        function store(key, block, is_src) {
            if (is_src) {
                if (!(key in s_seen)) {
                    s_n++
                    s_order[s_n] = key
                    s_seen[key] = 1
                }
                s_block[key] = block
            } else {
                if (!(key in t_seen)) {
                    t_n++
                    t_order[t_n] = key
                    t_seen[key] = 1
                }
                t_block[key] = block
            }
        }
        function parse_file(file, is_src,    line, ltrim, tag, key, block, in_entry, close_tag) {
            in_entry = 0
            block = ""
            while ((getline line < file) > 0) {
                if (in_entry) {
                    block = block "\n" line
                    if (index(line, close_tag) > 0) {
                        store(key, block, is_src)
                        in_entry = 0
                    }
                    continue
                }
                ltrim = line
                sub(/^[ \t]+/, "", ltrim)
                if (ltrim !~ /^<[A-Za-z]+[ \t]+name="/) continue
                tag = ltrim
                sub(/^</, "", tag)
                sub(/[ \t\/>].*$/, "", tag)
                key = ltrim
                sub(/^<[A-Za-z]+[ \t]+name="/, "", key)
                sub(/".*$/, "", key)
                if (is_src && (key in skip_set)) continue
                block = line
                if (ltrim ~ /\/>[ \t]*$/ || index(ltrim, "</" tag ">") > 0) {
                    store(key, block, is_src)
                } else {
                    close_tag = "</" tag ">"
                    in_entry = 1
                }
            }
            close(file)
        }
        BEGIN {
            n = split(skip, skip_arr, " ")
            for (i = 1; i <= n; i++) {
                if (skip_arr[i] != "") skip_set[skip_arr[i]] = 1
            }
            parse_file(dstfile, 0)
            parse_file(srcfile, 1)
            print header
            print "<map>"
            for (i = 1; i <= t_n; i++) {
                k = t_order[i]
                if (k in s_block) print s_block[k]
                else print t_block[k]
            }
            for (i = 1; i <= s_n; i++) {
                k = s_order[i]
                if (!(k in t_seen)) print s_block[k]
            }
            print "</map>"
        }
    ' > "$tmp" 2>/dev/null || {
        rm -f "$tmp" 2>/dev/null
        return 1
    }
    if [ ! -s "$tmp" ] || ! grep -q '<map>' "$tmp" 2>/dev/null || \
       ! grep -q '</map>' "$tmp" 2>/dev/null; then
        rm -f "$tmp" 2>/dev/null
        return 1
    fi
    mv -f "$tmp" "$out" 2>/dev/null || {
        rm -f "$tmp" 2>/dev/null
        return 1
    }
    return 0
}

# Merge user-facing Gecko preferences from prefs.js. Only allowlisted
# preference names move; caches, telemetry timestamps, device IDs, extension
# state and profile/account-bound sync internals stay target-local.
gecko_merge_prefs_js() {
    local src="$1" dst="$2" out="$3"
    [ -f "$src" ] || return 1
    local tmp="${out}.trestle-tmp.$$"
    rm -f "$tmp" 2>/dev/null
    awk -v srcfile="$src" -v dstfile="$dst" '
        function wanted(k) {
            if (k == "intl.accept_languages") return 1
            if (k == "intl.locale.requested") return 1
            if (k == "network.dns.disablePrefetch") return 1
            if (k == "network.http.speculative-parallel-limit") return 1
            if (k == "network.prefetch-next") return 1
            if (k == "reader.parse-on-load.enabled") return 1
            if (k == "media.eme.enabled") return 1
            if (k == "pdfjs.enabledCache.state") return 1
            if (k ~ /^privacy\.trackingprotection\./) return 1
            if (k ~ /^privacy\.globalprivacycontrol\./) return 1
            if (k ~ /^privacy\.bounceTrackingProtection\./) return 1
            if (k ~ /^doh-rollout\./) return 1
            if (k ~ /^browser\.translations\./) return 1
            if (k ~ /^browser\.search\./) return 1
            if (k ~ /^browser\.ai\.control\./) return 1
            if (k ~ /^font\.size\./ || k ~ /^font\.minimum-size\./) return 1
            if (k ~ /^media\.autoplay\./) return 1
            if (k ~ /^accessibility\./) return 1
            return 0
        }
        function pref_key(line,    k) {
            if (line !~ /^[ \t]*user_pref\("/) return ""
            k = line
            sub(/^[ \t]*user_pref\("/, "", k)
            sub(/".*$/, "", k)
            return k
        }
        BEGIN {
            s_n = 0
            while ((getline line < srcfile) > 0) {
                k = pref_key(line)
                if (k == "" || !wanted(k)) continue
                s_line[k] = line
                if (!(k in s_seen)) {
                    s_n++
                    s_order[s_n] = k
                    s_seen[k] = 1
                }
            }
            close(srcfile)
            t_n = 0
            while ((getline line < dstfile) > 0) {
                t_n++
                t_lines[t_n] = line
                k = pref_key(line)
                t_keys[t_n] = k
                if (k != "") t_orig[k] = 1
            }
            close(dstfile)
            for (i = 1; i <= t_n; i++) {
                k = t_keys[i]
                if (k != "" && (k in s_line)) {
                    if (!(k in replaced)) {
                        print s_line[k]
                        replaced[k] = 1
                    }
                } else {
                    print t_lines[i]
                }
            }
            for (i = 1; i <= s_n; i++) {
                k = s_order[i]
                if (!(k in t_orig)) print s_line[k]
            }
        }
    ' > "$tmp" 2>/dev/null || {
        rm -f "$tmp" 2>/dev/null
        return 1
    }
    mv -f "$tmp" "$out" 2>/dev/null || {
        rm -f "$tmp" 2>/dev/null
        return 1
    }
    return 0
}

# Copy logins.json/key4.db as one unit. key4.db decrypts logins.json, so the
# pair may only move when the target has no logins of its own. An incomplete
# source pair is skipped instead of leaving an unreadable logins.json behind.
gecko_copy_logins_if_safe() {
    local src_logins="$1" src_key4="$2" dst_logins="$3" dst_key4="$4"

    if gecko_logins_json_has_entries "$dst_logins"; then
        log_warn "Target already has saved passwords; source passwords were not copied (target passwords preserved)"
        return 1
    fi
    if [ ! -f "$src_logins" ] || [ ! -f "$src_key4" ]; then
        log_warn "Source password files are incomplete; passwords were not copied"
        return 1
    fi

    if ! mkdir -p "$(dirname "$dst_logins")" "$(dirname "$dst_key4")" 2>/dev/null; then
        log_error "Password copy failed: could not prepare target shared_prefs"
        return 2
    fi
    local staged_logins="${dst_logins}.trestle-new"
    local staged_key4="${dst_key4}.trestle-new"
    local sfx
    rm -f "$staged_logins" "$staged_key4" "${staged_key4}-wal" \
        "${staged_key4}-shm" "${staged_key4}-journal" 2>/dev/null
    if ! cp -f "$src_logins" "$staged_logins" 2>/dev/null || [ ! -s "$staged_logins" ]; then
        rm -f "$staged_logins" 2>/dev/null
        log_error "Password copy failed: logins.json could not be staged; target passwords preserved"
        return 2
    fi
    if ! cp -f "$src_key4" "$staged_key4" 2>/dev/null; then
        rm -f "$staged_logins" "$staged_key4" 2>/dev/null
        log_error "Password copy failed: key4.db could not be staged; target passwords preserved"
        return 2
    fi
    for sfx in -wal -shm -journal; do
        if [ -e "${src_key4}${sfx}" ]; then
            if ! cp -f "${src_key4}${sfx}" "${staged_key4}${sfx}" 2>/dev/null; then
                rm -f "$staged_logins" "$staged_key4" "${staged_key4}-wal" \
                    "${staged_key4}-shm" "${staged_key4}-journal" 2>/dev/null
                log_error "Password copy failed: key4.db${sfx} could not be staged; target passwords preserved"
                return 2
            fi
        fi
    done

    for sfx in "" -wal -shm -journal; do
        if [ -e "${dst_key4}${sfx}" ] || [ -L "${dst_key4}${sfx}" ]; then
            if ! backup_path_checked "${dst_key4}${sfx}" "key4.db${sfx}"; then
                rm -f "$staged_logins" "$staged_key4" "${staged_key4}-wal" \
                    "${staged_key4}-shm" "${staged_key4}-journal" 2>/dev/null
                return 2
            fi
        fi
    done
    if ! backup_path_checked "$dst_logins" "logins.json"; then
        rm -f "$staged_logins" "$staged_key4" "${staged_key4}-wal" \
            "${staged_key4}-shm" "${staged_key4}-journal" 2>/dev/null
        return 2
    fi

    set -- "$staged_logins" "$dst_logins" "$staged_key4" "$dst_key4"
    for sfx in -wal -shm -journal; do
        if [ -e "${staged_key4}${sfx}" ]; then
            set -- "$@" "${staged_key4}${sfx}" "${dst_key4}${sfx}"
        fi
    done
    if ! atomic_replace_pairs "passwords (logins.json + key4.db)" "$@"; then
        rm -f "$staged_logins" "$staged_key4" "${staged_key4}-wal" \
            "${staged_key4}-shm" "${staged_key4}-journal" 2>/dev/null
        return 2
    fi
    for sfx in -wal -shm -journal; do
        if [ ! -e "${src_key4}${sfx}" ]; then
            rm -f "${dst_key4}${sfx}" 2>/dev/null || {
                log_error "Could not remove stale key4.db sidecar: key4.db${sfx}"
                return 2
            }
        fi
    done
    log_ok "Passwords copied: logins.json + key4.db"
    return 0
}

# Same-engine SQLite databases must be merged, not replaced: the target may
# already contain the user's own history, bookmarks and cookies. Stage the
# source copy beside the target and let the app merge it after the shell phase.
# The target file is never touched here, so a failed merge cannot lose data.
stage_gecko_merge_db() {
    local src="$1" dst="$2" kind="$3" sfx

    if [ ! -f "$src" ]; then
        return 1
    fi

    if [ ! -f "$dst" ]; then
        # A brand-new target profile has nothing to merge; copy directly.
        copy_db_with_sidecars "$src" "$dst" "$kind (new target database)"
        return $?
    fi

    for sfx in "" "-wal" "-shm" "-journal"; do
        rm -f "${dst}.trestle-src${sfx}" 2>/dev/null
    done

    if ! cp -f "$src" "${dst}.trestle-src" 2>/dev/null; then
        log_error "Could not stage $kind for merge; target database preserved"
        return 1
    fi
    for sfx in "-wal" "-shm" "-journal"; do
        if [ -e "${src}${sfx}" ]; then
            if ! cp -f "${src}${sfx}" "${dst}.trestle-src${sfx}" 2>/dev/null; then
                rm -f "${dst}.trestle-src" "${dst}.trestle-src-wal" \
                    "${dst}.trestle-src-shm" "${dst}.trestle-src-journal" 2>/dev/null
                log_error "Could not stage $kind${sfx} for merge; target database preserved"
                return 1
            fi
        fi
    done

    if [ ! -s "${dst}.trestle-src" ]; then
        rm -f "${dst}.trestle-src" 2>/dev/null
        log_error "Staged $kind is empty; target database preserved"
        return 1
    fi

    if ! printf '%s\t%s\t%s\n' "$kind" "${dst}.trestle-src" "$dst" >> "$MERGE_MANIFEST" 2>/dev/null; then
        rm -f "${dst}.trestle-src" "${dst}.trestle-src-wal" \
            "${dst}.trestle-src-shm" "${dst}.trestle-src-journal" 2>/dev/null
        log_error "Could not record $kind for merge; target database preserved"
        return 1
    fi
    log_info "Staged for merge: $kind ($(stat -c %s "${dst}.trestle-src" 2>/dev/null || echo '?') bytes)"
    return 0
}

# Stage a file or directory beside the destination and swap only after the
# copy succeeded. Unlike safe_cp, a failed stage leaves the old target in
# place. Used for data that is not merged (sessions, extension stores, ...).
replace_path_transactionally() {
    local src="$1" dst="$2" desc="$3"
    if [ ! -e "$src" ]; then
        log_info "Not present, skipped: $desc"
        return 1
    fi

    if ! mkdir -p "$(dirname "$dst")" 2>/dev/null; then
        log_error "Staging failed: $desc (target preserved)"
        return 2
    fi
    local staged="${dst}.trestle-new"
    rm -rf "$staged" 2>/dev/null
    if [ -d "$src" ]; then
        # Check cp directly. mkdir creates $staged even when the copy fails,
        # so testing only for the directory would install a partial store.
        mkdir -p "$staged" 2>/dev/null || {
            log_error "Staging failed: $desc (target preserved)"
            return 2
        }
        if ! cp -rf "$src/." "$staged/" 2>/dev/null; then
            rm -rf "$staged" 2>/dev/null
            log_error "Staging copy failed: $desc (target preserved)"
            return 2
        fi
    else
        if ! cp -f "$src" "$staged" 2>/dev/null; then
            rm -f "$staged" 2>/dev/null
            log_error "Staging copy failed: $desc (target preserved)"
            return 2
        fi
    fi
    if [ ! -e "$staged" ]; then
        rm -rf "$staged" 2>/dev/null
        log_error "Staging failed: $desc (target preserved)"
        return 2
    fi

    if ! backup_path_checked "$dst" "$desc"; then
        rm -rf "$staged" 2>/dev/null
        return 2
    fi
    if ! atomic_replace_pairs "$desc" "$staged" "$dst"; then
        rm -rf "$staged" 2>/dev/null
        return 2
    fi
    log_ok "Copied: $desc"
    return 0
}

# Post-copy SQLite integrity spot-check. Warn-only: a warning flows into
# the result screen, but a pre-existing target issue must not fail a copy
# that itself succeeded. No-op without a sqlite3 binary.
verify_sqlite() {
    local path="$1" desc="$2"
    [ -n "$SQLITE3_BIN" ] && [ -f "$path" ] || return 0
    local out
    out=$("$SQLITE3_BIN" "$path" "PRAGMA quick_check;" 2>/dev/null | head -1)
    case "$out" in
        ok) log_ok "SQLite quick_check ok: $desc" ;;
        *) log_warn "SQLite quick_check failed: $desc (${out:-no output})" ;;
    esac
}

# ============================================================
#  PERMISSIONS
# ============================================================
fix_perms() {
    local path="$1" uid="$2"
    if [ -z "$uid" ] || [ ! -e "$path" ]; then
        log_error "Failed to fix permissions: $path"
        return 1
    fi
    local rc=0
    chown -R "${uid}:${uid}" "$path" 2>/dev/null || rc=1
    find "$path" -type d -exec chmod 700 {} \; 2>/dev/null || rc=1
    find "$path" -type f -exec chmod 600 {} \; 2>/dev/null || rc=1
    if command -v restorecon >/dev/null 2>&1; then
        restorecon -RF "$path" 2>/dev/null || true
    fi
    if [ "$rc" -ne 0 ]; then
        log_warn "Permissions could not be fully restored: $path"
        return 1
    fi
    log_ok "Permissions fixed: $path"
}

# ============================================================
#  BACKUP MANIFEST
# ============================================================
save_manifest() {
    if [ -n "$BACKUP_DIR" ]; then
        local target="$1"
        local engine="$2"
        local profile="$3"
        local data_dir="${4:-}"
        local base_dir="${5:-}"
        local kind="${6:-profile}"
        local payload_files payload_bytes
        payload_files=$(find "${BACKUP_DIR}" -type f 2>/dev/null | wc -l)
        payload_bytes=$(du -sb "${BACKUP_DIR}" 2>/dev/null | awk '{print $1}')
        if ! cat > "${BACKUP_DIR}/manifest.txt" << MFEOF
TARGET=$target
TARGET_PACKAGE=$target
ENGINE=$engine
PROFILE=$profile
TARGET_PROFILE=$profile
DATA_DIR=$data_dir
TARGET_DATA_DIR=$data_dir
BASE_DIR=$base_dir
TARGET_BASE=$base_dir
BACKUP_KIND=$kind
PAYLOAD_FILES=$payload_files
PAYLOAD_BYTES=$payload_bytes
DATE=$(date)
MFEOF
        then
            log_error "Could not write backup manifest in $BACKUP_DIR"
            return 1
        fi
        if ! touch "${BACKUP_DIR}/COMPLETE" 2>/dev/null; then
            log_error "Could not mark backup complete in $BACKUP_DIR"
            return 1
        fi
    fi
    return 0
}

# ============================================================
#  ROLLBACK
# ============================================================
perform_rollback() {
    local backup_dir="$1"
    local manifest="${backup_dir}/manifest.txt"
    [ -f "$manifest" ] || manifest="${backup_dir}/rollback_manifest.txt"
    if [ ! -f "$manifest" ]; then
        log_error "Rollback manifest not found in $backup_dir"
        return 1
    fi

    local target_pkg engine target_profile target_data_dir backup_kind target_base
    target_pkg=$(grep -m1 '^TARGET_PACKAGE=' "$manifest" | cut -d'=' -f2-)
    [ -z "$target_pkg" ] && target_pkg=$(grep -m1 '^TARGET=' "$manifest" | cut -d'=' -f2-)
    engine=$(grep -m1 '^ENGINE=' "$manifest" | cut -d'=' -f2-)
    target_profile=$(grep -m1 '^TARGET_PROFILE=' "$manifest" | cut -d'=' -f2-)
    [ -z "$target_profile" ] && target_profile=$(grep -m1 '^PROFILE=' "$manifest" | cut -d'=' -f2-)
    target_data_dir=$(grep -m1 '^TARGET_DATA_DIR=' "$manifest" | cut -d'=' -f2-)
    [ -z "$target_data_dir" ] && target_data_dir=$(grep -m1 '^DATA_DIR=' "$manifest" | cut -d'=' -f2-)
    target_base=$(grep -m1 '^TARGET_BASE=' "$manifest" | cut -d'=' -f2-)
    [ -z "$target_base" ] && target_base=$(grep -m1 '^BASE_DIR=' "$manifest" | cut -d'=' -f2-)
    backup_kind=$(grep -m1 '^BACKUP_KIND=' "$manifest" | cut -d'=' -f2-)

    if [ -z "$target_pkg" ]; then
        log_error "Rollback manifest has no target package"
        return 1
    fi

    local restore_from restore_to
    if [ "$engine" = "GECKO" ] || [ "$backup_kind" = "files" ]; then
        restore_from="${backup_dir}/target_files"
        [ -d "$restore_from" ] || restore_from="${backup_dir}/target_original_files"
        if [ -z "$target_data_dir" ] && [ -n "$target_profile" ]; then
            # .../files/mozilla/<profile> -> /data/data/<pkg>
            target_data_dir=$(dirname "$(dirname "$(dirname "$target_profile")")")
        fi
        restore_to="${target_data_dir}/files"
    else
        restore_from="${backup_dir}/target_original_profile"
        [ -d "$restore_from" ] || restore_from="${backup_dir}/target_profile"
        restore_to="$target_profile"
    fi

    if [ ! -d "$restore_from" ] || [ -z "$restore_to" ]; then
        log_error "Backup payload missing for $target_pkg"
        return 1
    fi

    log_info "Restoring $target_pkg from $restore_from"
    stop_pkg "$target_pkg"
    # Stage beside the destination and swap only on success, so a failed
    # or interrupted copy never leaves the target gutted.
    local stage="${restore_to}.trestle-stage"
    local old_dir="${restore_to}.trestle-old"
    rm -rf "$stage" "$old_dir" 2>/dev/null
    mkdir -p "$stage" 2>/dev/null
    if ! cp -rf "${restore_from}/." "${stage}/" 2>/dev/null; then
        rm -rf "$stage" 2>/dev/null
        log_error "Could not stage backup payload for $restore_to"
        return 1
    fi
    if [ -e "$restore_to" ]; then
        mv "$restore_to" "$old_dir" 2>/dev/null || {
            rm -rf "$stage" 2>/dev/null
            log_error "Could not set aside current profile at $restore_to"
            return 1
        }
    fi
    if ! mv "$stage" "$restore_to" 2>/dev/null; then
        [ -e "$old_dir" ] && mv "$old_dir" "$restore_to" 2>/dev/null
        rm -rf "$stage" 2>/dev/null
        log_error "Could not install restored profile at $restore_to"
        return 1
    fi
    rm -rf "$old_dir" 2>/dev/null

    local restore_failed=0
    if [ "$engine" = "GECKO" ] || [ "$backup_kind" = "files" ]; then
        if [ -d "${backup_dir}/target_shared_prefs" ] && [ -n "$target_data_dir" ]; then
            if ! replace_path_transactionally "${backup_dir}/target_shared_prefs" \
                "${target_data_dir}/shared_prefs" "shared_prefs rollback"; then
                restore_failed=1
            fi
        fi
    else
        if [ -z "$target_base" ] && [ -n "$target_profile" ]; then
            target_base=$(dirname "$target_profile")
        fi
        if [ -n "$target_base" ] && [ -f "${backup_dir}/target_local_state/Local State" ]; then
            if ! replace_path_transactionally "${backup_dir}/target_local_state/Local State" \
                "${target_base}/Local State" "Local State rollback"; then
                restore_failed=1
            fi
        fi
    fi

    local uid perm_failed=0
    uid=$(get_uid "$target_pkg")
    if [ -n "$uid" ]; then
        fix_perms "$restore_to" "$uid" || perm_failed=1
        if [ "$engine" = "GECKO" ] || [ "$backup_kind" = "files" ]; then
            if [ -d "${target_data_dir}/shared_prefs" ]; then
                fix_perms "${target_data_dir}/shared_prefs" "$uid" || perm_failed=1
            fi
        elif [ -n "$target_base" ] && [ -f "${target_base}/Local State" ]; then
            chown "${uid}:${uid}" "${target_base}/Local State" 2>/dev/null || perm_failed=1
            chmod 600 "${target_base}/Local State" 2>/dev/null || perm_failed=1
        fi
    else
        log_warn "Could not determine UID for $target_pkg; permissions not changed"
        perm_failed=1
    fi
    if [ "$restore_failed" -ne 0 ]; then
        log_error "Rollback could not restore every preference file for $target_pkg"
        return 1
    fi
    if [ "$perm_failed" -ne 0 ]; then
        log_warn "Rollback copied the backup but permissions need attention"
        return 1
    fi
    log_ok "Rollback completed for $target_pkg"
    return 0
}

log_info "common.sh v3 loaded"
