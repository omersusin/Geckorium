#!/system/bin/sh
# ============================================================
#  common.sh v4: shared helpers of all migration scripts
# ============================================================

# Allow tests to source this file with an isolated work/log directory. The
# migration scripts never set these variables, so production paths are kept.
WORK_DIR="${WORK_DIR:-/data/local/tmp/geckorium}"
LOG_FILE="${LOG_FILE:-${WORK_DIR}/migration.log}"
JOURNAL_FILE="${JOURNAL_FILE:-${WORK_DIR}/journal.tsv}"
EXTENSION_SELECTION_FILE="${EXTENSION_SELECTION_FILE:-${WORK_DIR}/extension_selection.tsv}"
BACKUP_DIR=""
PRECHANGE_DIR=""
# Written by the Gecko script, consumed by Kotlin after the script exits.
# Each line is: kind<TAB>staged-source<TAB>target.
MERGE_MANIFEST="${MERGE_MANIFEST:-${WORK_DIR}/gecko_merge_pending.tsv}"

# Script protocol state. Stdout carries only EV lines; human logs stay on
# stderr and in the root-private log file.
PROTOCOL_ACTIVE=0
PROTOCOL_ENDED=0
FINISHING=0
CURRENT_PHASE=0
EVENT_SEQ=0
ITEM_ERRORS=0
TARGET_CHANGED=0
FAIL_FAST="${FAIL_FAST:-0}"
HASH_MODE="${HASH_MODE:-none}"
ERROR_MARKER="${WORK_DIR}/.protocol_error"

# Android 8 ships no awk. Every root manager brings a busybox that has one.
if ! command -v awk >/dev/null 2>&1; then
    for GECK_BUSYBOX in /data/adb/magisk/busybox /data/adb/ksu/bin/busybox \
        /data/adb/ap/bin/busybox; do
        if [ -x "$GECK_BUSYBOX" ]; then
            awk() { "$GECK_BUSYBOX" awk "$@"; }
            break
        fi
    done
fi

# ============================================================
#  LOG: stderr + root-private file only (never shared storage)
# ============================================================
# awk, not sed: the sed of Android 14 (toybox 0.8.9) crashes on these
# expressions when an earlier line holds a non-ASCII character. The old code
# then kept the log as it was, with every address in it.
redact_log() {
    awk '
        BEGIN {
            url = "https?://[^[:space:]\"\047]+"
            mail = "[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+[.][A-Za-z][A-Za-z]+"
            shared = "/(storage/emulated/[0-9]+|sdcard)/[^[:space:]\"\047]*"
            secret = "(sxsrf|sca_esv|ei|ved|usg|gclid|fbclid|token|access_token|refresh_token|id_token|auth|authorization|api_key|apikey|key|secret|password|passwd|session|sessionid|sid|sig|signature|code|email)=[^&[:space:]\"\047]*"
        }
        {
            line = $0
            gsub(url, "[url]", line)
            gsub(mail, "[email]", line)
            gsub(shared, "[path]", line)
            done = ""
            while (match(line, secret)) {
                hit = substr(line, RSTART, RLENGTH)
                done = done substr(line, 1, RSTART - 1) substr(hit, 1, index(hit, "=")) "[redacted]"
                line = substr(line, RSTART + RLENGTH)
            }
            print done line
        }
    ' "$1" 2>/dev/null
}

redact_log_file() {
    local file="$1" tmp
    [ -f "$file" ] || return 0
    tmp="${file}.redact.$$"
    if redact_log "$file" > "$tmp" 2>/dev/null && mv -f "$tmp" "$file" 2>/dev/null; then
        chmod 600 "$file" 2>/dev/null || true
        return 0
    fi
    # A log that cannot be cleaned must not stay on the device.
    rm -f "$tmp" 2>/dev/null || true
    echo "[WARN] Log removed: it could not be redacted" > "$file" 2>/dev/null || true
    chmod 600 "$file" 2>/dev/null || true
    return 1
}

# No automatic copy to shared storage. Leaves the log and journal root-private
# 0600 and redacts URL/token/email/storage-path material on every export path.
export_log() {
    redact_log_file "$LOG_FILE"
    redact_log_file "$JOURNAL_FILE"
}

allocate_backup_dir() {
    local tries=0 stamp dir
    while [ "$tries" -lt 5 ]; do
        stamp=$(date +%Y%m%d_%H%M%S 2>/dev/null) || stamp=""
        case "$stamp" in
            [0-9][0-9][0-9][0-9][0-9][0-9][0-9][0-9]_[0-9][0-9][0-9][0-9][0-9][0-9]) ;;
            *) return 1 ;;
        esac
        dir="${WORK_DIR}/backup_${stamp}"
        # mkdir without -p claims the name atomically so an existing backup is
        # never reused or overwritten.
        if mkdir "$dir" 2>/dev/null; then
            printf '%s' "$dir"
            return 0
        fi
        [ -e "$dir" ] || return 1
        tries=$((tries + 1))
        [ "$tries" -lt 5 ] && sleep 1
    done
    return 1
}

# mode "rollback" initializes logging only; standalone rollback must not create
# an empty transfer backup directory.
log_init() {
    local mode="${1:-migration}"
    umask 077
    mkdir -p "$WORK_DIR" 2>/dev/null || return 1
    chmod 700 "$WORK_DIR" 2>/dev/null || true
    local stamp
    if [ "$mode" = "rollback" ]; then
        # Standalone rollback has its own explicit pre-rollback safety backup;
        # no new transfer backup directory or prechange mirror is allocated.
        BACKUP_DIR=""
        PRECHANGE_DIR=""
    else
        local allocated
        if ! allocated=$(allocate_backup_dir); then
            echo "[ERR] Could not allocate a unique backup directory in $WORK_DIR" >&2
            return 1
        fi
        BACKUP_DIR="$allocated"
        stamp="${BACKUP_DIR##*/backup_}"
        PRECHANGE_DIR="${WORK_DIR}/prechange_${stamp}_$$"
        if ! mkdir -p "$PRECHANGE_DIR" 2>/dev/null; then
            rmdir "$BACKUP_DIR" 2>/dev/null || true
            BACKUP_DIR=""
            PRECHANGE_DIR=""
            echo "[ERR] Could not create pre-change backup directory in $WORK_DIR" >&2
            return 1
        fi
        chmod 700 "$BACKUP_DIR" 2>/dev/null || true
        chmod 700 "$PRECHANGE_DIR" 2>/dev/null || true
    fi
    echo "=== Migration Log - $(date) ===" > "$LOG_FILE" 2>/dev/null || return 1
    chmod 600 "$LOG_FILE" 2>/dev/null || true
    trap export_log EXIT
    return 0
}

log_update_phase() {
    case "$*" in
        PHASE\ [0-9]*:*)
            local p
            p=$(printf '%s\n' "$*" | sed -n 's/^PHASE \([0-9][0-9]*\):.*/\1/p')
            case "$p" in
                ''|*[!0-9]*) ;;
                *)
                    if [ "$p" != "$CURRENT_PHASE" ]; then
                        CURRENT_PHASE="$p"
                        if [ "$PROTOCOL_ACTIVE" = "1" ] && \
                           [ "$FINISHING" != "1" ] && [ "$PROTOCOL_ENDED" != "1" ]; then
                            emit_event "$p" "PHASE" "PHASE" "$p" "START" 0
                        fi
                    fi
                    ;;
            esac
            ;;
    esac
}

log_info() {
    log_update_phase "$*"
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
    if [ "$PROTOCOL_ACTIVE" = "1" ] && \
       [ "$FINISHING" != "1" ] && [ "$PROTOCOL_ENDED" != "1" ]; then
        : > "$ERROR_MARKER" 2>/dev/null || true
        chmod 600 "$ERROR_MARKER" 2>/dev/null || true
        ITEM_ERRORS=$((ITEM_ERRORS + 1))
        check_protocol_control
    fi
}

log_phase() {
    echo "[PHASE] $*" >&2
    echo "[PHASE] $*" >> "$LOG_FILE" 2>/dev/null
}

