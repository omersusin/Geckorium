#!/system/bin/sh
# ============================================================
#  rollback.sh [backup folder]: puts a browser back as it was
#  Without a folder it takes the newest complete backup.
# ============================================================
SCRIPT_DIR="$(cd "$(dirname "$0")" 2>/dev/null && pwd)"
. "${SCRIPT_DIR:-/data/local/tmp/geckorium/scripts}/common.sh"

BACKUP_PATH="${1:-}"

latest_complete_backup() {
    local pattern="$1" allow_safety="$2" cand base
    # Newest first, then require a manifest and COMPLETE marker before the
    # full verification pass. Incomplete backups are never selected.
    for cand in $(ls -dt ${pattern} 2>/dev/null); do
        base=$(basename "$cand")
        case "$base" in
            backup_[0-9][0-9][0-9][0-9][0-9][0-9][0-9][0-9]_[0-9][0-9][0-9][0-9][0-9][0-9])
                [ "$allow_safety" = "0" ] || continue
                ;;
            backup_[0-9][0-9][0-9][0-9][0-9][0-9][0-9][0-9]_[0-9][0-9][0-9][0-9][0-9][0-9]_safety)
                [ "$allow_safety" = "1" ] || continue
                ;;
            *) continue ;;
        esac
        [ -d "$cand" ] && [ ! -L "$cand" ] || continue
        [ -f "${cand}/manifest.txt" ] && [ ! -L "${cand}/manifest.txt" ] || continue
        [ -f "${cand}/COMPLETE" ] && [ ! -L "${cand}/COMPLETE" ] || continue
        printf '%s\n' "$cand"
        return 0
    done
    return 1
}

if [ -z "$BACKUP_PATH" ]; then
    BACKUP_PATH=$(latest_complete_backup "${WORK_DIR}/backup_[0-9]*_[0-9]*" 0 2>/dev/null || true)
    if [ -z "$BACKUP_PATH" ]; then
        BACKUP_PATH=$(latest_complete_backup "${WORK_DIR}/backup_[0-9]*_[0-9]*_safety" 1 2>/dev/null || true)
    fi
fi

if [ -z "$BACKUP_PATH" ] || [ ! -d "$BACKUP_PATH" ]; then
    echo "[ERR] Backup not found!" >&2
    exit 20
fi

prepare_work_dir || exit 20
protocol_start "rollback"
log_info "Backup: $BACKUP_PATH"
check_root

if perform_rollback "$BACKUP_PATH"; then
    protocol_finish 0
fi
if [ "$ROLLBACK_TOUCHED" != "1" ]; then
    log_error "Rollback refused or failed before changing the target"
    protocol_finish 20
fi
log_error "Rollback incomplete; the target may not be fully restored"
protocol_finish 22
