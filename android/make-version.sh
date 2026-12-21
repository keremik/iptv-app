#!/bin/bash
# Schreibt version.json zu einer APK (die App vergleicht damit ihre eigene Version, siehe Updater.kt).
# Aufruf:  ./make-version.sh <apk> <ausgabe.json>     Text zum Hinweis: release-notes.txt
set -e
apk="$1"; out="$2"; here="$(cd "$(dirname "$0")" && pwd)"
aapt="$(ls -d "${ANDROID_HOME:-$HOME/android-sdk}"/build-tools/*/ | tail -1)aapt"
line="$("$aapt" dump badging "$apk" 2>/dev/null | grep -m1 '^package:')"
code="$(sed -n "s/.*versionCode='\([0-9]*\)'.*/\1/p" <<<"$line")"
name="$(sed -n "s/.*versionName='\([^']*\)'.*/\1/p" <<<"$line")"
[ -n "$code" ] && [ -n "$name" ]
jq -n --argjson code "$code" --arg name "$name" --argjson size "$(stat -c %s "$apk")" \
  --arg sha256 "$(sha256sum "$apk" | cut -d' ' -f1)" --rawfile notes "$here/release-notes.txt" \
  '{code:$code,name:$name,size:$size,sha256:$sha256,notes:($notes|rtrimstr("\n"))}' > "$out"
cat "$out"