# ============================================================
#  SCRIPT PROTOCOL + TRANSACTION JOURNAL
# ============================================================
sanitize_event_field() {
    printf '%s' "$1" | tr '\t\r\n' '   ' | LC_ALL=C sed 's/[^ -~]//g' | cut -c1-200
}

# Per-extension selection file written by the app before a migration.
# Missing file means "all eligible extensions"; MODE=include/exclude lists IDs.
extension_selected() {
    local id="$1" mode
    [ -f "$EXTENSION_SELECTION_FILE" ] || return 0
    mode=$(sed -n 's/^MODE=//p' "$EXTENSION_SELECTION_FILE" 2>/dev/null | head -n 1)
    case "$mode" in
        include) grep -Fqx "ID=${id}" "$EXTENSION_SELECTION_FILE" 2>/dev/null ;;
        exclude) ! grep -Fqx "ID=${id}" "$EXTENSION_SELECTION_FILE" 2>/dev/null ;;
        *) return 0 ;;
    esac
}

journal_append() {
    [ -n "$JOURNAL_FILE" ] || return 0
    umask 077
    printf '%s\n' "$1" >> "$JOURNAL_FILE" 2>/dev/null || true
    chmod 600 "$JOURNAL_FILE" 2>/dev/null || true
}

journal_set_backup() {
    local path="$1"
    [ -n "$path" ] || return 0
    journal_append "$(printf 'BACKUP\t%s\t%s' \
        "$(date +%s 2>/dev/null || echo 0)" "$path")"
}

emit_event() {
    [ "$PROTOCOL_ACTIVE" = "1" ] || return 0
    local phase="$1" code="$2" item_type="$3" item_id="$4" status="$5" bytes="$6"
    case "$phase" in ''|*[!0-9]*) phase="$CURRENT_PHASE" ;; esac
    case "$bytes" in ''|*[!0-9]*) bytes=0 ;; esac
    code=$(sanitize_event_field "$code"); [ -n "$code" ] || code="EVENT"
    item_type=$(sanitize_event_field "$item_type"); [ -n "$item_type" ] || item_type="ITEM"
    item_id=$(sanitize_event_field "$item_id"); [ -n "$item_id" ] || item_id="-"
    status=$(sanitize_event_field "$status"); [ -n "$status" ] || status="UNKNOWN"
    EVENT_SEQ=$((EVENT_SEQ + 1))
    printf 'EV\t%s\t%s\t%s\t%s\t%s\t%s\t%s\n' \
        "$EVENT_SEQ" "$phase" "$code" "$item_type" "$item_id" "$status" "$bytes"
    local epoch
    epoch=$(date +%s 2>/dev/null || echo 0)
    journal_append "$(printf 'EV\t%s\tEV\t%s\t%s\t%s\t%s\t%s\t%s\t%s' \
        "$epoch" "$EVENT_SEQ" "$phase" "$code" "$item_type" "$item_id" "$status" "$bytes")"
}

protocol_init() {
    local engine="${1:-UNKNOWN}"
    mkdir -p "$WORK_DIR" 2>/dev/null
    chmod 700 "$WORK_DIR" 2>/dev/null || true
    JOURNAL_FILE="${JOURNAL_FILE:-${WORK_DIR}/journal.tsv}"
    if [ -f "$JOURNAL_FILE" ] && [ -s "$JOURNAL_FILE" ]; then
        if ! grep -q '^END' "$JOURNAL_FILE" 2>/dev/null; then
            local stamp archive
            stamp=$(date +%Y%m%d_%H%M%S 2>/dev/null || echo unknown)
            archive="${JOURNAL_FILE%.tsv}_interrupted_${stamp}_$$.tsv"
            mv -f "$JOURNAL_FILE" "$archive" 2>/dev/null || true
        fi
    fi
    : > "$JOURNAL_FILE" 2>/dev/null || true
    chmod 600 "$JOURNAL_FILE" 2>/dev/null || true
    # Only the stale error marker is reset here. The app clears any stale
    # cancel_requested file before launch, so a cancel requested while the
    # script is starting is never deleted by the script itself.
    rm -f "$ERROR_MARKER" 2>/dev/null || true
    PROTOCOL_ACTIVE=1
    PROTOCOL_ENDED=0
    FINISHING=0
    CURRENT_PHASE=0
    EVENT_SEQ=0
    ITEM_ERRORS=0
    TARGET_CHANGED=0
    local epoch stamp id
    epoch=$(date +%s 2>/dev/null || echo 0)
    stamp=$(date +%Y%m%d_%H%M%S 2>/dev/null || echo unknown)
    id="transfer_${stamp}_$$"
    journal_append "$(printf 'GECKORIUM_JOURNAL_V1\t%s\t%s\t%s\t%s\t%s' \
        "$id" "$epoch" "${SRC:-}" "${DST:-}" "$engine")"
    emit_event 0 "START" "TRANSFER" "${SRC:-}" "RUNNING" 0
}

# Protocol events without touching the transfer journal. Used by rollback,
# which must not overwrite an interrupted transfer journal.
protocol_init_ephemeral() {
    local label="${1:-ROLLBACK}"
    PROTOCOL_ACTIVE=1
    PROTOCOL_ENDED=0
    # FINISHING suppresses recursive cancel/fail-fast control handling while
    # the standalone rollback reports its own outcome.
    FINISHING=1
    CURRENT_PHASE=0
    EVENT_SEQ=0
    ITEM_ERRORS=0
    TARGET_CHANGED=0
    JOURNAL_FILE=""
    emit_event 0 "START" "TRANSFER" "$label" "RUNNING" 0
}

protocol_finish() {
    local code="$1" status="${2:-}"
    if [ "$PROTOCOL_ENDED" = "1" ]; then
        exit "$code"
    fi
    PROTOCOL_ENDED=1
    FINISHING=1
    if [ -z "$status" ]; then
        case "$code" in
            0) status="COMPLETE" ;;
            10) status="PARTIAL" ;;
            20) status="VALIDATION_FAILED" ;;
            21) status="ROLLED_BACK" ;;
            22) status="ROLLBACK_INCOMPLETE" ;;
            30) status="CANCELLED" ;;
            31) status="CANCEL_ROLLBACK_INCOMPLETE" ;;
            *) status="FAILED" ;;
        esac
    fi
    if [ "$PROTOCOL_ACTIVE" = "1" ]; then
        emit_event "$CURRENT_PHASE" "END" "TRANSFER" "${SRC:-}" "$status" 0
        journal_append "$(printf 'END\t%s\t%s' \
            "$(date +%s 2>/dev/null || echo 0)" "$code")"
    fi
    export_log
    exit "$code"
}

validation_fail() {
    local msg="${1:-}"
    FINISHING=1
    [ -n "$msg" ] && log_error "$msg"
    if [ "$PROTOCOL_ACTIVE" = "1" ]; then
        protocol_finish 20 "VALIDATION_FAILED"
    fi
    export_log
    exit 20
}

check_protocol_control() {
    [ "$PROTOCOL_ACTIVE" = "1" ] || return 0
    [ "$FINISHING" = "1" ] && return 0
    if [ -f "${WORK_DIR}/cancel_requested" ]; then
        log_warn "Cancellation requested"
        if [ "$TARGET_CHANGED" = "1" ]; then
            rollback_and_exit 30 31
        fi
        protocol_finish 30 "CANCELLED"
    fi
    if [ "$FAIL_FAST" = "1" ] && [ -f "$ERROR_MARKER" ] && [ "$TARGET_CHANGED" = "1" ]; then
        log_warn "Fail-fast: an item failed; rolling back the target"
        rollback_and_exit 21 22
    fi
}

protocol_item_ok() {
    local item_type="$1" item_id="$2" code="${3:-OK}" bytes="${4:-0}"
    emit_event "$CURRENT_PHASE" "$code" "$item_type" "$item_id" "OK" "$bytes"
}

protocol_item_failed() {
    local item_type="$1" item_id="$2" bytes="${3:-0}"
    emit_event "$CURRENT_PHASE" "ERR" "$item_type" "$item_id" "FAILED" "$bytes"
    check_protocol_control
}

