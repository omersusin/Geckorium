#!/system/bin/sh
# ============================================================
#  work.sh: the jobs of a transfer that need root for longer than one command
#
#    work.sh stop <package>...
#    work.sh backup <engine> <package> <profile> <data dir> <base dir> <kind>
#    work.sh copy <list file> <owner uid>
#    work.sh unseal <sealed file> <uid> <key alias> <output file> <reader uid> <apk>
#
#  The script decides nothing. What is copied and where it goes is worked out
#  in Kotlin, where it has tests. Exit codes are those of protocol_finish.
# ============================================================
SCRIPT_DIR="$(cd "$(dirname "$0")" 2>/dev/null && pwd)"
. "${SCRIPT_DIR:-/data/local/tmp/geckorium/scripts}/common.sh"

BRIDGE_CLASS="com.omersusin.geckorium.core.KeystoreBridge"

# The highest folder above $1 that is not there yet. Root is about to create
# it, so it has to be handed over to the browser together with the copy.
first_missing_folder() {
    local dir="${1%/*}" top=""
    while [ -n "$dir" ] && [ ! -e "$dir" ]; do
        top="$dir"
        dir="${dir%/*}"
    done
    printf '%s' "$top"
}

# Runs a command for every path in $1 (one per line), many paths at a time.
for_all_paths() {
    local list="$1"
    shift
    tr '\n' '\0' < "$list" | xargs -0 "$@" 2>/dev/null
}

# Many paths in one go first: restorecon needs a moment to start, and there can
# be hundreds of paths. Only if that fails one by one.
label_listed() {
    local path failed=0
    for_all_paths "$1" restorecon -DRF >/dev/null && return 0
    while IFS= read -r path; do
        fix_labels "$path" || failed=1
    done < "$1"
    return "$failed"
}

# List: <from> TAB <to> TAB <label>. Labels go into the log, so they never
# hold the name of a website. A failed item leaves what was there before.
copy_listed() {
    local list="$1" uid="$2" from to label top failed=0 changed
    changed="${list}.changed"
    : > "$changed" || return 1
    while IFS="$TAB_CHAR" read -r from to label; do
        [ -n "$to" ] || continue
        if stop_requested; then
            failed=2
            break
        fi
        top=$(first_missing_folder "$to")
        if replace_path "$from" "$to"; then
            printf '%s\n' "${top:-$to}" >> "$changed"
            emit_event 2 "COPY" "PATH" "$label" "OK" 0
        else
            failed=1
            log_warn "Could not copy: $label"
            emit_event 2 "COPY" "PATH" "$label" "FAILED" 0
        fi
    done < "$list"
    if [ -s "$changed" ]; then
        for_all_paths "$changed" chown -R "${uid}:${uid}" || failed=1
        for_all_paths "$changed" chmod -R u=rwX,go= || failed=1
        # Without the right label the browser can read the files, not write them.
        label_listed "$changed" || log_warn "SELinux labels could not be set for all copies"
    fi
    rm -f "$changed"
    return "$failed"
}

# Asks Android Keystore to open one value that a browser sealed. The key only
# works for the browser's own user id and never leaves the Keystore, so a small
# helper from our APK runs under that id. Root managers differ in what they
# allow. That is why there are four ways to start it.
unseal() {
    local sealed="$1" uid="$2" alias="$3" out="$4" apk="$6"
    local app_process="" p su_bin way run
    for p in /system/bin/app_process /system/bin/app_process64 /system/bin/app_process32; do
        if [ -x "$p" ]; then
            app_process="$p"
            break
        fi
    done
    su_bin=$(command -v su 2>/dev/null)
    case "$uid$alias" in *[!A-Za-z0-9._]*) return 1 ;; esac
    run="CLASSPATH='$apk' ANDROID_DATA=/data ANDROID_ROOT=/system $app_process /system/bin $BRIDGE_CLASS --uid $uid --alias $alias"
    for way in root su domain dalvikvm; do
        case "$way" in
            dalvikvm) command -v dalvikvm >/dev/null 2>&1 || continue ;;
            root) [ -n "$app_process" ] || continue ;;
            *) [ -n "$app_process" ] && [ -n "$su_bin" ] || continue ;;
        esac
        : > "$out"
        # The value goes from file to file. It is never an argument, because
        # every process on the phone can read arguments of root processes.
        case "$way" in
            root) sh -c "$run" < "$sealed" > "$out" ;;
            su) "$su_bin" "$uid" -c "$run --no-drop" < "$sealed" > "$out" ;;
            domain) "$su_bin" -Z u:r:untrusted_app:s0 "$uid" -c "$run --no-drop" < "$sealed" > "$out" ;;
            dalvikvm)
                CLASSPATH="$apk" ANDROID_DATA=/data ANDROID_ROOT=/system \
                    dalvikvm -cp "$apk" "$BRIDGE_CLASS" --uid "$uid" --alias "$alias" < "$sealed" > "$out"
                ;;
        esac
        if [ "$?" -eq 0 ] && [ -s "$out" ]; then
            log_ok "Keystore opened the value (way: $way)"
            return 0
        fi
        log_info "Keystore bridge: no result (way: $way)"
    done
    : > "$out"
    return 1
}

VERB="${1:-}"
[ "$#" -gt 0 ] && shift
prepare_work_dir || exit 20
protocol_start "$VERB"
check_root

case "$VERB" in
    stop)
        for PKG in "$@"; do
            package_name_is_valid "$PKG" || protocol_finish 20
        done
        stop_browsers "$@"
        protocol_finish 0
        ;;
    backup)
        [ "$#" -eq 6 ] || protocol_finish 20
        if BACKUP=$(make_backup "$@"); then
            emit_event 1 "BACKUP" "BACKUP" "$BACKUP" "OK" 0
            protocol_finish 0
        fi
        stop_requested && protocol_finish 30
        protocol_finish 20
        ;;
    copy)
        [ "$#" -eq 2 ] && [ -f "$1" ] || protocol_finish 20
        case "$2" in ''|*[!0-9]*) protocol_finish 20 ;; esac
        copy_listed "$1" "$2"
        case "$?" in
            0) protocol_finish 0 ;;
            2) protocol_finish 30 ;;
            *) protocol_finish 10 ;;
        esac
        ;;
    unseal)
        [ "$#" -eq 6 ] && [ -f "$1" ] && [ -f "$6" ] || protocol_finish 20
        unseal "$@"
        RESULT=$?
        chown "$5:$5" "$4" 2>/dev/null
        chmod 600 "$4" 2>/dev/null
        [ "$RESULT" -eq 0 ] && protocol_finish 0
        protocol_finish 10
        ;;
    *)
        log_error "Unknown job: $VERB"
        protocol_finish 20
        ;;
esac
