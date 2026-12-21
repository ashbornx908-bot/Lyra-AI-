#!/bin/sh
# device-check.sh — Verify the target Android environment before installing
# Pocket Jarvis. Requires adb and an online device/emulator.
#
# Usage: ./scripts/device-check.sh [serial]
#   serial: optional adb -s value (e.g. emulator-5554 or a device serial)

set -u

ADB="${ADB:-adb}"
if [ -n "${1:-}" ]; then
    ADB="$ADB -s $1"
fi

echo "== Pocket Jarvis device check =="
echo

$ADB devices >/dev/null 2>&1 || { echo "ERROR: adb not found or no daemon. Install platform-tools."; exit 1; }

echo "--- Connected devices ---"
$ADB devices
echo

echo "--- Android version / ABI ---"
$ADB shell getprop ro.build.version.release
$ADB shell getprop ro.product.cpu.abi
echo

echo "--- RAM ---"
$ADB shell cat /proc/meminfo | grep MemTotal
echo

echo "--- Storage (internal) ---"
$ADB shell df -h /data
echo

echo "--- External storage / SD card ---"
$ADB shell df -h /storage/emulated 2>/dev/null || $ADB shell df -h /mnt 2>/dev/null || true
echo

echo "--- Key permissions ---"
$ADB shell dumpsys package com.pocketjarvis.app 2>/dev/null | grep -E 'granted=true|granted=false|android.permission.' | head -40
echo

echo "--- Accessibility services (Lyra should be listed) ---"
$ADB shell settings get secure enabled_accessibility_services
echo

echo "--- Overlay permission ---"
$ADB shell appops get com.pocketjarvis.app SYSTEM_ALERT_WINDOW 2>/dev/null || true
echo

echo "== Done =="
