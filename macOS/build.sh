#!/bin/bash
set -euo pipefail
cd "$(dirname "$0")"
app=build/SONIQ.app
mkdir -p "$app/Contents/MacOS" "$app/Contents/Resources" build/SONIQ.iconset
cp Info.plist "$app/Contents/"
swift Icon.swift
iconutil -c icns build/SONIQ.iconset -o "$app/Contents/Resources/SONIQ.icns"
for arch in arm64 x86_64; do
    swiftc -O -target "$arch-apple-macos13.0" SONIQ.swift Library.swift -o "build/$arch"
done
lipo -create build/arm64 build/x86_64 -output "$app/Contents/MacOS/SONIQ"
codesign --force --sign - "$app"
codesign --verify --strict "$app"
ditto -c -k --keepParent "$app" build/SONIQ-1.15-macOS.zip
