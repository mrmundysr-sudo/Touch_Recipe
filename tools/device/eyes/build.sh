#!/bin/bash
# Builds eyes.apk with nothing but the Android SDK and a JDK:  tools/device/eyes/build.sh <out.apk>
set -e
here=$(cd "$(dirname "$0")" && pwd); out=$(realpath -m "$1"); sdk=${ANDROID_HOME:?set ANDROID_HOME}
bt=$(ls -d "$sdk"/build-tools/* | sort -V | tail -1); jar=$(ls -d "$sdk"/platforms/android-[0-9]* | sort -V | tail -1)/android.jar
w=$(mktemp -d); trap 'rm -rf "$w"' EXIT; cd "$w"; mkdir c d
javac -nowarn --release 8 -classpath "$jar" -d c "$here/Eyes.java" 2>&1 | grep -v "^warning\|^Note\|^[0-9]* warning" || true
"$bt/d8" --min-api 26 --lib "$jar" --output d $(find c -name '*.class')
"$bt/aapt2" link -o a.apk -I "$jar" --manifest "$here/AndroidManifest.xml" --min-sdk-version 26 --target-sdk-version 34
(cd d && zip -q ../a.apk classes.dex); "$bt/zipalign" -f 4 a.apk b.apk
keytool -genkeypair -keystore k -storepass android -keypass android -alias a -keyalg RSA -validity 9999 -dname CN=eyes >/dev/null 2>&1
"$bt/apksigner" sign --ks k --ks-pass pass:android --out "$out" b.apk; ls -la "$out"
