#!/system/bin/sh
# MiclawAPI - post-fs-data setup
# Set permissions for system app

MODDIR=${0%/*}

# Ensure the APK has correct permissions
chmod 644 "$MODDIR/system/app/MiclawApi/MiclawApi.apk"
chown root:root "$MODDIR/system/app/MiclawApi/MiclawApi.apk"
