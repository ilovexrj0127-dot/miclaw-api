#!/bin/bash
# Build script for MiclawAPI KSU module
set -e

echo "=== Building MiclawAPI ==="

# Build APK
echo "[1/3] Building APK..."
./gradlew :app:assembleRelease

APK_PATH="app/build/outputs/apk/release/app-release.apk"
if [ ! -f "$APK_PATH" ]; then
    echo "Error: APK not found at $APK_PATH"
    exit 1
fi

# Copy APK to module
echo "[2/3] Packaging KSU module..."
mkdir -p ksu-module/system/app/MiclawApi
cp "$APK_PATH" ksu-module/system/app/MiclawApi/MiclawApi.apk

# Create zip
echo "[3/3] Creating flashable zip..."
cd ksu-module
rm -f ../MiclawAPI-v1.0.0.zip
zip -r ../MiclawAPI-v1.0.0.zip . -x "*.git*"
cd ..

echo ""
echo "=== Done! ==="
echo "Module: MiclawAPI-v1.0.0.zip"
echo ""
echo "Flash in KernelSU Manager, then configure signaldock:"
echo "  Base URL: http://127.0.0.1:9120/v1"
echo "  Model ID: miclaw"
echo "  API Key:  sk-dummy"
