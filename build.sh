#!/bin/bash
# 轻哔TV 一键构建脚本（不依赖 Gradle / Android Studio）
# 依赖：sdk/ 目录下的 aapt2 / d8 / apksigner / zipalign 与 android.jar，以及 JDK（javac/keytool）
set -e

ROOT="$(cd "$(dirname "$0")" && pwd -W)"
SDK="$(cd "$ROOT/../sdk" && pwd -W)"
BT="$SDK/android-10"
ANDROID_JAR="$SDK/android-11/android.jar"
JDK="$SDK/jdk8u514-b01/bin"
export JAVA_HOME="$SDK/jdk8u514-b01"
export PATH="$JDK:$PATH"
JAVAC="$JDK/javac.exe"
KEYTOOL="$JDK/keytool.exe"
OUT="$ROOT/build"
DIST="$ROOT/dist"
KS="$ROOT/litebili.keystore"
KS_PASS="litebili123"
VERSION_NAME="1.5.3"
VERSION_CODE="38"

echo "==> 清理构建目录"
python - "$OUT" <<'PY'
import os, sys
p = sys.argv[1]
for root, dirs, files in os.walk(p, topdown=False):
    for f in files:
        try: os.unlink(os.path.join(root, f))
        except OSError: pass
    for d in dirs:
        try: os.rmdir(os.path.join(root, d))
        except OSError: pass
PY
mkdir -p "$OUT/compiled" "$OUT/gen" "$OUT/classes" "$OUT/dex" "$DIST"

echo "==> 1/7 编译资源 (aapt2 compile)"
"$BT/aapt2.exe" compile --dir "$ROOT/res" -o "$OUT/compiled/res.zip"

echo "==> 2/7 链接资源与清单 (aapt2 link)"
"$BT/aapt2.exe" link -o "$OUT/unsigned.apk" \
  -I "$ANDROID_JAR" \
  --manifest "$ROOT/AndroidManifest.xml" \
  -R "$OUT/compiled/res.zip" \
  --java "$OUT/gen" \
  --min-sdk-version 19 --target-sdk-version 28 \
  --version-code "$VERSION_CODE" --version-name "$VERSION_NAME" \
  --auto-add-overlay

echo "==> 3/7 编译 Java 源码 (javac)"
find "$ROOT/java" "$OUT/gen" -name "*.java" > "$OUT/sources.txt"
mkdir -p "$OUT/cplib"
cp "$ROOT/libs/zxing-core-3.3.3.jar" "$ROOT/libs/exoplayer-core-classes.jar" \
   "$ROOT/libs/exoplayer-common-classes.jar" "$ROOT/libs/exoplayer-datasource-classes.jar" \
   "$ROOT/libs/exoplayer-decoder-classes.jar" "$ROOT/libs/exoplayer-extractor-classes.jar" \
   "$ROOT/libs/exoplayer-database-classes.jar" \
   "$ROOT/libs/guava.jar" "$ROOT/libs/checker-qual.jar" "$ROOT/libs/multidex-classes.jar" \
   "$OUT/cplib/"
if ! "$JAVAC" -encoding UTF-8 -source 1.8 -target 1.8 -nowarn \
    -bootclasspath "$ANDROID_JAR;$BT/core-lambda-stubs.jar" \
    -cp "$OUT/cplib/*" \
    -d "$OUT/classes" @"$OUT/sources.txt" > "$OUT/javac.log" 2>&1; then
  cat "$OUT/javac.log"
  echo "!! javac 编译失败"
  exit 1
fi
grep -v "bootstrap class path" "$OUT/javac.log" | grep -v "^注" | grep -v "^warning" || true

echo "==> 4/7 打包 class 文件"
python - "$OUT" <<'PY'
import os, sys, zipfile
out = sys.argv[1]
classes = os.path.join(out, "classes")
zpath = os.path.join(out, "classes.jar")
with zipfile.ZipFile(zpath, "w", zipfile.ZIP_DEFLATED) as z:
    for root, dirs, files in os.walk(classes):
        for f in files:
            if f.endswith(".class"):
                full = os.path.join(root, f)
                z.write(full, os.path.relpath(full, classes).replace("\\", "/"))
