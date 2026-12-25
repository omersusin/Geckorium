#!/system/bin/sh
# ============================================================
#  common.sh v5: backup, rollback and the helpers around them
#
#  Rules for this file:
#  - Stdout carries only EV lines. Everything for people goes to stderr. The
#    app writes the log, so that addresses are cut out in one place.
#  - It runs in mksh with toybox, not in bash. No $(( )) on byte counts (32
#    bit), no unquoted | in ${var%%...}, no sed with several -e on user text.
# ============================================================

# Tests source this file with their own folder.
WORK_DIR="${WORK_DIR:-/data/local/tmp/geckorium}"
BACKUP_DIR=""
HASH_MODE="${HASH_MODE:-none}"
EVENT_SEQ=0
PROTOCOL_ENDED=0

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
#  MESSAGES FOR PEOPLE (stderr)
# ============================================================
log_info() { echo "[INFO] $*" >&2; }
log_ok() { echo "[OK]   $*" >&2; }
log_warn() { echo "[WARN] $*" >&2; }
log_error() { echo "[ERR]  $*" >&2; }

# ============================================================
#  EVENTS FOR THE APP (stdout)
# ============================================================
sanitize_event_field() {
    printf '%s' "$1" | tr '\t\r\n' '   ' | LC_ALL=C sed 's/[^ -~]//g' | cut -c1-200
}

# EV <number> <phase> <code> <type> <id> <status> <bytes>, separated by tabs.
# ScriptProtocol.kt reads them. No field may be empty or hold user data.
emit_event() {
    local phase="$1" code="$2" item_type="$3" item_id="$4" status="$5" bytes="$6"
    item_id=$(sanitize_event_field "$item_id")
    EVENT_SEQ=$((EVENT_SEQ + 1))
    printf 'EV\t%s\t%s\t%s\t%s\t%s\t%s\t%s\n' \
        "$EVENT_SEQ" "$phase" "$code" "$item_type" "${item_id:--}" "$status" "$bytes"
}

protocol_start() {
    EVENT_SEQ=0
    PROTOCOL_ENDED=0
    emit_event 0 "START" "SCRIPT" "$1" "RUNNING" 0
}

# Tells the app how it ended and leaves the script.
protocol_finish() {
    local code="$1" status="FAILED"
    [ "$PROTOCOL_ENDED" = "1" ] && exit "$code"
    PROTOCOL_ENDED=1
    case "$code" in
        0) status="COMPLETE" ;;
        10) status="PARTIAL" ;;
        20) status="VALIDATION_FAILED" ;;
        21) status="ROLLED_BACK" ;;
        22) status="ROLLBACK_INCOMPLETE" ;;
        30) status="CANCELLED" ;;
        31) status="CANCEL_ROLLBACK_INCOMPLETE" ;;
    esac
    emit_event 0 "END" "SCRIPT" "-" "$status" 0
    exit "$code"
}

# The app creates this file when the user presses Stop.
stop_requested() { [ -e "${WORK_DIR}/cancel_requested" ]; }

# ============================================================
#  WORK FOLDER
# ============================================================
prepare_work_dir() {
    umask 077
    mkdir -p "$WORK_DIR" 2>/dev/null || return 1
    chmod 700 "$WORK_DIR" 2>/dev/null || true
}

allocate_backup_dir() {
    local tries=0 stamp dir
    prepare_work_dir || return 1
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

# ============================================================
#  PACKAGES
# ============================================================
check_root() {
    if [ "$(id -u)" -ne 0 ]; then
        log_error "Root access required"
        protocol_finish 20
    fi
}

# /data/data can be missing in some mount namespaces, so there are more ways.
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
# right now needs the Home key. All browsers share one wait.
stop_browsers() {
    local pkg wait=0
    for pkg in "$@"; do
        pkg_running "$pkg" || continue
        if pkg_in_foreground "$pkg"; then
            input keyevent 3 >/dev/null 2>&1 || true
            wait=2
        elif [ "$wait" = "0" ]; then
            wait=1
        fi
    done
    [ "$wait" = "0" ] || sleep "$wait"
    for pkg in "$@"; do
        stop_pkg "$pkg"
    done
}

# ============================================================
#  FILES
# ============================================================
# Puts a copy of $1 in the place of $2. The copy is made beside its place, so a
# full disk or a crash never leaves half a file behind.
replace_path() {
    local src="$1" dst="$2"
    local new="${dst}.geckorium-new" old="${dst}.geckorium-old"
    [ -e "$src" ] || return 1
    mkdir -p "${dst%/*}" 2>/dev/null || return 1
    rm -rf "$new" "$old" 2>/dev/null
    if ! cp -rf "$src" "$new" 2>/dev/null; then
        rm -rf "$new" 2>/dev/null
        return 1
    fi
    if [ -e "$dst" ] || [ -L "$dst" ]; then
        if ! mv -f "$dst" "$old" 2>/dev/null; then
            rm -rf "$new" 2>/dev/null
            return 1
        fi
    fi
    if ! mv -f "$new" "$dst" 2>/dev/null; then
        [ -e "$old" ] && mv -f "$old" "$dst" 2>/dev/null
        rm -rf "$new" 2>/dev/null
        return 1
    fi
    rm -rf "$old" 2>/dev/null
    return 0
}

# A missing source is fine. A failed copy is not.
copy_tree_into() {
    [ -d "$1" ] || return 0
    [ -L "$1" ] && return 1
    mkdir -p "$2" 2>/dev/null || return 1
    cp -rpf "$1/." "$2/" 2>/dev/null || cp -rf "$1/." "$2/" 2>/dev/null
}

# Gives paths inside an app's folder the SELinux label of that app. Run it after
# chown, because the label is worked out from the owner of a file.
# The -D matters: without it restorecon skips everything below /data/data and
# still reports success. If a phone does not know -D, the label is copied from
# the folder of the app.
fix_labels() {
    command -v restorecon >/dev/null 2>&1 || return 0
    restorecon -DRF "$@" >/dev/null 2>&1 && return 0
    local path home rest label failed=0
    for path in "$@"; do
        case "$path" in
            /data/data/*) home="/data/data"; rest="${path#/data/data/}" ;;
            /data/user/*/*) rest="${path#/data/user/}"; home="/data/user/${rest%%/*}"; rest="${rest#*/}" ;;
            *) continue ;;
        esac
        label=$(stat -c %C "${home}/${rest%%/*}" 2>/dev/null)
        [ -n "$label" ] && chcon -R "$label" "$path" 2>/dev/null || failed=1
    done
    return "$failed"
}

