#!/usr/bin/env bash
# Compila la app sin Gradle. Necesita ANDROID_HOME y, para firmar, CLAVE (PKCS8 en base64) y android/certificado.pem.
set -euo pipefail
cd "$(dirname "$0")"
BT=$(ls -d "$ANDROID_HOME"/build-tools/3[4-9]* | sort -V | tail -1)
JAR=$(ls -d "$ANDROID_HOME"/platforms/android-3[4-9]/android.jar | sort -V | tail -1)
rm -rf salida; mkdir -p salida/{res/drawable-nodpi,clases,gen}
cp -r res/. salida/res/; cp ../icono-192.png salida/res/drawable-nodpi/icono.png
"$BT/aapt2" compile --dir salida/res -o salida/res.zip
"$BT/aapt2" link -I "$JAR" --manifest AndroidManifest.xml --min-sdk-version 26 --target-sdk-version 33 \
  --version-code "${VERSION:-1}" --version-name "0.${VERSION:-1}" --java salida/gen -o salida/base.apk salida/res.zip
javac -Xlint:all,-deprecation,-options -source 11 -target 11 -encoding UTF-8 -classpath "$JAR" -d salida/clases $(find src salida/gen -name '*.java')
"$BT/d8" --release --min-api 26 --lib "$JAR" --output salida $(find salida/clases -name '*.class')
(cd salida && zip -q base.apk classes.dex)
"$BT/zipalign" -f 4 salida/base.apk salida/alineada.apk
(umask 077; base64 -d <<<"$CLAVE" > salida/clave.pk8)
"$BT/apksigner" sign --key salida/clave.pk8 --cert certificado.pem --out salida/gafas.apk salida/alineada.apk
rm -f salida/clave.pk8
"$BT/apksigner" verify --verbose salida/gafas.apk | head -5
"$BT/aapt2" dump badging salida/gafas.apk | grep -E 'package|sdk|uses-permission'