mark_target_changed() {
    TARGET_CHANGED=1
    if [ "$PROTOCOL_ACTIVE" = "1" ]; then
        journal_append "$(printf 'STATE\t%s\tTARGET_CHANGED' "$(date +%s 2>/dev/null || echo 0)")"
        emit_event "$CURRENT_PHASE" "TARGET_CHANGED" "STATE" "${DST:-target}" "CHANGING" 0
    fi
}

rollback_and_exit() {
    local rolled_code="$1" incomplete_code="$2" reason="${3:-}"
    FINISHING=1
    [ -n "$reason" ] && log_warn "$reason"
    if [ "$TARGET_CHANGED" != "1" ]; then
        protocol_finish 20 "VALIDATION_FAILED"
    fi
    if [ -z "$BACKUP_DIR" ] || [ ! -d "$BACKUP_DIR" ]; then
        log_error "Rollback requested but the target backup is unavailable"
        protocol_finish "$incomplete_code"
    fi
    if perform_rollback "$BACKUP_DIR"; then
        protocol_finish "$rolled_code"
    else
        protocol_finish "$incomplete_code"
    fi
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
        validation_fail "Root access required!"
    fi
    log_ok "Root verified"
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

pkg_running() {
    command -v pidof >/dev/null 2>&1 && pidof "$1" >/dev/null 2>&1
}

# True when the user is looking at the package right now.
pkg_in_foreground() {
    dumpsys activity activities 2>/dev/null |
        grep -E 'topResumedActivity|mResumedActivity|ResumedActivity:' |
        grep -Fq " $1/"
}

stop_pkg() {
    local tries=0
    log_info "Stopping: $1"
    am force-stop "$1" 2>/dev/null
    # Wait for the process to go away, not for a fixed time.
    while pkg_running "$1" && [ "$tries" -lt 20 ]; do
        sleep 0.1
        tries=$((tries + 1))
    done
    if pkg_running "$1"; then
        log_warn "Still running after force-stop: $1 (copy may be overwritten)"
    else
        log_ok "Stopped: $1"
    fi
}

# Browsers write their tab list and preferences from onStop(). force-stop kills
# the process without that callback. The callback already happened when another
# app (normally Geckorium) is in front, so only a browser that is on the screen
# right now needs the Home key. Pressing Home every time only hid Geckorium.
graceful_stop_pkg() {
    if pkg_running "$1"; then
        if pkg_in_foreground "$1"; then
            log_info "Pausing for flush: $1"
            input keyevent 3 >/dev/null 2>&1 || true
            sleep 2
        else
            sleep 1
        fi
    fi
    stop_pkg "$1"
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
        validation_fail "INSUFFICIENT DISK SPACE!"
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
    tmp="${file}.geckorium-sed.$$"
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
ensure_prechange_dir() {
    if [ -z "$PRECHANGE_DIR" ]; then
        local stamp
        stamp=$(date +%Y%m%d_%H%M%S 2>/dev/null || echo unknown)
        PRECHANGE_DIR="${WORK_DIR}/prechange_${stamp}_$$"
    fi
    mkdir -p "$PRECHANGE_DIR" 2>/dev/null || return 1
    chmod 700 "$PRECHANGE_DIR" 2>/dev/null || true
    return 0
}

backup_path_checked() {
    local path="$1" desc="${2:-$1}"
    [ -e "$path" ] || [ -L "$path" ] || return 0
    [ -n "$BACKUP_DIR" ] || return 0
    if ! ensure_prechange_dir; then
        log_error "Backup directory could not be prepared: $desc"
        return 1
    fi
    local bk="${PRECHANGE_DIR}/$(printf '%s' "$path" | tr '/' '_')"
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
    local list="${WORK_DIR}/.geckorium_swap.$$"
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
        old="${dst}.geckorium-old"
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
            old="${dst}.geckorium-old"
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
        rm -rf "${dst}.geckorium-old" 2>/dev/null
    done < "$list"
    rm -f "$list" 2>/dev/null
    return 0
}

safe_cp() {
    local src="$1" dst="$2" desc="$3"

    check_protocol_control
    if [ ! -e "$src" ]; then
        # Optional files are normal to miss (Secure Preferences, Login Data,
        # extension folders, ...). Do not turn every one into a scary warning.
        log_info "Not present, skipped: $desc"
        return 1
    fi

    if ! mkdir -p "$(dirname "$dst")" 2>/dev/null; then
        log_error "Copy failed: $desc"
        protocol_item_failed "FILE" "$desc"
        return 2
    fi
    local staged="${dst}.geckorium-new"
    rm -rf "$staged" 2>/dev/null
    if [ -d "$src" ]; then
        mkdir -p "$staged" 2>/dev/null || {
            log_error "Copy failed: $desc"
            protocol_item_failed "FILE" "$desc"
            return 2
        }
        if [ -d "$dst" ]; then
            # Keep target-only entries when merging a directory, but build the
            # merged result aside so a failed copy never leaves it half-written.
            if ! cp -rf "$dst/." "$staged/" 2>/dev/null; then
                rm -rf "$staged" 2>/dev/null
                log_error "Copy failed: $desc"
                protocol_item_failed "FILE" "$desc"
                return 2
            fi
        fi
        if ! cp -rf "$src/." "$staged/" 2>/dev/null; then
            rm -rf "$staged" 2>/dev/null
            log_error "Copy failed: $desc"
            protocol_item_failed "FILE" "$desc"
            return 2
        fi
    else
        if ! cp -f "$src" "$staged" 2>/dev/null; then
            rm -f "$staged" 2>/dev/null
            log_error "Copy failed: $desc"
            protocol_item_failed "FILE" "$desc"
            return 2
        fi
    fi

    if ! backup_path_checked "$dst" "$desc"; then
        rm -rf "$staged" 2>/dev/null
        protocol_item_failed "FILE" "$desc"
        return 2
    fi
    if ! atomic_replace_pairs "$desc" "$staged" "$dst"; then
        rm -rf "$staged" 2>/dev/null
        protocol_item_failed "FILE" "$desc"
        return 2
    fi
    local copied_bytes
    if [ -d "$dst" ]; then
        copied_bytes=$(find "$dst" -type f -exec stat -c '%s' {} + 2>/dev/null | awk '{s+=$1} END{printf "%.0f", s+0}')
    else
        copied_bytes=$(stat -c '%s' "$dst" 2>/dev/null || echo 0)
    fi
    log_ok "Copied: $desc"
    protocol_item_ok "FILE" "$desc" "OK" "${copied_bytes:-0}"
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
# place unless every source file was staged successfully. `-shm` is never
# copied; it is shared memory rebuilt by SQLite, not durable data.
copy_db_with_sidecars() {
    local src="$1" dst="$2" desc="$3" sfx
    check_protocol_control
    if [ ! -e "$src" ]; then
        log_info "Not present, skipped: $desc"
        return 1
    fi

    if ! mkdir -p "$(dirname "$dst")" 2>/dev/null; then
        log_error "Copy failed: $desc"
        protocol_item_failed "DB" "$desc"
        return 2
    fi
    local staged="${dst}.geckorium-new"
    rm -f "$staged" "${staged}-wal" "${staged}-shm" "${staged}-journal" 2>/dev/null
    if ! cp -f "$src" "$staged" 2>/dev/null; then
        rm -f "$staged" 2>/dev/null
        log_error "Copy failed: $desc"
        protocol_item_failed "DB" "$desc"
        return 2
    fi
    for sfx in -wal -journal; do
        if [ -e "${src}${sfx}" ]; then
            if ! cp -f "${src}${sfx}" "${staged}${sfx}" 2>/dev/null; then
                rm -f "$staged" "${staged}-wal" "${staged}-shm" "${staged}-journal" 2>/dev/null
                log_error "Copy failed: ${desc}${sfx}"
                protocol_item_failed "DB" "$desc"
                return 2
            fi
        fi
    done

    for sfx in "" -wal -journal; do
        if [ -e "${dst}${sfx}" ] || [ -L "${dst}${sfx}" ]; then
            if ! backup_path_checked "${dst}${sfx}" "${desc}${sfx}"; then
                rm -f "$staged" "${staged}-wal" "${staged}-shm" "${staged}-journal" 2>/dev/null
                protocol_item_failed "DB" "$desc"
                return 2
            fi
        fi
    done

    set -- "$staged" "$dst"
    for sfx in -wal -journal; do
        if [ -e "${staged}${sfx}" ]; then
            set -- "$@" "${staged}${sfx}" "${dst}${sfx}"
        fi
    done
    if ! atomic_replace_pairs "$desc" "$@"; then
        rm -f "$staged" "${staged}-wal" "${staged}-shm" "${staged}-journal" 2>/dev/null
        protocol_item_failed "DB" "$desc"
        return 2
    fi

    # Stale target sidecars from an older layout must not survive next to the
    # newly installed main database. -shm is always removed.
    rm -f "${dst}-shm" 2>/dev/null || true
    for sfx in -wal -journal; do
        if [ ! -e "${src}${sfx}" ]; then
            rm -f "${dst}${sfx}" 2>/dev/null || {
                log_error "Could not remove stale sidecar: ${desc}${sfx}"
                protocol_item_failed "DB" "$desc"
                return 2
            }
        fi
    done
    local copied_bytes
    copied_bytes=$(stat -c '%s' "$dst" 2>/dev/null || echo 0)
    log_ok "Copied: $desc"
    protocol_item_ok "DB" "$desc" "OK" "${copied_bytes:-0}"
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
    local tmp="${out}.geckorium-tmp.$$"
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
    local tmp="${out}.geckorium-tmp.$$"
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
        protocol_item_ok "AUTH" "passwords" "SKIPPED" 0
        return 1
    fi
    if [ ! -f "$src_logins" ] || [ ! -f "$src_key4" ]; then
        log_warn "Source password files are incomplete; passwords were not copied"
        protocol_item_ok "AUTH" "passwords" "SKIPPED" 0
        return 1
    fi

    if ! mkdir -p "$(dirname "$dst_logins")" "$(dirname "$dst_key4")" 2>/dev/null; then
        log_error "Password copy failed: could not prepare target shared_prefs"
        protocol_item_failed "AUTH" "passwords"
        return 2
    fi
    local staged_logins="${dst_logins}.geckorium-new"
    local staged_key4="${dst_key4}.geckorium-new"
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
        rm -f "${dst}.geckorium-src${sfx}" 2>/dev/null
    done

    if ! cp -f "$src" "${dst}.geckorium-src" 2>/dev/null; then
        log_error "Could not stage $kind for merge; target database preserved"
        return 1
    fi
    for sfx in "-wal" "-shm" "-journal"; do
        if [ -e "${src}${sfx}" ]; then
            if ! cp -f "${src}${sfx}" "${dst}.geckorium-src${sfx}" 2>/dev/null; then
                rm -f "${dst}.geckorium-src" "${dst}.geckorium-src-wal" \
                    "${dst}.geckorium-src-shm" "${dst}.geckorium-src-journal" 2>/dev/null
                log_error "Could not stage $kind${sfx} for merge; target database preserved"
                return 1
            fi
        fi
    done

    if [ ! -s "${dst}.geckorium-src" ]; then
        rm -f "${dst}.geckorium-src" 2>/dev/null
        log_error "Staged $kind is empty; target database preserved"
        return 1
    fi

    if ! printf '%s\t%s\t%s\n' "$kind" "${dst}.geckorium-src" "$dst" >> "$MERGE_MANIFEST" 2>/dev/null; then
        rm -f "${dst}.geckorium-src" "${dst}.geckorium-src-wal" \
            "${dst}.geckorium-src-shm" "${dst}.geckorium-src-journal" 2>/dev/null
        log_error "Could not record $kind for merge; target database preserved"
        return 1
    fi
    log_info "Staged for merge: $kind ($(stat -c %s "${dst}.geckorium-src" 2>/dev/null || echo '?') bytes)"
    return 0
}

# Stage a file or directory beside the destination and swap only after the
# copy succeeded. Unlike safe_cp, a failed stage leaves the old target in
# place. Used for data that is not merged (sessions, extension stores, ...).
replace_path_transactionally() {
    local src="$1" dst="$2" desc="$3"
    check_protocol_control
    if [ ! -e "$src" ]; then
        log_info "Not present, skipped: $desc"
        return 1
    fi

    if ! mkdir -p "$(dirname "$dst")" 2>/dev/null; then
        log_error "Staging failed: $desc (target preserved)"
        return 2
    fi
    local staged="${dst}.geckorium-new"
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
        protocol_item_failed "PATH" "$desc"
        return 2
    fi
    local copied_bytes
    if [ -d "$dst" ]; then
        copied_bytes=$(find "$dst" -type f -exec stat -c '%s' {} \; 2>/dev/null | awk '{s+=$1} END{print s+0}')
    else
        copied_bytes=$(stat -c '%s' "$dst" 2>/dev/null || echo 0)
    fi
    log_ok "Copied: $desc"
    protocol_item_ok "PATH" "$desc" "OK" "${copied_bytes:-0}"
    return 0
}

# SQLite integrity/checkpoint checks are performed by the app's Android
# SQLite snapshot pass; Android ships no sqlite3 binary and we never depend
# on one here.
verify_sqlite() {
    log_info "SQLite verification deferred to Android SQLite snapshot pass: $2"
    return 0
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
    find "$path" -type d -exec chmod 700 {} + 2>/dev/null || rc=1
    find "$path" -type f -exec chmod 600 {} + 2>/dev/null || rc=1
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
#  BACKUP MANIFEST v2 + VERIFICATION
# ============================================================
VERIFIED_BACKUP_DIR=""
VERIFIED_TARGET_PKG=""
VERIFIED_ENGINE=""
VERIFIED_TARGET_PROFILE=""
VERIFIED_TARGET_DATA_DIR=""
VERIFIED_TARGET_BASE=""
VERIFIED_BACKUP_KIND=""
SAFETY_BACKUP_DIR=""

manifest_get() {
    local manifest="$1" key="$2"
    awk -v k="$key" '
        index($0, k "=") == 1 {
            line = substr($0, length(k) + 2)
            sub(/\r$/, "", line)
            print line
            exit
        }
    ' "$manifest" 2>/dev/null
}

# 0 when the value contains newline, carriage return, tab or any non-printable
# ASCII byte. A newline inside a path/package could otherwise inject manifest
# or journal lines that line-oriented greps would accept.
TAB_CHAR=$(printf '\t')
CR_CHAR=$(printf '\r')
NL_CHAR='
'
string_has_control_chars() {
    case "$1" in
        *"$TAB_CHAR"*|*"$CR_CHAR"*|*"$NL_CHAR"*) return 0 ;;
    esac
    printf '%s' "$1" | LC_ALL=C grep -q '[^ -~]'
}

path_is_safe_absolute() {
    local p="$1"
    [ -n "$p" ] || return 1
    [ "${#p}" -le 512 ] || return 1
    case "$p" in
        /*) ;;
        *) return 1 ;;
    esac
    case "$p" in
        *\\*) return 1 ;;
    esac
    if string_has_control_chars "$p"; then
        return 1
    fi
    case "$p/" in
        */../*|*/./*|*//*) return 1 ;;
    esac
    return 0
}

path_within_root() {
    local path="$1" root="$2" allow_equal="${3:-0}"
    path_is_safe_absolute "$path" || return 1
    path_is_safe_absolute "$root" || return 1
    if [ "$path" = "$root" ]; then
        [ "$allow_equal" = "1" ] && return 0
        return 1
    fi
    case "$path" in
        "$root"/*) return 0 ;;
    esac
    return 1
}

package_name_is_valid() {
    if string_has_control_chars "$1"; then
        return 1
    fi
    printf '%s' "$1" | grep -Eq '^[A-Za-z][A-Za-z0-9_]*(\.[A-Za-z][A-Za-z0-9_]*)+$'
}

target_path_allowed() {
    local pkg="$1" path="$2" allow_equal="${3:-0}"
    if [ -n "${GECKORIUM_ALLOWED_TARGET_ROOT:-}" ]; then
        path_within_root "$path" "$GECKORIUM_ALLOWED_TARGET_ROOT" "$allow_equal"
        return $?
    fi
    path_within_root "$path" "/data/data/${pkg}" "$allow_equal" || \
        path_within_root "$path" "/data/user/0/${pkg}" "$allow_equal"
}

target_root_for_path() {
    local pkg="$1" path="$2"
    if [ -n "${GECKORIUM_ALLOWED_TARGET_ROOT:-}" ]; then
        printf '%s' "$GECKORIUM_ALLOWED_TARGET_ROOT"
    elif path_within_root "$path" "/data/data/${pkg}" 1; then
        printf '%s' "/data/data/${pkg}"
    else
        printf '%s' "/data/user/0/${pkg}"
    fi
}

# Reject symlinks in existing components below the allowed package root so a
# crafted manifest cannot redirect a restore through a symlinked directory.
path_has_symlink_below_root() {
    local root="$1" path="$2"
    path_within_root "$path" "$root" 1 || return 0
    [ -L "$root" ] && return 0
    local rel="${path#"$root"}"
    rel="${rel#/}"
    local cur="$root" comp rest
    while [ -n "$rel" ]; do
        case "$rel" in
            */*) comp="${rel%%/*}"; rest="${rel#*/}" ;;
            *) comp="$rel"; rest="" ;;
        esac
        cur="${cur}/${comp}"
        if [ -L "$cur" ]; then
            return 0
        fi
        if [ ! -e "$cur" ]; then
            return 1
        fi
        rel="$rest"
    done
    return 1
}

target_path_has_symlink() {
    local pkg="$1" path="$2" root
    root=$(target_root_for_path "$pkg" "$path")
    path_has_symlink_below_root "$root" "$path"
}

# Parts of a target that live outside its profile folder but that a transfer
# writes to. Fenix keeps saved logins in databases/, Chromium for Android keeps
# the tab list in app_tabs/. Line: <folder in the data dir>:<folder in the backup>.
# The separator is a colon because mksh treats an unquoted | as a pattern.
backup_extra_parts() {
    case "$1" in
        GECKO) printf '%s\n' 'databases:target_databases' ;;
        CHROMIUM) printf '%s\n' 'app_tabs:target_tabs' ;;
    esac
}