print("classes.jar ok")
PY

echo "==> 5/7 代码裁剪与生成 DEX (R8 无混淆裁剪)"
rm -f "$OUT/dex/"classes*.dex
"$JDK/java.exe" -Xmx2048M -cp "$BT/lib/d8.jar" com.android.tools.r8.R8 --release --no-minification \
  --lib "$ANDROID_JAR" --min-api 19 --output "$OUT/dex" \
  --pg-conf "$ROOT/proguard-rules.pro" --main-dex-rules "$ROOT/main-dex-rules.pro" \
  "$OUT/classes.jar" "$ROOT/libs/zxing-core-3.3.3.jar" \
  "$ROOT/libs/exoplayer-core-classes.jar" "$ROOT/libs/exoplayer-common-classes.jar" \
  "$ROOT/libs/exoplayer-datasource-classes.jar" "$ROOT/libs/exoplayer-decoder-classes.jar" \
  "$ROOT/libs/exoplayer-extractor-classes.jar" "$ROOT/libs/exoplayer-database-classes.jar" \
  "$ROOT/libs/guava.jar" "$ROOT/libs/checker-qual.jar" "$ROOT/libs/multidex-classes.jar" > "$OUT/d8.log" 2>&1 || { cat "$OUT/d8.log"; exit 1; }
ls -la "$OUT/dex"

echo "==> 6/7 合并 DEX 并对齐 (zipalign)"
python - "$OUT" <<'PY'
import os, sys, zipfile, shutil
out = sys.argv[1]
src = os.path.join(out, "unsigned.apk")
dst = os.path.join(out, "withdex.apk")
with zipfile.ZipFile(src, "r") as zin, zipfile.ZipFile(dst, "w", compression=zipfile.ZIP_DEFLATED, compresslevel=9) as zout:
    for item in zin.infolist():
        data = zin.read(item.filename)
        zi = zipfile.ZipInfo(item.filename)
        zi.compress_type = zipfile.ZIP_DEFLATED
        zi.external_attr = item.external_attr
        zout.writestr(zi, data, compress_type=zipfile.ZIP_DEFLATED, compresslevel=9)
    dex_dir = os.path.join(out, "dex")
    for f in sorted(os.listdir(dex_dir)):
        if f.startswith("classes") and f.endswith(".dex"):
            zout.write(os.path.join(dex_dir, f), f, compress_type=zipfile.ZIP_DEFLATED, compresslevel=9)
print("merged")
PY
"$BT/zipalign.exe" -f -p 4 "$OUT/withdex.apk" "$OUT/aligned.apk"

echo "==> 7/7 签名 (apksigner)"
if [ ! -f "$KS" ]; then
  "$KEYTOOL" -genkeypair -keystore "$KS" -alias litebili -keyalg RSA -keysize 2048 -validity 10000 \
    -storepass "$KS_PASS" -keypass "$KS_PASS" \
    -dname "CN=LiteBili TV, OU=Dev, O=LiteBili, L=Beijing, ST=Beijing, C=CN" > /dev/null 2>&1
fi
"$JDK/java.exe" -cp "$BT/lib/apksigner.jar" com.android.apksigner.ApkSignerTool sign \
  --ks "$KS" --ks-pass "pass:$KS_PASS" --key-pass "pass:$KS_PASS" \
  --ks-key-alias litebili --min-sdk-version 19 \
  --v1-signing-enabled true --v2-signing-enabled true \
  --out "$DIST/LiteBiliTV-$VERSION_NAME.apk" "$OUT/aligned.apk"

"$JDK/java.exe" -cp "$BT/lib/apksigner.jar" com.android.apksigner.ApkSignerTool verify --verbose "$DIST/LiteBiliTV-$VERSION_NAME.apk" | head -6
ls -la "$DIST"
echo "==> 构建完成: $DIST/LiteBiliTV-$VERSION_NAME.apk"
