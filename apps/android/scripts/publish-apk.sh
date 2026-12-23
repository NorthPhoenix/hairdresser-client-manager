#!/usr/bin/env bash
# Publishes a signed release APK to the folder the download server serves (docs/releasing.md):
#
#   client-manager-<versionName>.apk   this release's own file, which never changes afterwards
#   client-manager.apk                 the same file, for links that name no version
#   latest.json                        which release is published, written last
#
# and keeps the APK's R8 mapping, which turns the obfuscated frames of the app's crash reports
# (`app.crash.frames` in the server log) back into code, outside the download folder, which anyone
# can read: ~/hcm-backups/mappings/client-manager-<versionName>-mapping.txt.gz (HCM_MAPPING_FOLDER).
# The mapping is taken from the build that made the APK (HCM_MAPPING names another file) and kept
# only when it is that APK's own.
#
# The API offers an update only up to the release latest.json names, and links to its own file
# (docs/adr/0018), so the order of the deploy and this step does not matter any more.
#
# Usage: apps/android/scripts/publish-apk.sh <app-release.apk> [download folder, default ~/hcm-downloads]
set -euo pipefail

apk=${1:?"Usage: publish-apk.sh <app-release.apk> [download folder]"}
folder=${2:-"$HOME/hcm-downloads"}
sdk=${ANDROID_HOME:-"$HOME/Android/Sdk"}
tools=$(ls -d "$sdk"/build-tools/*/ | sort -V | tail -1)

fail() {
  echo "publish-apk: $*" >&2
  exit 1
}

[[ -f $apk ]] || fail "no APK at $apk"
[[ -d $folder ]] || fail "no download folder at $folder"

badging=$("$tools/aapt2" dump badging "$apk" | sed -n 1p)
code=$(sed -n "s/.* versionCode='\([0-9]*\)'.*/\1/p" <<<"$badging")
name=$(sed -n "s/.* versionName='\([^']*\)'.*/\1/p" <<<"$badging")
[[ $code =~ ^[1-9][0-9]{0,9}$ ]] || fail "the APK names no valid versionCode"
[[ $name =~ ^[0-9A-Za-z.+-]{1,50}$ ]] || fail "the APK names no valid versionName"

# Signed, and with the key of the APK that is published now: Android installs no update signed otherwise.
certificate() { "$tools/apksigner" verify --print-certs "$1" | sed -n "s/.*certificate SHA-256 digest: //p" | sed -n 1p; }
signed=$(certificate "$apk") || fail "the APK is not signed"
[[ -n $signed ]] || fail "the APK is not signed"
if [[ -f $folder/client-manager.apk ]]; then
  [[ $(certificate "$folder/client-manager.apk") == "$signed" ]] || fail "the APK is signed with another key than $folder/client-manager.apk"
fi

# Never an older release than the published one: Android does not install a lower versionCode over a higher one.
if [[ -f $folder/latest.json ]]; then
  current=$(sed -n 's/.*"versionCode": *\([0-9]*\).*/\1/p' "$folder/latest.json" | sed -n 1p)
  if [[ -n $current ]] && ((code < current)); then
    fail "versionCode $code is older than the published $current"
  fi
fi

file="client-manager-$name.apk"
sha256=$(sha256sum "$apk" | cut -d' ' -f1)

# R8 writes the id of its mapping into the APK's code and at the top of the mapping.
mapping=${HCM_MAPPING:-"$(dirname "$apk")/../../mapping/release/mapping.txt"}
mappings=${HCM_MAPPING_FOLDER:-"$HOME/hcm-backups/mappings"}
map_id=$( (unzip -p "$apk" 'classes*.dex' | grep -a -o -m1 '"pg-map-id":"[0-9a-f]*"' | head -1 | sed 's/.*:"\([0-9a-f]*\)"/\1/') || true)
kept_mapping="$mappings/client-manager-$name-mapping.txt.gz"
# Never in the way of the release: without it only the release's crash reports cannot be read back.
if ! [[ -n $map_id && -f $mapping ]] || ! head -20 "$mapping" | grep -q -x "# pg_map_id: $map_id"; then
  echo "publish-apk: warning: no R8 mapping of this APK at $mapping; the frames of its crash reports cannot be read back" >&2
elif mkdir -p "$mappings" && gzip -c "$mapping" >"$kept_mapping.tmp" && mv -f "$kept_mapping.tmp" "$kept_mapping"; then
  echo "Kept its R8 mapping as $kept_mapping."
else
  rm -f "$kept_mapping.tmp"
  echo "publish-apk: warning: could not keep the R8 mapping in $mappings; the frames of this release's crash reports cannot be read back" >&2
fi

# Each file lands whole (copied beside it, then renamed), and latest.json only once the APK it names is there.
publish() {
  cp "$1" "$folder/.$2.tmp"
  chmod 644 "$folder/.$2.tmp"
  mv -f "$folder/.$2.tmp" "$folder/$2"
}
publish "$apk" "$file"
publish "$apk" client-manager.apk
manifest=$(mktemp)
printf '{\n  "versionCode": %s,\n  "versionName": "%s",\n  "file": "%s",\n  "sha256": "%s",\n  "publishedAt": "%s"\n}\n' \
  "$code" "$name" "$file" "$sha256" "$(date -u +%Y-%m-%dT%H:%M:%SZ)" >"$manifest"
publish "$manifest" latest.json
rm -f "$manifest"

echo "Published $name (versionCode $code) as $folder/$file, client-manager.apk and latest.json."
