#!/usr/bin/env bash
# Reconstruit l'APK à partir des sources : ./build-apk.sh
set -e
cd "$(dirname "$0")"
source .toolchain/env.sh
"$GRADLE" assembleRelease --no-daemon --console=plain
cp app/build/outputs/apk/release/app-release.apk Ondes.apk
echo "APK prêt : $(pwd)/Ondes.apk"
