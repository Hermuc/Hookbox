#!/usr/bin/env bash
# 手工构建 Vector/LSPosed 模块 APK（不依赖 Gradle）
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
SDK="${ANDROID_SDK:-D:/DevTools/Android/AndroidSdk}"
BT="$SDK/build-tools/36.0.0"
PLATFORM="$SDK/platforms/android-36/android.jar"
XPOSED_JAR="$ROOT/libs/xposed-api-82.jar"
BUILD="$ROOT/build"

rm -rf "$BUILD"
mkdir -p "$BUILD/classes" "$BUILD/dex"

echo "[1/6] javac"
javac -encoding UTF-8 -source 8 -target 8 -Xlint:-options \
  -cp "$PLATFORM;$XPOSED_JAR" \
  -d "$BUILD/classes" \
  $(find "$ROOT/src/java" -name '*.java')

echo "[2/6] d8"
CLASSES=$(find "$BUILD/classes" -name '*.class')
java -cp "$BT/lib/d8.jar" com.android.tools.r8.D8 \
  --lib "$PLATFORM" --min-api 24 --output "$BUILD/dex" $CLASSES

echo "[3/6] aapt2 link"
"$BT/aapt2.exe" link \
  -o "$BUILD/base.apk" \
  -I "$PLATFORM" \
  --manifest "$ROOT/src/AndroidManifest.xml" \
  -A "$ROOT/src/assets" \
  --auto-add-overlay

echo "[4/6] merge dex"
python - "$BUILD/base.apk" "$BUILD/dex" "$BUILD/unsigned.apk" <<'PY'
import os, sys, zipfile
base, dex_dir, out = sys.argv[1:4]
with zipfile.ZipFile(base) as zin, zipfile.ZipFile(out, 'w', zipfile.ZIP_DEFLATED) as zout:
    for item in zin.infolist():
        if item.filename.lower() == 'classes.dex' or item.filename.startswith('classes2'):
            continue
        zout.writestr(item, zin.read(item.filename))
    for name in sorted(os.listdir(dex_dir)):
        if name.endswith('.dex'):
            zout.write(os.path.join(dex_dir, name), name)
PY

echo "[5/6] zipalign"
"$BT/zipalign.exe" -f -p 4 "$BUILD/unsigned.apk" "$BUILD/aligned.apk"

echo "[6/6] apksigner"
KS="$ROOT/jishang.keystore"
if [ ! -f "$KS" ]; then
  keytool -genkeypair -keystore "$KS" -storepass jishangks2026 -keypass jishangks2026 \
    -alias jishang -keyalg RSA -keysize 2048 -validity 10000 \
    -dname "CN=Jishang, OU=Jishang, O=Jishang, L=Beijing, S=Beijing, C=CN"
fi
java -jar "$BT/lib/apksigner.jar" sign \
  --ks "$KS" --ks-pass pass:jishangks2026 --key-pass pass:jishangks2026 \
  --min-sdk-version 24 \
  --out "$BUILD/hook-module.apk" "$BUILD/aligned.apk"

echo "OK: $BUILD/hook-module.apk"
ls -la "$BUILD/hook-module.apk"
