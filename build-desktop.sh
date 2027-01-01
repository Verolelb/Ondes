#!/usr/bin/env bash
# Reconstruit l'appli Windows : dossier portable, installateur (setup) et exe portable.
set -e
cd "$(dirname "$0")"
source .toolchain/env.sh
"$GRADLE" -p desktop clean fatJar --no-daemon --console=plain

VERSION="1.0"
WIX="$PWD/.toolchain/wix"
if [ ! -f "$WIX/candle.exe" ]; then
  echo "Téléchargement de WiX Toolset 3.14 (pour l'installateur Windows)…"
  mkdir -p "$WIX"
  curl -sL -o "$WIX/wix.zip" https://github.com/wixtoolset/wix3/releases/download/wix3141rtm/wix314-binaries.zip
  (cd "$WIX" && "$JAVA_HOME/bin/jar" xf wix.zip)
  rm -f "$WIX/wix.zip"
fi
export PATH="$WIX:$PATH"

JPACKAGE="$JAVA_HOME/bin/jpackage"
COMMON=( --name Ondes --app-version "$VERSION" --icon desktop/icon.ico
  --add-modules java.base,java.desktop,java.logging,java.xml,java.prefs,jdk.unsupported,jdk.crypto.ec
  --java-options "-Dfile.encoding=UTF-8" --java-options "-Xmx256m" )

rm -rf desktop/dist
mkdir -p desktop/dist/input
cp desktop/build/libs/ondes-desktop.jar desktop/dist/input/

# ffmpeg lit tous les formats de radio (MP3, AAC, AAC+, OGG, FLAC, HLS).
FFMPEG_DIR="$PWD/.toolchain/ffmpeg"
FFMPEG="$FFMPEG_DIR/ffmpeg.exe"
if [ ! -f "$FFMPEG" ]; then
  echo "Téléchargement de ffmpeg (moteur audio)…"
  mkdir -p "$FFMPEG_DIR"
  curl -fsSL -o "$FFMPEG_DIR/ffmpeg.zip" https://www.gyan.dev/ffmpeg/builds/ffmpeg-release-essentials.zip
  unzip -o -q "$FFMPEG_DIR/ffmpeg.zip" -d "$FFMPEG_DIR"
  FFEXE="$(find "$FFMPEG_DIR" -name ffmpeg.exe | head -1)"
  cp "$FFEXE" "$FFMPEG"
  rm -rf "$FFMPEG_DIR/ffmpeg.zip" "$FFMPEG_DIR"/ffmpeg-*-essentials_build
fi
cp "$FFMPEG" desktop/dist/input/ffmpeg.exe

echo "== Dossier portable (app-image)"
"$JPACKAGE" --type app-image "${COMMON[@]}" \
  --input desktop/dist/input --main-jar ondes-desktop.jar --main-class com.ondes.desktop.Launcher \
  --dest desktop/dist

echo "== Installateur Windows (setup)"
"$JPACKAGE" --type exe "${COMMON[@]}" \
  --input desktop/dist/input --main-jar ondes-desktop.jar --main-class com.ondes.desktop.Launcher \
  --dest desktop/dist --win-dir-chooser --win-shortcut --win-menu --win-menu-group Ondes \
  --win-upgrade-uuid 7f2d3c1a-5b8e-4a4e-9f0a-2c6d1b3e8a41

rm -rf desktop/dist/input
cp "desktop/dist/Ondes-$VERSION.exe" "Ondes-Setup-$VERSION.exe"

echo "== Exe portable (un seul fichier)"
# L'archive de l'application est embarquée dans un petit lanceur compilé avec csc (.NET Framework, présent sur Windows 10/11).
"$JAVA_HOME/bin/jar" cfM desktop/dist/payload.zip -C desktop/dist Ondes
CSC="/c/Windows/Microsoft.NET/Framework64/v4.0.30319/csc.exe"
[ -x "$CSC" ] || CSC="/c/Windows/Microsoft.NET/Framework/v4.0.30319/csc.exe"
FW_DIR="$(dirname "$CSC")"
"$CSC" -nologo -optimize+ -target:winexe -out:"Ondes-Portable-$VERSION.exe" \
  "-win32icon:$(cygpath -w desktop/icon.ico)" \
  "-r:$FW_DIR\\System.IO.Compression.dll" "-r:$FW_DIR\\System.IO.Compression.FileSystem.dll" \
  "-resource:$(cygpath -w desktop/dist/payload.zip),OndesPayload.zip" \
  "$(cygpath -w desktop/launcher/OndesLauncher.cs)"
rm -f desktop/dist/payload.zip

echo "Appli Windows prête :"
echo "  $(pwd)/Ondes-Setup-$VERSION.exe      (installateur)"
echo "  $(pwd)/Ondes-Portable-$VERSION.exe   (exe portable, sans installation)"
echo "  $(pwd)/desktop/dist/Ondes/Ondes.exe  (dossier portable)"