sha256_tool() {
    if command -v sha256sum >/dev/null 2>&1; then
        printf 'sha256sum'
    elif command -v toybox >/dev/null 2>&1; then
        printf 'toybox sha256sum'
    else
        return 1
    fi
}

# Every payload file as "<size> <relative path>", sorted by path. One stat
# process reads many files: a fork per file made large profiles take minutes.
backup_payload_sizes() {
    local dir="$1"
    find "$dir" -type f ! -path "${dir}/manifest.txt*" ! -path "${dir}/COMPLETE" \
        -exec stat -c '%s %n' {} + 2>/dev/null |
        LC_ALL=C awk -v d="${dir}/" '
            {
                size = $1
                path = substr($0, length(size) + 2)
                if (size !~ /^[0-9]+$/ || index(path, d) != 1) { print "? " $0; next }
                print size " " substr(path, length(d) + 1)
            }
        ' | LC_ALL=C sort -k 2
}

# Every payload file as "<sha256> <relative path>".
backup_payload_hashes() {
    local dir="$1" tool
    tool=$(sha256_tool) || return 1
    # shellcheck disable=SC2086
    find "$dir" -type f ! -path "${dir}/manifest.txt*" ! -path "${dir}/COMPLETE" \
        -exec $tool {} + 2>/dev/null |
        LC_ALL=C awk -v d="${dir}/" '
            {
                hash = tolower($1)
                path = $0
                sub(/^[^ ]+ [ *]/, "", path)
                if (length(hash) != 64 || hash !~ /^[0-9a-f]+$/ || index(path, d) != 1) {
                    print "? " $0
                    next
                }
                print hash " " substr(path, length(d) + 1)
            }
        '
}

