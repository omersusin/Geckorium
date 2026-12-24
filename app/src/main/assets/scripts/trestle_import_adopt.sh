#!/system/bin/sh
# Adopt old Trestle backups into the Geckorium work directory without modifying
# the old directory. Each candidate is copied to a staging directory, verified
# with common.sh verify_backup_dir (which accepts both legacy Trestle and new
# Geckorium manifests), then renamed into place. Incomplete or unsafe backups
# are counted in skipped and never adopted.
set -u
umask 077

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

# Build a safe staged copy of a legacy Trestle backup that predates SCHEMA
# manifests. Old Trestle copied extra top-level scratch folders and a Firefox
# lock symlink into its backup folder. Keep only regular files inside the
# allowlisted payload prefixes, leave the source untouched and let
# verify_backup_dir validate the result against the legacy manifest.
stage_legacy_backup() {
    src="$1"
    dest="$2"
    rm -rf "$dest" 2>/dev/null
    if ! mkdir -p "$dest" 2>/dev/null; then
        return 1
    fi
    if [ ! -f "$src/manifest.txt" ] || [ -L "$src/manifest.txt" ] || \
       [ ! -f "$src/COMPLETE" ] || [ -L "$src/COMPLETE" ]; then
        rm -rf "$dest" 2>/dev/null
        return 1
    fi
    if ! cp "$src/manifest.txt" "$dest/manifest.txt" 2>/dev/null || \
       ! cp "$src/COMPLETE" "$dest/COMPLETE" 2>/dev/null; then
        rm -rf "$dest" 2>/dev/null
        return 1
    fi
    for top in target_files target_shared_prefs target_original_profile target_local_state; do
        srcdir="$src/$top"
        [ -d "$srcdir" ] && [ ! -L "$srcdir" ] || continue
        find "$srcdir" -type d 2>/dev/null | while IFS= read -r dir; do
            rel="${dir#"$src"/}"
            backup_payload_rel_safe "$rel" || continue
            if ! mkdir -p "$dest/$rel" 2>/dev/null; then
                : > "$dest/.stage_failed" 2>/dev/null || true
                break
            fi
        done
        find "$srcdir" -type f 2>/dev/null | while IFS= read -r file; do
            rel="${file#"$src"/}"
            backup_payload_rel_safe "$rel" || continue
            rel_dir=$(dirname "$rel")
            if ! mkdir -p "$dest/$rel_dir" 2>/dev/null || \
               ! cp "$file" "$dest/$rel" 2>/dev/null; then
                : > "$dest/.stage_failed" 2>/dev/null || true
                break
            fi
        done
    done
    if [ -e "$dest/.stage_failed" ]; then
        rm -rf "$dest" 2>/dev/null
        return 1
    fi
    if verify_backup_dir "$dest" >/dev/null 2>&1; then
        return 0
    fi
    rm -rf "$dest" 2>/dev/null
    return 1
}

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
        staged=0
        if [ -f "$d/manifest.txt" ] && [ ! -L "$d/manifest.txt" ] && \
           grep -q '^SCHEMA=' "$d/manifest.txt" 2>/dev/null; then
            # Modern manifests must verify exactly as copied; no sanitizing.
            rm -rf "$stage" 2>/dev/null
            if cp -a "$d" "$stage" 2>/dev/null && \
               verify_backup_dir "$stage" >/dev/null 2>&1; then
                staged=1
            fi
        elif stage_legacy_backup "$d" "$stage"; then
            staged=1
        fi
        if [ "$staged" = "1" ]; then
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
