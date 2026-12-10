#!/system/bin/sh
# Magisk / KernelSU 模块「操作」按钮：一键开关
MODDIR=${0%/*}
if "$MODDIR/scripts/honk.sh" status >/dev/null 2>&1; then
  "$MODDIR/scripts/honk.sh" stop && echo "honk 已停止"
else
  "$MODDIR/scripts/honk.sh" start && echo "honk 已启动  面板: http://127.0.0.1:9090"
fi