# Reads the lines of backup_payload_sizes and prints "<files> <bytes>". Prints
# the first forbidden path instead and fails. awk adds in floating point, so
# profiles above 2 GB work; $(( )) in Android's shell is 32 bit.
backup_payload_totals() {
    LC_ALL=C awk '
        function unsafe(rel) {
            if (rel == "" || length(rel) > 1024) return 1
            if (rel ~ /^\// || index(rel, "\\") > 0) return 1
            if (rel ~ /[[:cntrl:]]/) return 1
            if (("/" rel "/") ~ /\/(\.\.?)?\//) return 1
            return rel !~ /^(target_original_profile|target_files|target_shared_prefs|target_local_state|target_databases|target_tabs)\//
        }
        {
            size = $1
            rel = substr($0, length(size) + 2)
            if (size !~ /^[0-9]+$/ || unsafe(rel)) { print rel; failed = 1; exit }
            files++
            bytes += size
        }
        END {
            if (failed) exit 1
            printf "%d %.0f\n", files, bytes
        }
    '
}

# Backups hold only regular files and directories. Firefox profiles contain a
# "lock" symlink and may contain sockets; they are worthless after a restart.
sanitize_backup_tree() {
    local dir="$1"
    [ -n "$dir" ] && [ -d "$dir" ] && [ ! -L "$dir" ] || return 1
    find "$dir" ! -type f ! -type d -exec rm -f {} + 2>/dev/null
    if [ -n "$(find "$dir" ! -type f ! -type d 2>/dev/null | head -1)" ]; then
        log_error "Could not remove symlinks from backup: $dir"
        return 1
    fi
    return 0
}

# A missing source is fine. A failed copy is not.
copy_tree_into() {
    [ -d "$1" ] || return 0
    [ -L "$1" ] && return 1
    mkdir -p "$2" 2>/dev/null || return 1
    cp -rpf "$1/." "$2/" 2>/dev/null || cp -rf "$1/." "$2/" 2>/dev/null
}

# Copies everything that a transfer into this target can change. Used by both
# migration scripts, by the app (conversion between engines) and by the safety
# backup before a rollback, so all backups have the same content.
copy_target_payload() {
    local dir="$1" engine="$2" profile="$3" data_dir="$4" base="$5" part
    if [ "$engine" = "GECKO" ]; then
        copy_tree_into "${data_dir}/files" "${dir}/target_files" || return 1
        copy_tree_into "${data_dir}/shared_prefs" "${dir}/target_shared_prefs" || return 1
    else
        copy_tree_into "$profile" "${dir}/target_original_profile" || return 1
        if [ -f "${base}/Local State" ]; then
            mkdir -p "${dir}/target_local_state" 2>/dev/null || return 1
            cp -f "${base}/Local State" "${dir}/target_local_state/Local State" \
                2>/dev/null || return 1
        fi
    fi
    for part in $(backup_extra_parts "$engine"); do
        copy_tree_into "${data_dir}/${part%%:*}" "${dir}/${part#*:}" || return 1
    done
    sanitize_backup_tree "$dir"
}

# Copy, seal and verify a backup of a stopped target in $BACKUP_DIR.
backup_target() {
    local engine="$1" pkg="$2" profile="$3" data_dir="$4" base="$5" kind="$6"
    if ! copy_target_payload "$BACKUP_DIR" "$engine" "$profile" "$data_dir" "$base"; then
        log_error "Target backup failed; migration aborted before changing the target"
        return 1
    fi
    if ! save_manifest "$pkg" "$engine" "$profile" "$data_dir" "$base" "$kind"; then
        log_error "Target manifest could not be written; migration aborted before changing the target"
        return 1
    fi
    if ! verify_backup_dir "$BACKUP_DIR"; then
        log_error "Target backup verification failed; migration aborted before changing the target"
        return 1
    fi
    log_ok "Backup: $BACKUP_DIR"
}

# For the app: makes a backup outside of a migration script and prints its path.
# HASH_MODE=full stores a SHA-256 for every file.
app_backup_target() {
    BACKUP_DIR=$(allocate_backup_dir) || return 1
    chmod 700 "$BACKUP_DIR" 2>/dev/null || true
    if backup_target "$@"; then
        printf 'BACKUP_READY %s\n' "$BACKUP_DIR"
        return 0
    fi
    rm -rf "$BACKUP_DIR" 2>/dev/null
    return 1
}

save_manifest() {
    [ -n "$BACKUP_DIR" ] || return 0
    local target="$1"
    local engine="$2"
    local profile="$3"
    local data_dir="${4:-}"
    local base_dir="${5:-}"
    local kind="${6:-profile}"
    local backup_id
    backup_id=$(basename "$BACKUP_DIR")
    [ -n "$backup_id" ] || backup_id="backup_$(date +%Y%m%d_%H%M%S 2>/dev/null || echo unknown)"
    local epoch created_ms
    epoch=$(date +%s 2>/dev/null || echo 0)
    created_ms=$(awk -v s="$epoch" 'BEGIN { printf "%.0f", s * 1000 }')

    mkdir -p "$WORK_DIR" 2>/dev/null || {
        log_error "Could not prepare work directory for backup manifest"
        return 1
    }
    local list="${WORK_DIR}/.manifest_payload.$$" totals payload_files payload_bytes
    backup_payload_sizes "$BACKUP_DIR" > "$list" 2>/dev/null
    if ! totals=$(backup_payload_totals < "$list"); then
        rm -f "$list" 2>/dev/null
        log_error "Unsafe or unreadable backup payload: $totals"
        return 1
    fi
    payload_files="${totals%% *}"
    payload_bytes="${totals#* }"

    # Folders that do not exist now. A rollback removes them again.
    local absent="" part
    if [ -n "$data_dir" ]; then
        for part in $(backup_extra_parts "$engine"); do
            [ -e "${data_dir}/${part%%:*}" ] || absent="${absent:+${absent},}${part%%:*}"
        done
    fi

    local want_hash=0
    case "$HASH_MODE" in
        full|sha256|1) want_hash=1 ;;
    esac

    local manifest="${BACKUP_DIR}/manifest.txt"
    local tmp="${manifest}.geckorium-tmp.$$"
    rm -f "$tmp" 2>/dev/null
    if ! {
        printf 'SCHEMA=GECKORIUM_BACKUP_V2\n'
        printf 'BACKUP_ID=%s\n' "$backup_id"
        printf 'CREATED_AT_MS=%s\n' "$created_ms"
        printf 'TARGET=%s\n' "$target"
        printf 'TARGET_PACKAGE=%s\n' "$target"
        printf 'ENGINE=%s\n' "$engine"
        printf 'PROFILE=%s\n' "$profile"
        printf 'TARGET_PROFILE=%s\n' "$profile"
        printf 'DATA_DIR=%s\n' "$data_dir"
        printf 'TARGET_DATA_DIR=%s\n' "$data_dir"
        printf 'BASE_DIR=%s\n' "$base_dir"
        printf 'TARGET_BASE=%s\n' "$base_dir"
        printf 'BACKUP_KIND=%s\n' "$kind"
        printf 'FILE_COUNT=%s\n' "$payload_files"
        printf 'TOTAL_BYTES=%s\n' "$payload_bytes"
        printf 'PAYLOAD_FILES=%s\n' "$payload_files"
        printf 'PAYLOAD_BYTES=%s\n' "$payload_bytes"
        [ -z "$absent" ] || printf 'ABSENT=%s\n' "$absent"
        printf 'DATE=%s\n' "$(date 2>/dev/null || echo unknown)"
    } > "$tmp" 2>/dev/null; then
        rm -f "$tmp" "$list" 2>/dev/null
        log_error "Could not write backup manifest in $BACKUP_DIR"
        return 1
    fi

    if [ "$want_hash" = "1" ]; then
        local hashes="${WORK_DIR}/.manifest_hashes.$$"
        if ! backup_payload_hashes "$BACKUP_DIR" > "$hashes" 2>/dev/null; then
            rm -f "$tmp" "$list" "$hashes" 2>/dev/null
            log_error "SHA-256 tool unavailable for full backup hash; backup aborted"
            return 1
        fi
        if ! LC_ALL=C awk '
            FNR == 1 { part++ }
            part == 1 { hash[substr($0, length($1) + 2)] = $1; known++; next }
            {
                rel = substr($0, length($1) + 2)
                if (!(rel in hash)) { missing = 1; exit }
                printf "FILE\t%s\t%s\t%s\n", rel, $1, hash[rel]
                written++
            }
            END { exit (missing || known != written) ? 1 : 0 }
        ' "$hashes" "$list" >> "$tmp" 2>/dev/null; then
            rm -f "$tmp" "$list" "$hashes" 2>/dev/null
            log_error "Could not hash every backup file; backup aborted"
            return 1
        fi
        rm -f "$hashes" 2>/dev/null
    fi
    rm -f "$list" 2>/dev/null

    if ! mv -f "$tmp" "$manifest" 2>/dev/null; then
        rm -f "$tmp" 2>/dev/null
        log_error "Could not install backup manifest in $BACKUP_DIR"
        return 1
    fi
    chmod 600 "$manifest" 2>/dev/null || true
    if ! : > "${BACKUP_DIR}/COMPLETE" 2>/dev/null; then
        log_error "Could not mark backup complete in $BACKUP_DIR"
        return 1
    fi
    chmod 600 "${BACKUP_DIR}/COMPLETE" 2>/dev/null || true
    chmod 700 "$BACKUP_DIR" 2>/dev/null || true
    return 0
}

# Compares the FILE lines of a manifest with the files on disk. $3 holds the
# output of backup_payload_sizes. Backups without FILE lines pass.
verify_manifest_hashes() {
    local backup_dir="$1" manifest="$2" sizes="$3" hashes problem
    grep -q "^FILE${TAB_CHAR}" "$manifest" 2>/dev/null || return 0
    hashes="${WORK_DIR}/.verify_hashes.$$"
    if ! backup_payload_hashes "$backup_dir" > "$hashes" 2>/dev/null; then
        rm -f "$hashes" 2>/dev/null
        log_error "SHA-256 tool unavailable for backup verification"
        return 1
    fi
    if ! problem=$(LC_ALL=C awk '
        function stop(text) { print text; failed = 1; exit }
        FNR == 1 { part++ }
        part == 1 { size[substr($0, length($1) + 2)] = $1; files++; next }
        part == 2 { hash[substr($0, length($1) + 2)] = $1; next }
        /^FILE\t/ {
            sub(/\r$/, "")
            if (split($0, f, "\t") != 4) stop("Malformed manifest line")
            rel = f[2]
            want = tolower(f[4])
            if (rel in seen) stop("Duplicate manifest path: " rel)
            seen[rel] = 1
            listed++
            if (!(rel in size)) stop("Manifest hash path missing or unsafe: " rel)
            if (f[3] !~ /^[0-9]+$/) stop("Invalid manifest size: " rel)
            if (length(want) != 64 || want !~ /^[0-9a-f]+$/) stop("Invalid SHA-256 in manifest: " rel)
            if (f[3] != size[rel]) stop("Size mismatch for backup payload: " rel)
            if (want != hash[rel]) stop("SHA-256 mismatch for backup payload: " rel)
        }
        END {
            if (failed) exit 1
            if (listed != files) { print "Backup payload file missing from hash manifest"; exit 1 }
        }
    ' "$sizes" "$hashes" "$manifest"); then
        rm -f "$hashes" 2>/dev/null
        log_error "$problem"
        log_error "Backup hash verification failed"
        return 1
    fi
    rm -f "$hashes" 2>/dev/null
    return 0
}

verify_manifest_values() {
    local backup_dir="$1" manifest="$2" actual_files="$3" actual_bytes="$4" sizes="$5"
    local schema backup_id created target_pkg engine target_profile target_data_dir
    local target_base backup_kind expected_files expected_bytes dir_id legacy_files
    schema=$(manifest_get "$manifest" SCHEMA)
    target_pkg=$(manifest_get "$manifest" TARGET_PACKAGE)
    [ -n "$target_pkg" ] || target_pkg=$(manifest_get "$manifest" TARGET)
    if ! package_name_is_valid "$target_pkg"; then
        log_error "Rollback manifest has no valid target package"
        return 1
    fi
    engine=$(manifest_get "$manifest" ENGINE)
    case "$engine" in
        GECKO|CHROMIUM) ;;
        *)
            log_error "Rollback manifest has invalid engine"
            return 1
            ;;
    esac
    backup_kind=$(manifest_get "$manifest" BACKUP_KIND)
    case "$backup_kind" in
        profile|files) ;;
        *)
            log_error "Rollback manifest has invalid backup kind"
            return 1
            ;;
    esac
    if [ "$engine" = "GECKO" ] && [ "$backup_kind" != "files" ]; then
        log_error "Gecko backup must use files kind"
        return 1
    fi
    if [ "$engine" = "CHROMIUM" ] && [ "$backup_kind" != "profile" ]; then
        log_error "Chromium backup must use profile kind"
        return 1
    fi
    target_profile=$(manifest_get "$manifest" TARGET_PROFILE)
    [ -n "$target_profile" ] || target_profile=$(manifest_get "$manifest" PROFILE)
    target_data_dir=$(manifest_get "$manifest" TARGET_DATA_DIR)
    [ -n "$target_data_dir" ] || target_data_dir=$(manifest_get "$manifest" DATA_DIR)
    target_base=$(manifest_get "$manifest" TARGET_BASE)
    [ -n "$target_base" ] || target_base=$(manifest_get "$manifest" BASE_DIR)

    if ! path_is_safe_absolute "$target_data_dir" || \
       ! target_path_allowed "$target_pkg" "$target_data_dir" 1; then
        log_error "Rollback target data dir is outside the allowed target root"
        return 1
    fi
    if ! path_is_safe_absolute "$target_profile" || \
       ! target_path_allowed "$target_pkg" "$target_profile" 0; then
        log_error "Rollback target profile is outside the allowed target root"
        return 1
    fi
    if [ -n "$target_base" ]; then
        if ! path_is_safe_absolute "$target_base" || \
           ! target_path_allowed "$target_pkg" "$target_base" 1; then
            log_error "Rollback target base is outside the allowed target root"
            return 1
        fi
    fi
    if [ "$engine" = "CHROMIUM" ] && [ -z "$target_base" ]; then
        log_error "Chromium rollback manifest is missing TARGET_BASE"
        return 1
    fi

    if grep -q '^SCHEMA=' "$manifest" 2>/dev/null; then
        if [ "$schema" != "GECKORIUM_BACKUP_V2" ] && \
           [ "$schema" != "TRESTLE_BACKUP_V2" ]; then
            log_error "Unsupported backup schema"
            return 1
        fi
        backup_id=$(manifest_get "$manifest" BACKUP_ID)
        dir_id=$(basename "$backup_dir")
        if [ "$backup_id" != "$dir_id" ]; then
            log_error "Backup id does not match its directory"
            return 1
        fi
        if ! printf '%s' "$backup_id" | \
            grep -Eq '^backup_[0-9]{8}_[0-9]{6}(_safety)?$'; then
            log_error "Invalid backup id"
            return 1
        fi
        created=$(manifest_get "$manifest" CREATED_AT_MS)
        # Compare as digit strings: Android's /system/bin/sh [ ] mis-evaluates
        # epoch-millisecond values above 32-bit range against 0.
        case "$created" in
            ''|*[!0-9]*|0*)
                log_error "Backup manifest has invalid creation timestamp"
                return 1
                ;;
        esac
        expected_files=$(manifest_get "$manifest" FILE_COUNT)
        [ -n "$expected_files" ] || expected_files=$(manifest_get "$manifest" PAYLOAD_FILES)
        expected_bytes=$(manifest_get "$manifest" TOTAL_BYTES)
        [ -n "$expected_bytes" ] || expected_bytes=$(manifest_get "$manifest" PAYLOAD_BYTES)
        case "$expected_files" in
            ''|*[!0-9]*)
                log_error "Backup manifest has invalid FILE_COUNT"
                return 1
                ;;
        esac
        case "$expected_bytes" in
            ''|*[!0-9]*)
                log_error "Backup manifest has invalid TOTAL_BYTES"
                return 1
                ;;
        esac
        if [ "$expected_files" -le 0 ] 2>/dev/null; then
            log_error "Backup contains no payload files"
            return 1
        fi
        if [ "$expected_files" -ne "$actual_files" ]; then
            log_error "Backup FILE_COUNT mismatch: manifest=$expected_files actual=$actual_files"
            return 1
        fi
        if [ "$expected_bytes" != "$actual_bytes" ]; then
            log_error "Backup TOTAL_BYTES mismatch: manifest=$expected_bytes actual=$actual_bytes"
            return 1
        fi
        if ! verify_manifest_hashes "$backup_dir" "$manifest" "$sizes"; then
            return 1
        fi
    else
        legacy_files=$(manifest_get "$manifest" PAYLOAD_FILES)
        if [ -n "$legacy_files" ]; then
            case "$legacy_files" in
                *[!0-9]*)
                    log_error "Legacy manifest has invalid PAYLOAD_FILES"
                    return 1
                    ;;
                *)
                    if [ "$legacy_files" -gt 0 ] 2>/dev/null && \
                       [ "$legacy_files" -ne "$actual_files" ]; then
                        log_error "Legacy backup payload count mismatch"
                        return 1
                    fi
                    ;;
            esac
        fi
    fi

    VERIFIED_BACKUP_DIR="$backup_dir"
    VERIFIED_TARGET_PKG="$target_pkg"
    VERIFIED_ENGINE="$engine"
    VERIFIED_TARGET_PROFILE="$target_profile"
    VERIFIED_TARGET_DATA_DIR="$target_data_dir"
    VERIFIED_TARGET_BASE="$target_base"
    VERIFIED_BACKUP_KIND="$backup_kind"
    return 0
}

