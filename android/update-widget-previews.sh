#!/bin/sh
# Re-renders the widget picker pictures with the real widget code and sample data.
# Run after changing WidgetRenderer (the debug build must be installed), then rebuild.
# Usage: sh update-widget-previews.sh [folder for all images, including edge cases]
set -e
cd "$(dirname "$0")"
ADB="${ADB:-$(command -v adb || echo "${LOCALAPPDATA:-$HOME/AppData/Local}/Android/Sdk/platform-tools/adb.exe")}"
PKG=app.serenas.debug  # debug builds have their own package (D99)
RES=app/src/main/res/drawable-nodpi
OUT="${1:-}"
mkdir -p "$RES"
[ -z "$OUT" ] || mkdir -p "$OUT"

"$ADB" shell run-as $PKG rm -rf files/previews
"$ADB" shell am start -n $PKG/app.serenas.widget.ExportPreviewsActivity > /dev/null
n=0
until [ "$("$ADB" shell "run-as $PKG ls files/previews/done 2>/dev/null" | tr -d '\r')" = "files/previews/done" ]; do
    n=$((n + 1))
    [ "$n" -lt 20 ] || { echo "export did not finish"; exit 1; }
    sleep 1
done

for f in $("$ADB" shell run-as $PKG ls files/previews | tr -d '\r' | grep png); do
    case "$f" in
        widget_preview_*) "$ADB" exec-out run-as $PKG cat "files/previews/$f" > "$RES/$f" ;;
    esac
    [ -z "$OUT" ] || "$ADB" exec-out run-as $PKG cat "files/previews/$f" > "$OUT/$f"
done
ls "$RES"
