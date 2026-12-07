#!/bin/zsh
# Builds build/sz-cast.apk without Gradle. Usage: ./build.sh [install]
set -e
cd "${0:A:h}"
SDK=$HOME/Library/Android/sdk; BT=$SDK/build-tools/36.0.0; PLAT=$SDK/platforms/android-36/android.jar
export JAVA_HOME=/opt/homebrew/opt/openjdk@17; PATH=$JAVA_HOME/bin:$SDK/platform-tools:$PATH
rm -rf build; mkdir -p build/classes build/dex
$BT/aapt2 compile --dir res -o build/res.zip
$BT/aapt2 link -o build/unsigned.apk -I $PLAT --manifest AndroidManifest.xml build/res.zip
javac -nowarn --release 17 -cp $PLAT -d build/classes src/com/intuition/szcast/*.java
$BT/d8 --release --min-api 29 --lib $PLAT --output build/dex $(find build/classes -name '*.class')
(cd build/dex && zip -qj ../unsigned.apk classes.dex)
$BT/zipalign -f 4 build/unsigned.apk build/aligned.apk
$BT/apksigner sign --ks $HOME/.android/debug.keystore --ks-pass pass:android --out build/sz-cast.apk build/aligned.apk
echo "built build/sz-cast.apk"
if [[ "$1" == install ]]; then adb install -r build/sz-cast.apk && adb shell am start -n com.intuition.szcast/.MainActivity; fi
