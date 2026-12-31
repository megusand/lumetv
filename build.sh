#!/bin/bash
# Build manual do LumeTV (sem Gradle): baixa Media3/ExoPlayer do Google Maven
# na primeira vez, extrai classes.jar dos AARs, compila, dexa tudo junto.
set -e
cd "$(dirname "$0")"
BASE="$HOME/workspace/espaco-leituras-apk"
export JAVA_HOME="$BASE/tools/jdk-17.0.21.1+2"; export PATH="$JAVA_HOME/bin:$PATH"
BT="$BASE/tools/sdk/build-tools/34.0.0"; AJ="$BASE/tools/sdk/platforms/android-34/android.jar"
SRC=app/src/main; OUT=build; LIBS=libs
mkdir -p "$LIBS/jars" "$LIBS/res-exoplayer"

MEDIA3=1.4.1
fetch_aar() { # nome grupo-caminho versao
  local name="$1" path="$2" ver="$3"
  if [ ! -f "$LIBS/jars/$name.jar" ]; then
    echo "Baixando $name $ver..."
    curl -sL -o "$LIBS/$name.aar" "https://dl.google.com/dl/android/maven2/$path/$ver/$name-$ver.aar"
    unzip -oq "$LIBS/$name.aar" classes.jar -d "$LIBS/tmp-$name"
    mv "$LIBS/tmp-$name/classes.jar" "$LIBS/jars/$name.jar"
    rm -rf "$LIBS/tmp-$name"
  fi
}
fetch_jar() { # nome url
  if [ ! -f "$LIBS/jars/$1.jar" ]; then echo "Baixando $1..."; curl -sL -o "$LIBS/jars/$1.jar" "$2"; fi
}
for m in media3-exoplayer media3-exoplayer-hls media3-common media3-datasource \
         media3-decoder media3-extractor media3-container media3-database media3-ui; do
  fetch_aar "$m" "androidx/media3/$m" "$MEDIA3"
done
fetch_aar annotation-experimental "androidx/annotation/annotation-experimental" 1.3.1
fetch_aar exifinterface "androidx/exifinterface/exifinterface" 1.3.6
fetch_jar guava "https://repo1.maven.org/maven2/com/google/guava/guava/33.0.0-android/guava-33.0.0-android.jar"
fetch_jar collection "https://dl.google.com/dl/android/maven2/androidx/collection/collection/1.2.0/collection-1.2.0.jar"
fetch_jar annotation "https://dl.google.com/dl/android/maven2/androidx/annotation/annotation/1.3.0/annotation-1.3.0.jar"
# Recursos (strings) do ExoPlayer: necessários pro R$string dele existir.
rm -rf "$LIBS/res-exoplayer"; mkdir -p "$LIBS/res-exoplayer"
for aar in media3-exoplayer media3-ui; do
  unzip -oq "$LIBS/$aar.aar" 'res/*' -d "$LIBS/tmp-res"
  cp -r "$LIBS/tmp-res/res/"* "$LIBS/res-exoplayer/"
  rm -rf "$LIBS/tmp-res"
done

rm -rf "$OUT"; mkdir -p "$OUT/gen" "$OUT/classes" "$OUT/dex" "$SRC/res/values"
echo '<resources/>' > "$SRC/res/values/strings.xml"
# Compila recursos do app + strings do ExoPlayer num pacote só.
mkdir -p "$OUT/res-merged"
cp -r "$SRC/res/"* "$OUT/res-merged/"
cp -r "$LIBS/res-exoplayer/"* "$OUT/res-merged/"
"$BT/aapt2" compile --dir "$OUT/res-merged" -o "$OUT/res.zip"
"$BT/aapt2" link -o "$OUT/base.apk" -I "$AJ" --manifest "$SRC/AndroidManifest.xml" \
  -A "$SRC/assets" --java "$OUT/gen" \
  --extra-packages androidx.media3.exoplayer:androidx.media3.ui "$OUT/res.zip"
find "$SRC/java" "$OUT/gen" -name '*.java' > "$OUT/sources.txt"
CP="$AJ:$(echo "$LIBS"/jars/*.jar | tr ' ' ':')"
javac -encoding UTF-8 -source 17 -target 17 -cp "$CP" -d "$OUT/classes" @"$OUT/sources.txt"
"$BT/d8" --lib "$AJ" --min-api 26 --output "$OUT/dex" \
  $(find "$OUT/classes" -name '*.class') "$LIBS"/jars/*.jar
cp "$OUT/base.apk" "$OUT/unsigned.apk"
(cd "$OUT/dex" && zip -q ../unsigned.apk classes*.dex)
"$BT/zipalign" -f 4 "$OUT/unsigned.apk" "$OUT/aligned.apk"
if [ ! -f player.keystore ]; then keytool -genkeypair -keystore player.keystore -alias player -keyalg RSA -keysize 2048 -validity 10000 -storepass playerm3u -keypass playerm3u -dname "CN=LumeTV, O=Pessoal, C=BR"; fi
mkdir -p "$HOME/workspace/your_files"
"$BT/apksigner" sign --ks player.keystore --ks-pass pass:playerm3u --key-pass pass:playerm3u --out "$HOME/workspace/your_files/LumeTV.apk" "$OUT/aligned.apk"
"$BT/apksigner" verify --verbose "$HOME/workspace/your_files/LumeTV.apk"
"$BT/aapt2" dump badging "$HOME/workspace/your_files/LumeTV.apk" | head -5
ls -lh "$HOME/workspace/your_files/LumeTV.apk"
