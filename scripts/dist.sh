#!/bin/bash
set -euo pipefail
variant=${1:-debug}
version=$(sed -n "s/.*versionName '\([^']*\)'.*/\1/p" app/build.gradle)
mkdir -p dist
for abi in arm64-v8a x86_64 universal; do
  name="NOA-Pocket-$version-$abi.apk"
  file="app/build/outputs/apk/$variant/app-$abi-$variant.apk"
  "$ANDROID_HOME/build-tools/35.0.0/apksigner" verify --verbose "$file"
  "$ANDROID_HOME/build-tools/35.0.0/zipalign" -c -P 16 4 "$file"
  if unzip -Z1 "$file" | grep -E "^lib/(armeabi-v7a|x86)/"; then echo "Unexpected 32-bit ABI"; exit 1; fi
  for arch in arm64-v8a x86_64; do
    if [[ $abi == universal || $abi == "$arch" ]]; then
      unzip -t "$file" "lib/$arch/libnoa.so"
    fi
  done
  cp "$file" "dist/$name"
done
cd dist
sha256sum NOA-Pocket-"$version"-*.apk > SHA256SUMS.txt
sha256sum -c SHA256SUMS.txt
