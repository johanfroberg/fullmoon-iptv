#!/usr/bin/env bash
# Bygger Fullmoon IPTV och publicerar på GitHub.
#   bygg.sh beta    → "Fullmoon BETA" till releasen "beta" (bara för test)
#   bygg.sh vanner  → "Fullmoon IPTV" som ny "latest"-release (vännerna får den)
set -euo pipefail
KANAL="$1"
NOTES="$(printf '%s' "${NYHETER:-}" | head -1)"   # bara första raden
[ -z "$NOTES" ] && NOTES="Ny version av Fullmoon IPTV."

# --- Nyckel och inställningar från hemliga värden
if [ -z "${KEYSTORE_BASE64:-}" ] || [ -z "${KEYSTORE_PASSWORD:-}" ]; then
  echo "::error::KEYSTORE_BASE64 eller KEYSTORE_PASSWORD saknas under Settings → Secrets and variables → Actions."
  exit 1
fi
mkdir -p keystore dist
echo "$KEYSTORE_BASE64" | tr -d ' \r\n' | base64 -d > keystore/skridelimate-vanner.jks
cat > keystore/keystore.properties <<P
storeFile=keystore/skridelimate-vanner.jks
storePassword=$KEYSTORE_PASSWORD
keyAlias=skridelimate
keyPassword=$KEYSTORE_PASSWORD
P
cat > local.properties <<P
sdk.dir=$ANDROID_HOME
tmdb.key=${TMDB_KEY:-}
github.repo=$GITHUB_REPOSITORY
P

# --- Versionsnummer (minuter sedan 1970 – alltid större än förra gången)
CODE=$(( $(date +%s) / 60 ))
NAME="1.$(TZ=Europe/Stockholm date +%y%m%d.%H%M)"

BETA=false; [ "$KANAL" = beta ] && BETA=true
./gradlew :app:assembleVannerRelease -PvannerVersionCode=$CODE -PvannerVersionName=$NAME -Pbeta=$BETA --stacktrace

# --- Samma nyckel som vännernas installerade app – annars vägrar Android uppdatera
APK=$(ls app/build/outputs/apk/vanner/release/*.apk | head -1)
SHA=$(keytool -printcert -jarfile "$APK" | grep -m1 'SHA256:' | awk '{print $2}')
echo "Signerad med: $SHA"
if [ "$SHA" != "BD:C8:8F:B9:DB:48:CF:74:6F:8F:F1:75:31:B6:3D:FB:F7:E6:AE:30:9B:B9:B4:3D:20:24:03:CD:CF:B7:8C:CE" ]; then
  echo "::error::Fel signeringsnyckel – publicerar inte."
  exit 1
fi

if [ "$BETA" = true ]; then
  FIL=FullmoonBETA.apk; TAG=beta
  URL="https://github.com/$GITHUB_REPOSITORY/releases/download/beta/$FIL"
  VNAME="$NAME-beta"
else
  FIL=FullmoonIPTV.apk; TAG="v$NAME"
  URL="https://github.com/$GITHUB_REPOSITORY/releases/download/$TAG/$FIL"
  VNAME="$NAME"
fi
cp "$APK" "dist/$FIL"
python3 - "$CODE" "$VNAME" "$URL" "$NOTES" <<'PY'
import json, sys
code, name, url, notes = sys.argv[1:5]
json.dump({"versionCode": int(code), "versionName": name, "apk": url, "notes": notes},
          open("dist/update.json", "w", encoding="utf-8"), ensure_ascii=False, indent=2)
PY
cat dist/update.json

if [ "$BETA" = true ]; then
  # En enda fast release "beta" som skrivs över varje gång (räknas aldrig som "latest")
  if ! gh release view beta >/dev/null 2>&1; then
    gh release create beta --prerelease --latest=false --title "Fullmoon BETA (testversion)" \
      --notes "Testversion – bara för att prova nya saker innan de går ut till alla."
  fi
  gh release upload beta "dist/$FIL" dist/update.json --clobber
else
  gh release create "$TAG" "dist/$FIL" dist/update.json --title "Fullmoon IPTV $NAME" --notes "$NOTES" --latest
fi
echo "Klart: $VNAME"
