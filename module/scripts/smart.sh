#!/system/bin/sh
# smart.sh — 按 Wi-Fi 自动启停 honk（移植自 Clarity）
#   smart.sh daemon | ensure | kill | status | ssid list|add [name]|remove <name>
# 设置（settings.conf）:
#   SMART=1                     开启
#   SMART_MODE=stop_on_match    stop_on_match=连上列表里的 Wi-Fi 时停止 | start_on_match=只在列表里的 Wi-Fi 启动
#   SMART_ON_CELLULAR=start     移动数据时 start | stop | keep
# 手动启停后保持到下次网络变化；读不到网络状态时不动作。
MODDIR=/data/adb/modules/honk_tun
HONK_DIR=/data/adb/honk
RUN=$HONK_DIR/run
HONK="$MODDIR/scripts/honk.sh"
LIST=$HONK_DIR/ssid.list
STATE=$RUN/smart.state
PIDF=$RUN/smart.pid
PAUSED=$RUN/smart.paused
LOG=$RUN/honk.log
mkdir -p "$RUN"
[ -f "$LIST" ] || : > "$LIST"

conf() { sed -n "s/^[[:space:]]*$1=//p" "$HONK_DIR/settings.conf" 2>/dev/null | tail -n1 | tr -d '"'"'"' \r'; }
log() { echo "[$(date '+%m-%d %H:%M:%S')] smart: $*" >> "$LOG"; }

# ---- SSID ----
# \xNN 转义 -> UTF-8（只喂 printf 八进制转义，toybox/mksh 都支持）
unescape() {
  case "$1" in *'\'*) ;; *) printf '%s' "$1"; return ;; esac
  fmt=$(printf '%s' "$1" | awk 'BEGIN{h="0123456789abcdef"} {
    s=$0; o=""; n=length(s); i=1
    while (i<=n) {
      c=substr(s,i,1)
      if (c=="%") { o=o "%%"; i++; continue }
      if (c=="\\") {
        d=substr(s,i+1,1); hx=tolower(substr(s,i+2,2))
        if ((d=="x"||d=="X") && hx ~ /^[0-9a-f][0-9a-f]$/) {
          o=o sprintf("\\%03o",(index(h,substr(hx,1,1))-1)*16+index(h,substr(hx,2,1))-1); i+=4; continue
        }
        if (d=="\\") { o=o "\\134"; i+=2; continue }
        if (d=="\"") { o=o "\\042"; i+=2; continue }
        o=o "\\134"; i++; continue
      }
      o=o c; i++
    }
    printf "%s", o }' 2>/dev/null)
  if [ -n "$fmt" ]; then printf "$fmt" 2>/dev/null; else printf '%s' "$1"; fi
}

valid() { case "$1" in ''|'<unknown ssid>'|'unknown ssid'|'<none>'|null|0x) return 1 ;; esac; return 0; }
wifi_if() { i=$(ip -o link show 2>/dev/null | sed -nE 's/^[0-9]+:[[:space:]]+(wlan[0-9]+)[:@].*/\1/p' | head -n1); echo "${i:-wlan0}"; }

# rc 0 + text: 已连这个 SSID；rc 0 空: 确定没连 Wi-Fi；rc 1: 这个方法读不出
via_iw() {
  command -v iw >/dev/null 2>&1 || return 1
  o=$(iw dev "$(wifi_if)" link 2>/dev/null) || return 1
  case "$o" in
    *"Not connected"*) return 0 ;;
    *"SSID:"*) s=$(printf '%s\n' "$o" | sed -n 's/^[[:space:]]*SSID:[[:space:]]*//p' | head -n1); valid "$s" && printf '%s' "$s"; return 0 ;;
  esac
  return 1
}
via_cmd() {
  o=$(cmd wifi status 2>/dev/null) || return 1
  s=$(printf '%s\n' "$o" | sed -nE 's/^Wifi is connected to "(.*)"[[:space:]]*$/\1/p' | head -n1)
  valid "$s" || s=$(printf '%s\n' "$o" | sed -nE 's/^WifiInfo: SSID: "([^"]*)".*/\1/p' | head -n1)
  if valid "$s"; then printf '%s' "$s"; return 0; fi
  case "$o" in *"Wifi is disabled"*|*"Wifi is enabled"*|*"not connected"*) return 0 ;; esac
  return 1
}
via_dumpsys() {
  l=$(dumpsys wifi 2>/dev/null | grep -m1 -E 'mWifiInfo[[:space:]]+SSID:')
  [ -n "$l" ] || return 1
  case "$l" in *"Supplicant state:"*) case "$l" in *"Supplicant state: COMPLETED"*) ;; *) return 0 ;; esac ;; esac
  s=$(printf '%s' "$l" | sed -nE 's/.*SSID:[[:space:]]*"([^"]*)".*/\1/p')
  [ -z "$s" ] && s=$(printf '%s' "$l" | sed -nE 's/.*SSID:[[:space:]]*([^,]*),.*/\1/p')
  valid "$s" && printf '%s' "$s"
  return 0
}
get_ssid() {
  for m in iw cmd dumpsys; do
    if r=$(via_$m); then [ -n "$r" ] && unescape "$r"; return 0; fi
  done
  return 1
}

# Android 默认网络规则里写着当前用的网卡
default_if() { ip rule show 2>/dev/null | sed -nE 's/.*from all fwmark 0x0\/0xffff iif lo lookup ([^ ]+).*/\1/p' | head -n1; }
if_class() {
  case "$1" in
    wlan[0-9]*) echo wifi ;;
    rmnet*|ccmni*|seth*|pdp*|v4-rmnet*|r_rmnet*) echo cellular ;;
    "") echo none ;;
    *) echo other ;;
  esac
}

