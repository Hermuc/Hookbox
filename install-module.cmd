@echo off
setlocal
chcp 65001 >nul

rem Hookbox 手机模块（极赏星球自动兑换 + 惠生活798 去广告）安装脚本
rem 前提：手机 USB 连接、开 USB 调试、已 root(KernelSU)、已装 Vector/LSPosed 框架
rem 步骤：1) 安装 APK  2) 启用模块 + 配两个作用域  3) 授予通知权限  4) 推 service.d 定时脚本

set "SRC_REPO=D:\Repos\Hookbox"
set "APK=%SRC_REPO%\build\hook-module.apk"
set "DAILY=%SRC_REPO%\tools\jishang-daily.sh"
set "PKG=com.hookbox.xposed"
set "ALIPAY=com.eg.android.AlipayGphone"
set "CLOUDORA=com.cloudora.android"

echo === Hookbox 手机模块 installer ===

if not exist "%APK%" (
  echo [ERROR] APK not found: %APK%
  echo   cd /d %SRC_REPO% ^&^& bash tools/build.sh
  exit /b 1
)

echo [1/5] install APK...
adb install -r "%APK%"
if errorlevel 1 (echo [ERROR] adb install failed & exit /b 1)

echo [2/5] enable module + scope (Alipay + Cloudora)...
adb shell "su 0 /data/adb/lspd/cli modules enable %PKG%"
adb shell "su 0 /data/adb/lspd/cli scope set %PKG% %ALIPAY%/0 %CLOUDORA%/0" 2>nul

echo [3/5] grant notifications...
adb shell "su 0 pm grant %PKG% android.permission.POST_NOTIFICATIONS" 2>nul
adb shell "su 0 pm grant %ALIPAY% android.permission.POST_NOTIFICATIONS" 2>nul

echo [4/5] push daily trigger script to /data/adb/service.d...
adb push "%DAILY%" /data/local/tmp/jishang-daily.sh >nul
adb shell "su 0 cp /data/local/tmp/jishang-daily.sh /data/adb/service.d/jishang-daily.sh && su 0 chmod 755 /data/adb/service.d/jishang-daily.sh && su 0 rm -f /data/local/tmp/jishang-daily.sh"
if errorlevel 1 (echo [ERROR] push daily script failed & exit /b 1)

echo [5/5] verify...
adb shell "su 0 /data/adb/lspd/cli modules ls | grep %PKG%"
adb shell "su 0 /data/adb/lspd/cli scope ls %PKG%"
adb shell "su 0 ls -la /data/adb/service.d/jishang-daily.sh"

echo.
echo 完成。重启手机或重新打开支付宝/惠生活798后模块生效。
echo 调试立即跑一次：adb shell "su 0 sh /data/adb/service.d/jishang-daily.sh --once"
endlocal
