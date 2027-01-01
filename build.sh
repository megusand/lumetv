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

# --- Google Cast (v3.9): SDK oficial + AndroidX/mediarouter que ele exige.
# Versões = as declaradas no POM do cast-framework 22.0.0 (mínimas testadas
# pelo Google). Sem isso: NoClassDefFoundError igual ao PlayerView na v1.8.
CAST_DEPS="
androidx.appcompat appcompat 1.1.0
androidx.appcompat appcompat-resources 1.2.0
androidx.arch.core core-runtime 2.0.0
androidx.asynclayoutinflater asynclayoutinflater 1.0.0
androidx.coordinatorlayout coordinatorlayout 1.0.0
androidx.core core 1.10.1
androidx.cursoradapter cursoradapter 1.0.0
androidx.customview customview 1.0.0
androidx.documentfile documentfile 1.0.0
androidx.drawerlayout drawerlayout 1.0.0
androidx.fragment fragment 1.1.0
androidx.interpolator interpolator 1.0.0
androidx.legacy legacy-support-core-ui 1.0.0
androidx.legacy legacy-support-core-utils 1.0.0
androidx.lifecycle lifecycle-livedata 2.0.0
androidx.lifecycle lifecycle-livedata-core 2.0.0
androidx.lifecycle lifecycle-runtime 2.3.1
androidx.lifecycle lifecycle-viewmodel 2.0.0
androidx.loader loader 1.0.0
androidx.localbroadcastmanager localbroadcastmanager 1.0.0
androidx.media media 1.6.0
androidx.mediarouter mediarouter 1.6.0
androidx.palette palette 1.0.0
androidx.print print 1.0.0
androidx.recyclerview recyclerview 1.1.0
androidx.slidingpanelayout slidingpanelayout 1.0.0
androidx.swiperefreshlayout swiperefreshlayout 1.0.0
androidx.vectordrawable vectordrawable 1.1.0
androidx.vectordrawable vectordrawable-animated 1.1.0
androidx.versionedparcelable versionedparcelable 1.1.1
androidx.viewpager viewpager 1.0.0
com.google.android.datatransport transport-api 3.0.0
com.google.android.datatransport transport-backend-cct 3.1.3
com.google.android.datatransport transport-runtime 3.1.3
com.google.android.gms play-services-base 18.5.0
com.google.android.gms play-services-basement 18.4.0
com.google.android.gms play-services-cast 22.0.0
com.google.android.gms play-services-cast-framework 22.0.0
com.google.android.gms play-services-flags 18.1.0
com.google.android.gms play-services-tasks 18.2.0
com.google.firebase firebase-encoders-json 18.0.0
"
echo "$CAST_DEPS" | while read -r grp name ver; do
  [ -n "$name" ] || continue
  fetch_aar "$name" "$(echo "$grp" | tr . /)/$name" "$ver"
done
fetch_jar arch-core-common "https://dl.google.com/dl/android/maven2/androidx/arch/core/core-common/2.0.0/core-common-2.0.0.jar"
fetch_jar concurrent-futures "https://dl.google.com/dl/android/maven2/androidx/concurrent/concurrent-futures/1.1.0/concurrent-futures-1.1.0.jar"
fetch_jar lifecycle-common "https://dl.google.com/dl/android/maven2/androidx/lifecycle/lifecycle-common/2.3.1/lifecycle-common-2.3.1.jar"
fetch_jar firebase-encoders "https://dl.google.com/dl/android/maven2/com/google/firebase/firebase-encoders/17.0.0/firebase-encoders-17.0.0.jar"
fetch_jar firebase-encoders-proto "https://dl.google.com/dl/android/maven2/com/google/firebase/firebase-encoders-proto/16.0.0/firebase-encoders-proto-16.0.0.jar"
# v3.11: Cast -> TransportRuntime -> dagger shaded herda javax.inject.Provider.
# Sem isso: NoClassDefFoundError javax/inject/Provider e, em cascata,
# datatransport/runtime/dagger/internal/Factory (log do Theus v3.9/v3.10).
fetch_jar javax-inject "https://repo1.maven.org/maven2/javax/inject/javax.inject/1/javax.inject-1.jar"
fetch_jar dagger "https://repo1.maven.org/maven2/com/google/dagger/dagger/2.48/dagger-2.48.jar"

# Recursos (strings) do ExoPlayer: necessários pro R$string dele existir.
rm -rf "$LIBS/res-exoplayer"; mkdir -p "$LIBS/res-exoplayer"
for aar in media3-exoplayer media3-ui; do
  unzip -oq "$LIBS/$aar.aar" 'res/*' -d "$LIBS/tmp-res"
  cp -r "$LIBS/tmp-res/res/"* "$LIBS/res-exoplayer/"
  rm -rf "$LIBS/tmp-res"
done

