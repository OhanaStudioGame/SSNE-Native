#!/usr/bin/env bash
set -euo pipefail
here="$(cd "$(dirname "$0")" && pwd)"
sdk="${ANDROID_HOME:?}"
ndk="${ANDROID_NDK:?}"
number="${BUILD_NUMBER:-1}"
build="$here/build"
stage="$build/apk"
tools="$(ls -d "$sdk"/build-tools/* | sort -V | tail -1)"
platform="$sdk/platforms/android-35/android.jar"
bin="$ndk/toolchains/llvm/prebuilt/linux-x86_64/bin"

launcher=()
command -v ccache > /dev/null && launcher=(-DCMAKE_C_COMPILER_LAUNCHER=ccache -DCMAKE_CXX_COMPILER_LAUNCHER=ccache)
cmake -S "$here" -B "$build/native" -G Ninja -DCMAKE_BUILD_TYPE=RelWithDebInfo \
  -DCMAKE_TOOLCHAIN_FILE="$ndk/build/cmake/android.toolchain.cmake" -DANDROID_ABI=arm64-v8a \
  -DANDROID_PLATFORM=android-29 -DANDROID_STL=c++_static -DOHANA_BUILD="$number" "${launcher[@]}"
cmake --build "$build/native" --target main

rm -rf "$stage"
mkdir -p "$stage/classes" "$stage/lib/arm64-v8a" "$build/symbols"
library="$(find "$build/native" -name libmain.so | head -1)"
cp "$library" "$build/symbols/"
"$bin/llvm-nm" -D --defined-only "$library" | awk '{print $NF}' | sort -u > "$build/symbols/exported.txt"
missing="$(comm -23 <(sort -u "$here/tools/engine-symbols.txt") "$build/symbols/exported.txt")"
[ -z "$missing" ] || { echo "missing engine symbols: $missing" >&2; exit 1; }
"$bin/llvm-strip" --strip-unneeded -o "$stage/lib/arm64-v8a/libmain.so" "$library"
"$bin/llvm-readelf" -d "$stage/lib/arm64-v8a/libmain.so" | grep -E "NEEDED|SONAME"

javac -source 8 -target 8 -encoding UTF-8 -Xlint:-options -bootclasspath "$tools/core-lambda-stubs.jar:$platform" -d "$stage/classes" \
  "$build"/native/_deps/sdl2-src/android-project/app/src/main/java/org/libsdl/app/*.java $(find "$here/java" -name '*.java')
"$tools/d8" --release --min-api 29 --lib "$platform" --output "$stage" $(find "$stage/classes" -name '*.class')
"$tools/aapt2" compile --dir "$here/res" -o "$stage/res.zip"
"$tools/aapt2" link -o "$stage/base.apk" -I "$platform" --manifest "$here/AndroidManifest.xml" \
  --min-sdk-version 29 --target-sdk-version 33 --version-code "$number" --version-name "1.$number" "$stage/res.zip"
(cd "$stage" && zip -q -0 base.apk lib/arm64-v8a/libmain.so && zip -q base.apk classes.dex)
"$tools/zipalign" -f -P 16 4 "$stage/base.apk" "$stage/aligned.apk"
"$tools/apksigner" sign --ks "$here/debug.keystore" --ks-pass pass:android --out "$build/ohana-sam.apk" "$stage/aligned.apk"
"$tools/apksigner" verify "$build/ohana-sam.apk"
"$tools/aapt2" dump badging "$build/ohana-sam.apk" | head -5
ls -la "$build/ohana-sam.apk"