verify_backup_dir() {
    local backup_dir="${1:-}"
    [ -n "$backup_dir" ] || {
        log_error "Backup path is empty"
        return 1
    }
    backup_dir="${backup_dir%/}"
    if [ -z "$backup_dir" ] || [ ! -d "$backup_dir" ]; then
        log_error "Backup directory not found: $backup_dir"
        return 1
    fi
    if [ -L "$backup_dir" ]; then
        log_error "Backup directory must not be a symlink"
        return 1
    fi
    local manifest="${backup_dir}/manifest.txt"
    if [ ! -f "$manifest" ] || [ -L "$manifest" ]; then
        log_error "Backup manifest not found or unsafe: $backup_dir"
        return 1
    fi
    if [ ! -f "${backup_dir}/COMPLETE" ] || [ -L "${backup_dir}/COMPLETE" ]; then
        log_error "Backup COMPLETE marker missing: $backup_dir"
        return 1
    fi
    if [ -n "$(find "$backup_dir" -type l 2>/dev/null | head -1)" ]; then
        log_error "Backup contains symlinks: $backup_dir"
        return 1
    fi
    if [ -n "$(find "$backup_dir" ! -type f ! -type d 2>/dev/null | head -1)" ]; then
        log_error "Backup contains non-regular files: $backup_dir"
        return 1
    fi

    if ! mkdir -p "$WORK_DIR" 2>/dev/null; then
        log_error "Work directory unavailable for backup verification"
        return 1
    fi
    local list="${WORK_DIR}/.verify_payload.$$" totals rc=0
    backup_payload_sizes "$backup_dir" > "$list" 2>/dev/null
    if ! totals=$(backup_payload_totals < "$list"); then
        rm -f "$list" 2>/dev/null
        log_error "Unsafe payload path in backup: $totals"
        return 1
    fi
    verify_manifest_values "$backup_dir" "$manifest" "${totals%% *}" "${totals#* }" "$list" || rc=1
    rm -f "$list" 2>/dev/null
    return "$rc"
}

