#!/system/bin/sh
# 极赏星球每日自动兑换 - 定时拉起器（KernelSU / Magisk 开机脚本）
#
# 作用：每天 00:00（本地时间）用 root 身份 `am start` 的 deeplink 直达极赏星球小程序；
# 小程序请求链会带出 session 头（authorization/cookie/miniwua），
# LSPosed 模块（com.jishang.lsposed）的 Application.onCreate hook 自动抓头并跑当天兑换。
#
# 安装位置：/data/adb/service.d/jishang-daily.sh（chmod 755）
# 卸载：`adb shell su 0 rm -f /data/adb/service.d/jishang-daily.sh`
# 调试：`adb shell su 0 sh /data/adb/service.d/jishang-daily.sh --once` 立即跑一次

LOGF=/data/local/tmp/jishang-daily.log
DEEPLINK='alipays://platformapi/startapp?appId=2021005184680168'
LOCK=/data/local/tmp/jishang-daily.lock

log() { echo "$(date '+%Y-%m-%d %H:%M:%S') $*" >> "$LOGF"; }

# 计算距下一个 00:00 的秒数（本地时区）
seconds_to_midnight() {
  H=$(date +%H); M=$(date +%M); S=$(date +%S)
  NOW=$((10#$H * 3600 + 10#$M * 60 + 10#$S))
  echo $((86400 - NOW + 2))
}

run_once() {
  # 两步：先进支付宝首页（请求带 x-bs-apt / authorization / miniwua），
  # 再 deeplink 直达极赏星球小程序（请求带 cookie(ALIPAYJSESSIONID)）。
  # 实测单独 deeplink 冷启动不带 x-bs-apt，单独首页不带 cookie，两步才四头齐。
  log "trigger home"
  am start -n com.eg.android.AlipayGphone/.AlipayLogin >> "$LOGF" 2>&1
  sleep 8
  log "trigger deeplink $DEEPLINK"
  am start -a android.intent.action.VIEW -d "$DEEPLINK" >> "$LOGF" 2>&1
}

case "$1" in
  --once)
    run_once
    exit 0
    ;;
  --delay)
    # --delay <秒>：调试用，N 秒后拉起一次
    sleep "${2:-20}"
    run_once
    exit 0
    ;;
esac

# 开机脚本：排一次当日/次日 00:00，之后每天循环
log "service.d started, waiting for next midnight"
while true; do
  D=$(seconds_to_midnight)
  log "sleep $D s until midnight"
  sleep "$D"
  run_once
  sleep 5
done
