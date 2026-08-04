#!/system/bin/sh
# MiclawAPI - Auto-start service via KSU

MODDIR=${0%/*}
PKG="com.miclaw.api"

# Wait for system boot
while [ "$(getprop sys.boot_completed)" != "1" ]; do
    sleep 2
done
sleep 5

# Install APK
APK="$MODDIR/system/app/MiclawApi/MiclawApi.apk"
if [ -f "$APK" ]; then
    pm install -r -g "$APK" 2>/dev/null
    sleep 2
fi

# Grant permissions
pm grant "$PKG" android.permission.INTERNET 2>/dev/null
pm grant "$PKG" android.permission.FOREGROUND_SERVICE 2>/dev/null
pm grant "$PKG" android.permission.RECEIVE_BOOT_COMPLETED 2>/dev/null
pm grant "$PKG" android.permission.POST_NOTIFICATIONS 2>/dev/null
# Try granting Miclaw permission (may fail if signature-level)
pm grant "$PKG" com.aios.osbot.permission.EXTERNAL_AGENT 2>/dev/null

# Start the service
am startservice -n "$PKG/.MainService" 2>/dev/null

log -t MiclawAPI "Service started"
