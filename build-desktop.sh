#!/usr/bin/env bash
# Reconstruit l'application Windows (Ondes.exe + zip) : ./build-desktop.sh
set -e
cd "$(dirname "$0")"
source .toolchain/env.sh
"$GRADLE" -p desktop clean fatJar --no-daemon --console=plain
rm -rf desktop/dist
mkdir -p desktop/dist/input
cp desktop/build/libs/ondes-desktop.jar desktop/dist/input/
"$JAVA_HOME/bin/jpackage" --type app-image --name Ondes --app-version "1.0" \
  --input desktop/dist/input --main-jar ondes-desktop.jar --main-class com.ondes.desktop.Launcher \
  --icon desktop/icon.ico --dest desktop/dist \
  --add-modules java.base,java.desktop,java.logging,java.xml,java.prefs,jdk.unsupported,jdk.crypto.ec \
  --java-options "-Dfile.encoding=UTF-8" --java-options "-Xmx256m"
rm -rf desktop/dist/input
(cd desktop/dist && "$JAVA_HOME/bin/jar" cfM ../../Ondes-Windows.zip Ondes)
echo "Appli Windows prête : $(pwd)/Ondes-Windows.zip"
