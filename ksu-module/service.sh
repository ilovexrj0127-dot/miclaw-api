#!/system/bin/sh
# MiclawAPI - Auto-start service
# Runs as root via KernelSU module

MODDIR=${0%/*}
APK="$MODDIR/system/app/MiclawApi/MiclawApi.apk"
PKG="com.miclaw.api"

# Wait for system boot
while [ "$(getprop sys.boot_completed)" != "1" ]; do
    sleep 2
done
sleep 5

# Install APK if not present or outdated
INSTALLED=$(dumpsys package "$PKG" 2>/dev/null | grep versionCode | head -1 | sed 's/.*versionCode=\([0-9]*\).*/\1/')
APK_VER=$(aapt dump badging "$APK" 2>/dev/null | grep versionCode | sed "s/.*versionCode='\([0-9]*\)'.*/\1/")

if [ "$INSTALLED" != "$APK_VER" ]; then
    pm install -r -g "$APK" 2>/dev/null
    sleep 2
fi

# Grant Miclaw permission
pm grant "$PKG" com.aios.osbot.permission.EXTERNAL_AGENT 2>/dev/null

# Start the service
am startservice -n "$PKG/.MainService" 2>/dev/null

# Log
log -t MiclawAPI "Service started on port 9120"
