#!/system/bin/sh
MODDIR=${0%/*}
# 等开机完成、网络起来
until [ "$(getprop sys.boot_completed)" = "1" ]; do sleep 2; done
. /data/adb/honk/settings.conf 2>/dev/null
sleep "${BOOT_DELAY:-5}"
[ -f "$MODDIR/disable" ] && exit 0
# 按 Wi-Fi 自动启停：开着时由它决定启停
if [ "$SMART" = 1 ]; then sh "$MODDIR/scripts/smart.sh" ensure; exit 0; fi
# Clarity App 的「开机自启」关掉时会创建这个文件
[ -f /data/adb/honk/no_autostart ] && exit 0
"$MODDIR/scripts/honk.sh" start
