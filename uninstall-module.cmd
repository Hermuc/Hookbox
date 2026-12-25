@echo off
setlocal
chcp 65001 >nul

rem Hookbox 手机模块（极赏星球 + 惠生活798 去广告）卸载脚本（清干净）
rem 清理：1) 禁用并从作用域移除  2) 卸载 APK（含应用数据/状态文件）  3) 删 service.d 定时脚本 + 日志  4) 清状态缓存

set "PKG=com.hookbox.xposed"
set "ALIPAY=com.eg.android.AlipayGphone"
set "CLOUDORA=com.cloudora.android"

echo === Hookbox 手机模块 uninstaller ===

echo [1/4] disable module + remove scope...
adb shell "su 0 /data/adb/lspd/cli modules disable %PKG%" 2>nul
adb shell "su 0 /data/adb/lspd/cli scope rm %PKG% %ALIPAY%/0" 2>nul
adb shell "su 0 /data/adb/lspd/cli scope rm %PKG% %CLOUDORA%/0" 2>nul

echo [2/4] uninstall APK...
adb uninstall %PKG%

echo [3/4] remove daily script + logs...
adb shell "su 0 rm -f /data/adb/service.d/jishang-daily.sh /data/local/tmp/jishang-daily.log /data/local/tmp/jishang-daily.lock"

echo [4/4] remove state cache (Alipay files/jishang)...
adb shell "su 0 rm -rf /data/data/%ALIPAY%/files/jishang"

echo.
echo 完成。模块、定时脚本、状态缓存已清理。
echo 说明：支付宝/惠生活798 本身不动；如不需要，可自行恢复其通知权限。
endlocal
