#!/usr/bin/env bash
# Reusable build pipeline for Neon Dodge (no Gradle / no Android SDK / no AndroidX).
# Usage: bash build.sh            (optional: ANDROID_JAR=/path/to/android.jar bash build.sh)
set -euo pipefail

ROOT="$(cd "$(dirname "$0")" && pwd)"
APP="$ROOT/app"
BUILD="$ROOT/build"
DEPS="$ROOT/deps"
PKG=com.gg.neondodge
OUT="$ROOT/Neon-Dodge.apk"

# --- locate tools -------------------------------------------------------------
# Prefer a local zipalign (Android SDK / Termux); otherwise use the python fallback.
ZIPALIGN=""
command -v zipalign >/dev/null 2>&1 && ZIPALIGN="$(command -v zipalign)"
ZIPALIGN_PY=""
for p in "$ROOT/tools" /storage/emulated/0/.ggcode_tools; do
  [ -f "$p/zipalign_py.py" ] && ZIPALIGN_PY="$p/zipalign_py.py" && break
done

# --- locate android.jar -------------------------------------------------------
if [ -z "${ANDROID_JAR:-}" ]; then
  for c in "$ROOT/libs/android.jar" "$ROOT/deps/android.jar" \
           "${ANDROID_HOME:-/nonexistent}/platforms/android-33/android.jar" \
           "${ANDROID_SDK_ROOT:-/nonexistent}/platforms/android-33/android.jar" \
           /storage/emulated/0/.ggcode_tools/android.jar; do
    if [ -n "$c" ] && [ -f "$c" ]; then ANDROID_JAR="$c"; break; fi
  done
fi
[ -n "${ANDROID_JAR:-}" ] && [ -f "$ANDROID_JAR" ] || {
  echo "ERROR: android.jar not found."
  echo "       Put it at libs/android.jar or run: ANDROID_JAR=/path/android.jar bash build.sh"
  exit 1
}
echo "    android.jar: $ANDROID_JAR"

rm -rf "$BUILD"
mkdir -p "$BUILD/compiled" "$BUILD/classes" "$BUILD/dex" "$DEPS"

echo "==> 1/7 aapt2 compile resources"
aapt2 compile --dir "$APP/res" -o "$BUILD/compiled/res.zip"

echo "==> 2/7 aapt2 link (generates R.java + base APK)"
aapt2 link \
  -I "$ANDROID_JAR" \
  --manifest "$APP/AndroidManifest.xml" \
  --java "$BUILD/gen" \
  --min-sdk-version 21 --target-sdk-version 33 \
  --version-code 1 --version-name 1.0 \
  -o "$BUILD/base.apk" \
  "$BUILD/compiled/res.zip"

echo "==> 3/7 javac (source/target 8)"
javac -source 8 -target 8 -nowarn -encoding UTF-8 \
  -classpath "$ANDROID_JAR" \
  -d "$BUILD/classes" \
  $(find "$BUILD/gen" "$APP/src/com/gg/neondodge" -name '*.java' \
      ! -name 'EngineSelfTest.java')

# Fail loudly instead of shipping an empty (R.java-only) APK.
for cls in GameEngine GameView MainActivity NeonRenderer; do
  [ -f "$BUILD/classes/com/gg/neondodge/$cls.class" ] \
    || { echo "ERROR: javac did not produce $cls.class"; exit 1; }
done

echo "==> 4/7 d8 -> classes.dex"
d8 --min-api 21 --lib "$ANDROID_JAR" --output "$BUILD/dex" \
  $(find "$BUILD/classes" -name '*.class')

echo "==> 5/7 pack classes.dex at APK ROOT"
python3 - "$BUILD/base.apk" "$BUILD/dex/classes.dex" "$BUILD/unsigned.apk" <<'PY'
import sys, zipfile
base, dex, out = sys.argv[1], sys.argv[2], sys.argv[3]
with zipfile.ZipFile(base) as zin, zipfile.ZipFile(out, "w", zipfile.ZIP_DEFLATED) as zo:
    for it in zin.infolist():
        zo.writestr(it, zin.read(it.filename))
    zo.writestr("classes.dex", open(dex, "rb").read())
with zipfile.ZipFile(out) as z:
    names = z.namelist()
    assert "classes.dex" in names, "classes.dex missing"
    assert not [n for n in names if n.startswith("classes") and n != "classes.dex"], "stray dex"
    print("    classes.dex at root:", "classes.dex" in names)
PY

echo "==> 6/7 4-byte align"
if [ -n "$ZIPALIGN" ]; then
  "$ZIPALIGN" -f 4 "$BUILD/unsigned.apk" "$BUILD/aligned.apk"
elif [ -n "$ZIPALIGN_PY" ]; then
  python3 "$ZIPALIGN_PY" "$BUILD/unsigned.apk" "$BUILD/aligned.apk" 4
else
  echo "ERROR: no zipalign found (install zipalign or add tools/zipalign_py.py)."
  exit 1
fi

echo "==> 7/7 sign (v1 + v2)"
KS="$DEPS/debug.keystore"
if [ ! -f "$KS" ]; then
  keytool -genkeypair -v -keystore "$KS" -storepass android -keypass android \
    -alias ggdebug -keyalg RSA -keysize 2048 -validity 10000 \
    -dname "CN=GG Code, OU=Games, O=GG, L=Local, S=Local, C=US" >/dev/null 2>&1
fi
apksigner sign --ks "$KS" --ks-pass pass:android --key-pass pass:android \
  --v1-signing-enabled true --v2-signing-enabled true \
  --out "$OUT" "$BUILD/aligned.apk"

echo "BUILD OK -> $OUT"
