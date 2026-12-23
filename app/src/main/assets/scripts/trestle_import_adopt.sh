#!/system/bin/sh
# Adopt old Trestle backups into the Geckorium work directory without modifying
# the old directory. Each candidate is copied to a staging directory, verified
# with common.sh verify_backup_dir (which accepts both legacy Trestle and new
# Geckorium manifests), then renamed into place. Incomplete or unsafe backups
# are counted in skipped and never adopted.
set -u

OLD_DIR="${1:-}"
NEW_DIR="${2:-}"
COMMON="${3:-}"

if [ -z "$OLD_DIR" ] || [ -z "$NEW_DIR" ] || [ -z "$COMMON" ]; then
    echo "[ERR] usage: trestle_import_adopt.sh <old_work_dir> <new_work_dir> <common.sh>" >&2
    exit 2
fi
if [ ! -f "$COMMON" ]; then
    echo "[ERR] common.sh not found" >&2
    exit 2
fi

export WORK_DIR="$NEW_DIR"
export LOG_FILE=/dev/null
# shellcheck disable=SC1090
. "$COMMON" >/dev/null 2>&1

if ! mkdir -p "$NEW_DIR" 2>/dev/null; then
    echo "GECKORIUM_ADOPT_FAILED=1"
    exit 0
fi
chmod 700 "$NEW_DIR" 2>/dev/null || true

adopted=0
skipped=0
existing=0

if [ -d "$OLD_DIR" ] && [ ! -L "$OLD_DIR" ]; then
    for d in "$OLD_DIR"/backup_*; do
        [ -d "$d" ] || continue
        if [ -L "$d" ]; then
            skipped=$((skipped + 1))
            continue
        fi
        base=$(basename "$d")
        case "$base" in
            backup_[0-9][0-9][0-9][0-9][0-9][0-9][0-9][0-9]_[0-9][0-9][0-9][0-9][0-9][0-9]|\
            backup_[0-9][0-9][0-9][0-9][0-9][0-9][0-9][0-9]_[0-9][0-9][0-9][0-9][0-9][0-9]_safety)
                ;;
            *)
                skipped=$((skipped + 1))
                continue
                ;;
        esac
        if [ -e "$NEW_DIR/$base" ]; then
            existing=$((existing + 1))
            continue
        fi
        stage="$NEW_DIR/.import_${base}_$$"
        rm -rf "$stage" 2>/dev/null
        if cp -a "$d" "$stage" 2>/dev/null && verify_backup_dir "$stage" >/dev/null 2>&1; then
            chmod 700 "$stage" 2>/dev/null || true
            if mv "$stage" "$NEW_DIR/$base" 2>/dev/null; then
                adopted=$((adopted + 1))
            else
                rm -rf "$stage" 2>/dev/null
                skipped=$((skipped + 1))
            fi
        else
            rm -rf "$stage" 2>/dev/null
            skipped=$((skipped + 1))
        fi
    done
fi

printf 'GECKORIUM_ADOPTED=%s GECKORIUM_SKIPPED=%s GECKORIUM_EXISTING=%s\n' \
    "$adopted" "$skipped" "$existing"
