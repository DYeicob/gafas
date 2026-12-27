#!/usr/bin/env bash
# Compila la app sin Gradle, en dos versiones: gafas.apk, y gafas-mensajes.apk, que además lee los mensajes.
# Necesita ANDROID_HOME y, para firmar, CLAVE (PKCS8 en base64) y android/certificado.pem.
set -euo pipefail
cd "$(dirname "$0")"
BT=$(ls -d "$ANDROID_HOME"/build-tools/3[4-9]* | sort -V | tail -1)
JAR=$(ls -d "$ANDROID_HOME"/platforms/android-3[4-9]/android.jar | sort -V | tail -1)
rm -rf salida; mkdir -p salida/{res/drawable-nodpi,clases,gen}
cp -r res/. salida/res/; cp ../icono-192.png salida/res/drawable-nodpi/icono.png
"$BT/aapt2" compile --dir salida/res -o salida/res.zip
enlazar() {
  "$BT/aapt2" link -I "$JAR" --manifest "$1" --min-sdk-version 26 --target-sdk-version 33 \
    --version-code "${VERSION:-1}" --version-name "0.${VERSION:-1}" --java salida/gen -o "$2" salida/res.zip
}
sed '/INICIO mensajes/,/FIN mensajes/d' AndroidManifest.xml > salida/AndroidManifest.xml
enlazar salida/AndroidManifest.xml salida/gafas.base
enlazar AndroidManifest.xml salida/gafas-mensajes.base
javac -Xlint:all,-deprecation,-options -source 11 -target 11 -encoding UTF-8 -classpath "$JAR" -d salida/clases $(find src salida/gen -name '*.java')
"$BT/d8" --release --min-api 26 --lib "$JAR" --output salida $(find salida/clases -name '*.class')
(umask 077; base64 -d <<<"$CLAVE" > salida/clave.pk8)
for n in gafas gafas-mensajes; do
  (cd salida && zip -q $n.base classes.dex)
  "$BT/zipalign" -f 4 salida/$n.base salida/$n.alineada
  "$BT/apksigner" sign --key salida/clave.pk8 --cert certificado.pem --out salida/$n.apk salida/$n.alineada
  "$BT/apksigner" verify --verbose salida/$n.apk | head -5
  "$BT/aapt2" dump badging salida/$n.apk | grep -E 'package|sdk|uses-permission'
  echo "$n: lectura de mensajes $("$BT/aapt2" dump xmltree --file AndroidManifest.xml salida/$n.apk | grep -c BIND_NOTIFICATION_LISTENER || true)"
done
rm -f salida/clave.pk8