# 设置 SSID / NET（wifi | cellular | none | unknown）
detect() {
  if ! SSID=$(get_ssid); then SSID=""; NET=unknown; return; fi
  if [ -n "$SSID" ]; then NET=wifi; return; fi
  NET=$(if_class "$(default_if)")
  [ "$NET" = wifi ] && NET=unknown   # 系统说在用 Wi-Fi 但读不到 SSID：不动作
  [ "$NET" = other ] && NET=none
}

in_list() {
  while IFS= read -r p || [ -n "$p" ]; do
    p=$(printf '%s' "$p" | tr -d '\r'); [ -z "$p" ] && continue
    case "$p" in
      '*') return 0 ;;
      *'*') case "$1" in "${p%\*}"*) return 0 ;; esac ;;
      '*'*) case "$1" in *"${p#\*}") return 0 ;; esac ;;
      *) [ "$1" = "$p" ] && return 0 ;;
    esac
  done < "$LIST"
  return 1
}

decide() { # -> start | stop | keep
  case "$NET" in
    unknown|none) echo keep; return ;;
    cellular) c=$(conf SMART_ON_CELLULAR); echo "${c:-start}"; return ;;
  esac
  mode=$(conf SMART_MODE); mode=${mode:-stop_on_match}
  if in_list "$SSID"; then [ "$mode" = stop_on_match ] && echo stop || echo start
  else [ "$mode" = stop_on_match ] && echo start || echo stop; fi
}

running() { "$HONK" status >/dev/null 2>&1; }

act() { # DECISION
  case "$1" in
    start)
      if running; then rm -f "$PAUSED"; return; fi
      [ -f "$MODDIR/disable" ] && return
      log "net=$NET ssid='$SSID' -> start"
      rm -f "$PAUSED"; "$HONK" start >/dev/null 2>&1
      ;;
    stop)
      touch "$PAUSED"
      running || return
      log "net=$NET ssid='$SSID' -> stop"
      "$HONK" stop >/dev/null 2>&1
      ;;
  esac
}

write_state() { printf 'ssid=%s\nnet=%s\ndecision=%s\nat=%s\n' "$SSID" "$NET" "$1" "$(date '+%H:%M:%S')" > "$STATE"; }

daemon_pid() {
  p=$(cat "$PIDF" 2>/dev/null)
  [ -n "$p" ] && [ -d "/proc/$p" ] && tr '\0' ' ' < "/proc/$p/cmdline" 2>/dev/null | grep -q 'smart.sh daemon' && echo "$p"
}

daemon() {
  [ -n "$(daemon_pid)" ] && exit 0
  echo $$ > "$PIDF"
  trap 'rm -f "$PIDF"; exit 0' INT TERM
  log "daemon start (mode=$(conf SMART_MODE))"
  pending=""; since=0; last=""; tick=0; burst=0; lastfp=x
  while [ "$(conf SMART)" = 1 ]; do
    [ "$(cat "$PIDF" 2>/dev/null)" = $$ ] || exit 0
    # 便宜的每秒检查：默认网卡 + 地址变化时连查几次，平时每 10 秒查一次
    fp="$(default_if) $(ip -o addr show 2>/dev/null | grep -E '^[0-9]+:[[:space:]]+(wlan[0-9]|rmnet|ccmni|seth|pdp|v4-rmnet|r_rmnet)' | awk '{print $2,$4}' | tr '\n' ' ')"
    tick=$((tick + 1))
    [ "$fp" != "$lastfp" ] && { lastfp=$fp; burst=4; }
    if [ $burst -gt 0 ] || [ $tick -ge 10 ] || [ -z "$pending" ]; then
      [ $burst -gt 0 ] && burst=$((burst - 1)); tick=0
      detect
    fi
    dec=$(decide); key="$NET|$SSID|$dec"; now=$(date +%s)
    if [ "$key" != "$pending" ]; then pending=$key; since=$now
    elif [ $((now - since)) -ge 3 ] && [ "$key" != "$last" ]; then
      # 只在网络变化时动作：手动启停一直保持到下次变化
      last=$key; act "$dec"; write_state "$dec"
    fi
    sleep 1
  done
  log "disabled, daemon exit"
  rm -f "$PIDF"
}

case "$1" in
  daemon) daemon ;;
  ensure)
    [ "$(conf SMART)" = 1 ] || exit 0
    [ -n "$(daemon_pid)" ] && exit 0
    setsid nohup sh "$0" daemon >/dev/null 2>&1 < /dev/null &
    ;;
  kill)
    p=$(daemon_pid); [ -n "$p" ] && kill "$p" 2>/dev/null
    rm -f "$PIDF"
    # 关掉自动启停时，解除它造成的暂停
    if [ -f "$PAUSED" ]; then rm -f "$PAUSED"; running || "$HONK" start >/dev/null 2>&1; fi
    rm -f "$STATE"
    ;;
  status)
    detect
    echo "ssid=$SSID"
    echo "net=$NET"
    echo "would=$(decide)"
    echo "daemon=$([ -n "$(daemon_pid)" ] && echo 1 || echo 0)"
    ;;
  ssid)
    case "$2" in
      list) cat "$LIST" ;;
      add)
        n="$3"; [ -z "$n" ] && n=$(get_ssid)
        [ -z "$n" ] && { echo "未连接 Wi-Fi"; exit 1; }
        grep -qxF -- "$n" "$LIST" || printf '%s\n' "$n" >> "$LIST"
        echo "$n"
        ;;
      remove) grep -vxF -- "$3" "$LIST" > "$LIST.tmp"; mv -f "$LIST.tmp" "$LIST" ;;
    esac
    ;;
  *) echo "usage: smart.sh daemon|ensure|kill|status|ssid list|add [name]|remove <name>"; exit 2 ;;
esac