create_safety_backup() {
    local engine="$1" target_pkg="$2" target_profile="$3"
    local target_data_dir="$4" target_base="$5" backup_kind="$6"
    SAFETY_BACKUP_DIR=""
    local has_payload=0 part
    if [ "$engine" = "GECKO" ] || [ "$backup_kind" = "files" ]; then
        set -- "${target_data_dir}/files" "${target_data_dir}/shared_prefs"
    else
        set -- "$target_profile" "${target_base}/Local State"
    fi
    for part in $(backup_extra_parts "$engine"); do
        set -- "$@" "${target_data_dir}/${part%%:*}"
    done
    if [ -n "$(find "$@" -type f 2>/dev/null | head -1)" ]; then
        has_payload=1
    fi
    if [ "$has_payload" = "0" ]; then
        log_info "No existing target payload to preserve in safety backup"
        return 0
    fi

    local stamp tries=0 safety_dir
    stamp=$(date +%Y%m%d_%H%M%S 2>/dev/null || echo unknown)
    safety_dir="${WORK_DIR}/backup_${stamp}_safety"
    while [ -e "$safety_dir" ] && [ "$tries" -lt 5 ]; do
        sleep 1
        tries=$((tries + 1))
        stamp=$(date +%Y%m%d_%H%M%S 2>/dev/null || echo unknown)
        safety_dir="${WORK_DIR}/backup_${stamp}_safety"
    done
    if [ -e "$safety_dir" ]; then
        log_error "Could not allocate a unique safety backup directory"
        return 1
    fi
    if ! mkdir -p "$safety_dir" 2>/dev/null; then
        log_error "Could not create pre-rollback safety backup directory"
        return 1
    fi
    chmod 700 "$safety_dir" 2>/dev/null || true

    if ! copy_target_payload "$safety_dir" "$engine" "$target_profile" \
        "$target_data_dir" "$target_base"; then
        rm -rf "$safety_dir" 2>/dev/null
        log_error "Pre-rollback safety backup copy failed; rollback aborted"
        return 1
    fi

    local saved_backup_dir="$BACKUP_DIR"
    BACKUP_DIR="$safety_dir"
    if ! save_manifest "$target_pkg" "$engine" "$target_profile" \
        "$target_data_dir" "$target_base" "$backup_kind"; then
        BACKUP_DIR="$saved_backup_dir"
        rm -rf "$safety_dir" 2>/dev/null
        log_error "Pre-rollback safety backup manifest failed; rollback aborted"
        return 1
    fi
    BACKUP_DIR="$saved_backup_dir"
    if ! verify_backup_dir "$safety_dir"; then
        rm -rf "$safety_dir" 2>/dev/null
        log_error "Pre-rollback safety backup verification failed; rollback aborted"
        return 1
    fi
    SAFETY_BACKUP_DIR="$safety_dir"
    log_ok "Pre-rollback safety backup: $safety_dir"
    if [ "$PROTOCOL_ACTIVE" = "1" ]; then
        emit_event "$CURRENT_PHASE" "BACKUP" "BACKUP" "$safety_dir" "OK" 0
    fi
    return 0
}

