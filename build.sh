#!/bin/bash
set -e
cd "$(dirname "$0")"
BASE="$HOME/workspace/espaco-leituras-apk"
export JAVA_HOME="$BASE/tools/jdk-17.0.21.1+2"; export PATH="$JAVA_HOME/bin:$PATH"
BT="$BASE/tools/sdk/build-tools/34.0.0"; AJ="$BASE/tools/sdk/platforms/android-34/android.jar"
SRC=app/src/main; OUT=build; rm -rf "$OUT"; mkdir -p "$OUT/gen" "$OUT/classes" "$OUT/dex" "$SRC/res/values"
echo '<resources/>' > "$SRC/res/values/strings.xml"
"$BT/aapt2" compile --dir "$SRC/res" -o "$OUT/res.zip"
"$BT/aapt2" link -o "$OUT/base.apk" -I "$AJ" --manifest "$SRC/AndroidManifest.xml" -A "$SRC/assets" --java "$OUT/gen" "$OUT/res.zip"
find "$SRC/java" "$OUT/gen" -name '*.java' > "$OUT/sources.txt"
javac -encoding UTF-8 -source 17 -target 17 -cp "$AJ" -d "$OUT/classes" @"$OUT/sources.txt"
"$BT/d8" --lib "$AJ" --min-api 26 --output "$OUT/dex" $(find "$OUT/classes" -name '*.class')
cp "$OUT/base.apk" "$OUT/unsigned.apk"; (cd "$OUT/dex" && zip -q ../unsigned.apk classes.dex)
"$BT/zipalign" -f 4 "$OUT/unsigned.apk" "$OUT/aligned.apk"
if [ ! -f player.keystore ]; then keytool -genkeypair -keystore player.keystore -alias player -keyalg RSA -keysize 2048 -validity 10000 -storepass playerm3u -keypass playerm3u -dname "CN=LumeTV, O=Pessoal, C=BR"; fi
mkdir -p "$HOME/workspace/your_files"
"$BT/apksigner" sign --ks player.keystore --ks-pass pass:playerm3u --key-pass pass:playerm3u --out "$HOME/workspace/your_files/LumeTV.apk" "$OUT/aligned.apk"
"$BT/apksigner" verify --verbose "$HOME/workspace/your_files/LumeTV.apk"
"$BT/aapt2" dump badging "$HOME/workspace/your_files/LumeTV.apk" | head -5
ls -lh "$HOME/workspace/your_files/LumeTV.apk"
