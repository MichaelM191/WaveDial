#!/bin/bash
# Builds WaveDial.apk with the Android kit in C:\android-build. Run from Git Bash: bash build.sh
set -e
cd "$(dirname "$0")"
K=C:/android-build; export JAVA_HOME=$K/jdk17; J=$JAVA_HOME/bin; T=$K/sdk/build-tools/37.0.0; A=$K/sdk/platforms/android-37.0/android.jar
rm -rf out; mkdir -p out/classes out/gen out/tests
"$T/aapt2" compile --dir res -o out/res.zip
"$T/aapt2" link -o out/base.apk -I "$A" --manifest AndroidManifest.xml --java out/gen --min-sdk-version 29 --target-sdk-version 33 --version-code 1 --version-name 1.0 out/res.zip
"$J/javac" -nowarn -encoding UTF-8 --release 11 -cp "$A" -d out/classes $(find src out/gen -name '*.java')
S=src/com/michael/wavedial
"$J/javac" -encoding UTF-8 -d out/tests $S/Channels.java $S/Shell.java $S/Router.java $S/Proxy.java test/Tests.java
"$J/java" -cp out/tests com.michael.wavedial.Tests
"$J/java" -cp "$T/lib/d8.jar" com.android.tools.r8.D8 --release --min-api 29 --lib "$A" --output out $(find out/classes -name '*.class')
(cd out && "$J/jar" uf base.apk classes.dex)
"$T/zipalign" -f 4 out/base.apk out/aligned.apk
# The same key must sign every update, or the phone refuses to install over the old version.
if [ ! -f wavedial.keystore ]; then
  (umask 077; head -c 24 /dev/urandom | base64 | tr -d '\n' > signing.txt)
  "$J/keytool" -genkeypair -keystore wavedial.keystore -alias wavedial -keyalg RSA -keysize 3072 -validity 10000 -dname CN=WaveDial -storepass:file signing.txt
fi
"$J/java" -jar "$T/lib/apksigner.jar" sign --ks wavedial.keystore --ks-pass file:signing.txt --out WaveDial.apk out/aligned.apk
"$J/java" -jar "$T/lib/apksigner.jar" verify WaveDial.apk
ls -l WaveDial.apk