rm -rf "$OUT"; mkdir -p "$OUT/gen" "$OUT/classes" "$OUT/dex" "$SRC/res/values"
echo '<resources/>' > "$SRC/res/values/strings.xml"
# Recursos: app + ExoPlayer + AARs do Cast, cada um compilado separado
# (values/ duplicados entre AARs quebram se mesclar numa pasta só).
mkdir -p "$OUT/res-merged" "$OUT/res-zips"
cp -r "$SRC/res/"* "$OUT/res-merged/"
cp -r "$LIBS/res-exoplayer/"* "$OUT/res-merged/"
"$BT/aapt2" compile --dir "$OUT/res-merged" -o "$OUT/res-zips/app.zip"
CAST_PKGS=""
echo "$CAST_DEPS" | while read -r grp name ver; do
  [ -n "$name" ] || continue
  if unzip -l "$LIBS/$name.aar" 'res/*' >/dev/null 2>&1; then
    rm -rf "$OUT/tmp-aar"; mkdir -p "$OUT/tmp-aar"
    unzip -oq "$LIBS/$name.aar" 'res/*' -d "$OUT/tmp-aar" || true
    if [ -d "$OUT/tmp-aar/res" ] && [ -n "$(ls -A "$OUT/tmp-aar/res")" ]; then
      python3 tools/dedupe_res.py "$OUT/tmp-aar/res" "$OUT/res-seen.txt"
      "$BT/aapt2" compile --dir "$OUT/tmp-aar/res" -o "$OUT/res-zips/$name.zip"
    fi
  fi
done
CAST_PKGS="androidx.appcompat:androidx.appcompat.resources:androidx.arch.core:androidx.asynclayoutinflater:androidx.coordinatorlayout:androidx.core:androidx.cursoradapter:androidx.customview:androidx.documentfile:androidx.drawerlayout:androidx.fragment:androidx.interpolator:androidx.legacy.coreui:androidx.legacy.coreutils:androidx.lifecycle:androidx.lifecycle.livedata:androidx.lifecycle.livedata.core:androidx.lifecycle.viewmodel:androidx.loader:androidx.localbroadcastmanager:androidx.media:androidx.mediarouter:androidx.palette:androidx.print:androidx.recyclerview:androidx.slidingpanelayout:androidx.swiperefreshlayout:androidx.vectordrawable:androidx.versionedparcelable:androidx.viewpager:com.google.android.datatransport:com.google.android.datatransport.backend.cct:com.google.android.datatransport.runtime:com.google.android.gms.base:com.google.android.gms.cast:com.google.android.gms.cast.framework:com.google.android.gms.common:com.google.android.gms.flags:com.google.android.gms.tasks:com.google.firebase.encoders.json"
"$BT/aapt2" link --auto-add-overlay -c en,pt -o "$OUT/base.apk" -I "$AJ" --manifest "$SRC/AndroidManifest.xml" \
  -A "$SRC/assets" --java "$OUT/gen" \
  --extra-packages "androidx.media3.exoplayer:androidx.media3.ui:$CAST_PKGS" \
  "$OUT/res-zips/core.zip" "$OUT/res-zips/appcompat.zip" "$OUT/res-zips/appcompat-resources.zip" "$OUT/res-zips/coordinatorlayout.zip" "$OUT/res-zips/media.zip" "$OUT/res-zips/mediarouter.zip" "$OUT/res-zips/play-services-basement.zip" "$OUT/res-zips/play-services-base.zip" "$OUT/res-zips/play-services-cast.zip" "$OUT/res-zips/play-services-cast-framework.zip" "$OUT/res-zips/recyclerview.zip" "$OUT/res-zips/app.zip"
find "$SRC/java" "$OUT/gen" -name '*.java' > "$OUT/sources.txt"
CP="$AJ:$(echo "$LIBS"/jars/*.jar | tr ' ' ':')"
javac -encoding UTF-8 -source 17 -target 17 -cp "$CP" -d "$OUT/classes" @"$OUT/sources.txt"
# R8 (v3.9): sem shrink o APK com Cast passa de 6,5 MB e o b64 não cabe
# no push do GitHub (413). Keep rules em tools/keep.pro.
# v3.10: regras consumer dos AARs (Cast/AndroidX) — ignorar isso quebrava
# reflexão/proto em runtime. Sem ofuscar: nome de classe é contrato.
: > "$OUT/consumer.pro"
for aar in "$LIBS"/*.aar; do unzip -p "$aar" proguard.txt >> "$OUT/consumer.pro" 2>/dev/null || true; echo >> "$OUT/consumer.pro"; done
java -cp "$BT/lib/d8.jar" com.android.tools.r8.R8 --release --min-api 26 \
  --lib "$AJ" --pg-conf tools/keep.pro --pg-conf "$OUT/consumer.pro" --output "$OUT/dex" \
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
