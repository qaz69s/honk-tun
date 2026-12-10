#!/system/bin/sh
MODDIR=${0%/*}
# 等开机完成、网络起来
until [ "$(getprop sys.boot_completed)" = "1" ]; do sleep 2; done
sleep 5
[ -f "$MODDIR/disable" ] && exit 0
# Clarity App 的「开机自启」关掉时会创建这个文件
[ -f /data/adb/honk/no_autostart ] && exit 0
"$MODDIR/scripts/honk.sh" start
