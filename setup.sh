#!/bin/bash
set -e

# ─────────────────────────────────────────────────────────────────────────
# ScreenGuardian — One-Command Setup Script
# Handles: dependency check, environment setup, build, install
# ─────────────────────────────────────────────────────────────────────────

SCRIPT_DIR="$(cd "$(dirname "$0")" && pwd)"
cd "$SCRIPT_DIR"

echo "╔══════════════════════════════════════════════════════════╗"
echo "║     ScreenGuardian — Setup & Build Script                ║"
echo "╚══════════════════════════════════════════════════════════╝"
echo ""

# ── 1. Check Java 17 ────────────────────────────────────────────────────
check_java() {
    if [ -d "/opt/homebrew/opt/openjdk@17" ]; then
        export JAVA_HOME="/opt/homebrew/opt/openjdk@17"
        export PATH="$JAVA_HOME/bin:$PATH"
        echo "✓ JDK 17 found at $JAVA_HOME"
        return 0
    fi
    return 1
}

if ! check_java; then
    echo "Installing JDK 17..."
    brew install openjdk@17
    export JAVA_HOME="/opt/homebrew/opt/openjdk@17"
    export PATH="$JAVA_HOME/bin:$PATH"
fi
echo "  Java version: $(java -version 2>&1 | head -1)"
echo ""

# ── 2. Check Android SDK ────────────────────────────────────────────────
export ANDROID_HOME="/opt/homebrew/share/android-commandlinetools"

if [ ! -d "$ANDROID_HOME/platforms/android-35" ]; then
    echo "Installing Android SDK Platform 35 + Build Tools..."
    brew install --cask android-commandlinetools android-platform-tools 2>/dev/null || true
    yes | sdkmanager --sdk_root="$ANDROID_HOME" \
        "platforms;android-35" "build-tools;35.0.0" 2>/dev/null || true
fi
echo "✓ Android SDK: $ANDROID_HOME"
echo ""

# ── 3. Write local.properties ───────────────────────────────────────────
echo "sdk.dir=$ANDROID_HOME" > local.properties
echo "✓ local.properties written"
echo ""

# ── 4. Build ────────────────────────────────────────────────────────────
BUILD_TYPE="${1:-debug}"
echo "Building $BUILD_TYPE APK..."
echo ""

if [ "$BUILD_TYPE" = "release" ]; then
    ./gradlew assembleRelease --no-daemon
    APK="app/build/outputs/apk/release/app-release.apk"
else
    ./gradlew assembleDebug --no-daemon
    APK="app/build/outputs/apk/debug/app-debug.apk"
fi

echo ""
if [ -f "$APK" ]; then
    SIZE=$(du -h "$APK" | cut -f1)
    echo "✓ Build successful!"
    echo "  APK: $APK ($SIZE)"
    echo ""
    echo "To install on a connected tablet:"
    echo "  adb install -r $APK"
    echo ""
    echo "Then follow the setup guide in README.md"
else
    echo "✗ Build failed — APK not found"
    exit 1
fi