# Files that root created belong to root and carry root's SELinux label. The
# browser may then read them but not write them, so all three steps are needed.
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
    fix_labels "$path" || log_warn "SELinux label could not be set: $path"
    [ "$rc" -eq 0 ] && return 0
    log_warn "Permissions could not be fully restored: $path"
    return 1
}

# ============================================================
#  BACKUP: MANIFEST AND CHECKS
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
# the tab list in app_tabs/ and its settings in shared_prefs/. Line: <folder in the data dir>:<folder in the backup>.
# The separator is a colon because mksh treats an unquoted | as a pattern.
backup_extra_parts() {
    case "$1" in
        GECKO) printf '%s\n' 'databases:target_databases' ;;
        CHROMIUM) printf '%s\n' 'app_tabs:target_tabs' 'shared_prefs:target_shared_prefs' ;;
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

# Copies everything that a transfer into this target can change. The safety
# backup before a rollback uses it too, so all backups have the same content.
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
        log_error "Backup failed: the target was not changed"
        return 1
    fi
    if ! save_manifest "$pkg" "$engine" "$profile" "$data_dir" "$base" "$kind"; then
        log_error "Backup failed: no manifest. The target was not changed"
        return 1
    fi
    if ! verify_backup_dir "$BACKUP_DIR"; then
        log_error "Backup failed: it did not verify. The target was not changed"
        return 1
    fi
    log_ok "Backup: $BACKUP_DIR"
}

# Makes a new backup and prints its folder. HASH_MODE=full stores a SHA-256
# for every file.
make_backup() {
    BACKUP_DIR=$(allocate_backup_dir) || return 1
    chmod 700 "$BACKUP_DIR" 2>/dev/null || true
    if ! stop_requested && backup_target "$@" && ! stop_requested; then
        printf '%s\n' "$BACKUP_DIR"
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
    # The app sets this when it undoes its own half-finished transfer.
    [ "${SKIP_SAFETY_BACKUP:-0}" = "1" ] && return 0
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
    emit_event 0 "BACKUP" "BACKUP" "$safety_dir" "OK" 0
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
    emit_event 0 "ROLLBACK" "ROLLBACK" "$backup_dir" "START" 0

    # Stop first: a safety copy of a running browser can hold half a write.
    stop_pkg "$target_pkg"
    if ! create_safety_backup "$engine" "$target_pkg" "$target_profile" \
        "$target_data_dir" "$target_base" "$backup_kind"; then
        return 1
    fi

    ROLLBACK_TOUCHED=1
    log_info "Restoring $target_pkg from $restore_from"
    if ! replace_path "$restore_from" "$restore_to"; then
        log_error "Could not put the backup back at $restore_to"
        return 1
    fi

    local restore_failed=0
    if [ "$engine" = "GECKO" ] || [ "$backup_kind" = "files" ]; then
        if [ -d "${backup_dir}/target_shared_prefs" ]; then
            replace_path "${backup_dir}/target_shared_prefs" \
                "${target_data_dir}/shared_prefs" || restore_failed=1
        fi
    else
        if [ -n "$target_base" ] && [ -f "${backup_dir}/target_local_state/Local State" ]; then
            replace_path "${backup_dir}/target_local_state/Local State" \
                "${target_base}/Local State" || restore_failed=1
        fi
    fi

    local absent from
    absent=$(manifest_get "${backup_dir}/manifest.txt" ABSENT)
    for part in $(backup_extra_parts "$engine"); do
        from="${backup_dir}/${part#*:}"
        if [ -d "$from" ]; then
            replace_path "$from" "${target_data_dir}/${part%%:*}" || restore_failed=1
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
