#!/bin/zsh
# Builds "Magic Screen.app" next to this script. macOS asks for Accessibility again after a rebuild.
set -e
cd "${0:h}"
APP="Magic Screen.app"
rm -rf "$APP"; mkdir -p "$APP/Contents/MacOS"
cat > "$APP/Contents/Info.plist" <<'P'
<?xml version="1.0" encoding="UTF-8"?>
<!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN" "http://www.apple.com/DTDs/PropertyList-1.0.dtd">
<plist version="1.0"><dict>
<key>CFBundleIdentifier</key><string>com.magicscreen.mac</string>
<key>CFBundleName</key><string>Magic Screen</string>
<key>CFBundleExecutable</key><string>MagicScreen</string>
<key>CFBundlePackageType</key><string>APPL</string>
<key>CFBundleShortVersionString</key><string>1.0</string>
<key>LSMinimumSystemVersion</key><string>13.0</string>
<key>LSUIElement</key><true/>
</dict></plist>
P
swiftc -O -swift-version 5 -target arm64-apple-macosx13.0 main.swift -o "$APP/Contents/MacOS/MagicScreen"
codesign --force --sign - "$APP"