# ============================================================
#  ROLLBACK
# ============================================================
ROLLBACK_VERIFIED=0
ROLLBACK_TOUCHED=0

perform_rollback() {
    local backup_dir="${1:-}"
    ROLLBACK_VERIFIED=0
    ROLLBACK_TOUCHED=0
    if ! verify_backup_dir "$backup_dir"; then
        log_error "Rollback refused: backup verification failed"
        return 1
    fi
    backup_dir="${VERIFIED_BACKUP_DIR}"
    local target_pkg="$VERIFIED_TARGET_PKG"
    local engine="$VERIFIED_ENGINE"
    local target_profile="$VERIFIED_TARGET_PROFILE"
    local target_data_dir="$VERIFIED_TARGET_DATA_DIR"
    local target_base="$VERIFIED_TARGET_BASE"
    local backup_kind="$VERIFIED_BACKUP_KIND"

    local restore_from restore_to
    if [ "$engine" = "GECKO" ] || [ "$backup_kind" = "files" ]; then
        restore_from="${backup_dir}/target_files"
        [ -d "$restore_from" ] || restore_from="${backup_dir}/target_original_files"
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
    if [ -L "$restore_from" ] || [ -L "$restore_to" ]; then
        log_error "Rollback refuses symlinked target or payload path"
        return 1
    fi
    if ! target_path_allowed "$target_pkg" "$restore_to" 0; then
        log_error "Rollback destination is outside the allowed target root"
        return 1
    fi
    if [ -n "$target_data_dir" ] && \
       ! target_path_allowed "$target_pkg" "${target_data_dir}/shared_prefs" 0; then
        log_error "Rollback shared_prefs path is outside the allowed target root"
        return 1
    fi
    if [ -n "$target_base" ] && \
       ! target_path_allowed "$target_pkg" "${target_base}/Local State" 0; then
        log_error "Rollback Local State path is outside the allowed target root"
        return 1
    fi
    if target_path_has_symlink "$target_pkg" "$restore_to"; then
        log_error "Rollback refuses symlinked destination path component"
        return 1
    fi
    if [ -n "$target_data_dir" ] && \
       target_path_has_symlink "$target_pkg" "${target_data_dir}/shared_prefs"; then
        log_error "Rollback refuses symlinked shared_prefs path component"
        return 1
    fi
    if [ -n "$target_base" ] && \
       target_path_has_symlink "$target_pkg" "${target_base}/Local State"; then
        log_error "Rollback refuses symlinked Local State path component"
        return 1
    fi
    local part
    for part in $(backup_extra_parts "$engine"); do
        if ! target_path_allowed "$target_pkg" "${target_data_dir}/${part%%:*}" 0 || \
           target_path_has_symlink "$target_pkg" "${target_data_dir}/${part%%:*}"; then
            log_error "Rollback refuses unsafe path: ${part%%:*}"
            return 1
        fi
    done
    ROLLBACK_VERIFIED=1
    if [ "$PROTOCOL_ACTIVE" = "1" ]; then
        emit_event "$CURRENT_PHASE" "ROLLBACK" "ROLLBACK" "$backup_dir" "START" 0
    fi

    # Stop first: a safety copy of a running browser can hold half a write.
    stop_pkg "$target_pkg"
    if ! create_safety_backup "$engine" "$target_pkg" "$target_profile" \
        "$target_data_dir" "$target_base" "$backup_kind"; then
        return 1
    fi

    ROLLBACK_TOUCHED=1
    if [ "$PROTOCOL_ACTIVE" = "1" ] && [ "$TARGET_CHANGED" != "1" ]; then
        mark_target_changed
    fi
    log_info "Restoring $target_pkg from $restore_from"
    # Stage beside the destination and swap only on success, so a failed
    # or interrupted copy never leaves the target gutted.
    local stage="${restore_to}.geckorium-stage"
    local old_dir="${restore_to}.geckorium-old"
    rm -rf "$stage" "$old_dir" 2>/dev/null
    if ! mkdir -p "$stage" 2>/dev/null; then
        log_error "Could not create rollback staging directory for $restore_to"
        return 1
    fi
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
        if [ -d "${backup_dir}/target_shared_prefs" ]; then
            if ! replace_path_transactionally "${backup_dir}/target_shared_prefs" \
                "${target_data_dir}/shared_prefs" "shared_prefs rollback"; then
                restore_failed=1
            fi
        fi
    else
        if [ -n "$target_base" ] && [ -f "${backup_dir}/target_local_state/Local State" ]; then
            if ! replace_path_transactionally "${backup_dir}/target_local_state/Local State" \
                "${target_base}/Local State" "Local State rollback"; then
                restore_failed=1
            fi
        fi
    fi

    local absent from
    absent=$(manifest_get "${backup_dir}/manifest.txt" ABSENT)
    for part in $(backup_extra_parts "$engine"); do
        from="${backup_dir}/${part#*:}"
        if [ -d "$from" ]; then
            if ! replace_path_transactionally "$from" \
                "${target_data_dir}/${part%%:*}" "${part%%:*} rollback"; then
                restore_failed=1
            fi
        else
            case ",${absent}," in
                *",${part%%:*},"*)
                    # It did not exist when the backup was made. The safety
                    # backup above keeps a copy of what is there now.
                    rm -rf "${target_data_dir:?}/${part%%:*}" 2>/dev/null || restore_failed=1
                    ;;
            esac
        fi
    done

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
        for part in $(backup_extra_parts "$engine"); do
            if [ -d "${backup_dir}/${part#*:}" ]; then
                fix_perms "${target_data_dir}/${part%%:*}" "$uid" || perm_failed=1
            fi
        done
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
