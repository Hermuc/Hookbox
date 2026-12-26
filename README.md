# Hookbox（LSPosed 模块）

一个 LSPosed/Vector 模块，含两个独立 hook：

| hook | 目标应用 | 作用 |
|---|---|---|
| `jishang.JishangHook` | 支付宝 `com.eg.android.AlipayGphone`（主进程） | 极赏星球每日自动兑换：抓会话头 → 调 App 自身 SecurityGuard 签名 → POST mgw → 通知 |
| `adswitch.AdSwitchHook` | 惠生活798 `com.cloudora.android` | 永久关闭「设置 → 推荐管理 → 个性化信息展示」开关，去广告 |

统一入口 `com.hookbox.xposed.HookEntry` 按目标包名分发到对应 hook。

## 快速开始

**前置条件**：手机已 root（KernelSU/Magisk），且已安装 LSPosed（或兼容的 Xposed 框架，本项目用 Vector）。

1. 构建 APK：`bash tools/build.sh`（产物 `build/hook-module.apk`，手工 aapt2/d8/apksigner，不依赖 Gradle）
2. 安装到手机：`adb install -r build/hook-module.apk`
3. 打开 LSPosed → 模块 → 勾选「Hookbox」
4. 在「作用域」中勾选 `支付宝`（`com.eg.android.AlipayGphone`）和 `惠生活798`（`com.cloudora.android`）
5. 强制停止两个应用，重新打开

生效后：
- 惠生活798「设置 → 推荐管理 → 个性化信息展示」恒定显示为关闭，且不会再自行恢复；
- 支付宝启动后，极赏星球当日未处理的兑换码会自动兑换并通知（极赏星球另需 KernelSU 定时脚本 `/data/adb/service.d/jishang-daily.sh`，见下）。

## GUI（Hookbox 仪表盘）

装好模块后桌面出现图标「Hookbox」（`ui.DashboardActivity`，纯代码绘制、无 res/XML），浅色极简 + 极光背景 + 玻璃质感风格：

- **视觉**：极光渐变背景（仅顶部/左侧淡光，页面下方无荧光）；半透明玻璃卡片（白色高光渐变边 + 冷色投影）；**状态卡蓝圆播放按钮为纯蓝 `#2B8FFE`、无描边，下方带很淡的淡蓝柔光（按参考图像素校准）**；状态卡左灰斑为模糊 blob；波浪进度条加密加粗并带蓝光，轨道右端带蓝点。
- **液态玻璃底栏**：移植并改编自开源库 [GJR787878/GlassButtons](https://github.com/GJR787878/GlassButtons)（Apache-2.0）的 `:glassbutton` 纯 Java `GlassLiquidNavBar`（位于 `ui/liquid/`，附 `LICENSE-APACHE`）：滑动选中胶囊、拖动指示器带橡皮筋与吸附、图标/文字颜色过渡、选中放大；API 31+ 采样背后内容做真模糊 + 提饱和，API 33+ 再叠 AGSL 折射，低版本渐变玻璃兜底；已做浅色主题适配并移除原库的顶部反光/内阴影/侧壁/发光等拟物元素（无投影），选中项为淡蓝胶囊。

- **仪表盘**：状态（未运行 / 待命 / 今日已完成）、今日成功 `N / 总数`、蓝色圆形按钮立即兑换、作用域/会话、兑换统计两列灰块、配置卡（波浪进度条 + 成功率）、定时卡；
- **兑换码**：17 个码的当前状态（成功 / 今日已领 / 无效码 / 未通过 …）与失败说明；
- **日志**：最近一次通知内容 + 数据通道说明；
- **工具**：立即兑换 / 刷新状态 / 打开支付宝 + 模块信息。

数据通道：GUI 发有序广播 `com.hookbox.xposed.CMD`（`setPackage("com.eg.android.AlipayGphone")`）：

| `cmd` extra | 结果（`getResultCode()/getResultData()`） |
|---|---|
| `query`（默认） | `RESULT_OK` + 当日状态 JSON（`day/total/success/already/blocked/invalid/busy/empty/unknown/pending/running/ready/lastNotify/codes[]`），不含任何会话头原文 |
| `redeem` | `RESULT_OK` + `{"ok":true}`（后台线程触发一次兑换）；若已在跑则 `RESULT_CANCELED` + `{"ok":false,"busy":true}` |

支付宝未运行或模块未注入时广播无接收者，GUI 显示「未运行」。免 root、免文件共享。

## 目录结构

```
src/AndroidManifest.xml
src/assets/xposed_init                                  # 指向 com.hookbox.xposed.HookEntry
src/java/com/hookbox/xposed/HookEntry.java              # 统一入口（按 packageName 路由）
src/java/com/hookbox/xposed/jishang/JishangHook.java    # 极赏星球自动兑换 + 广播命令通道
src/java/com/hookbox/xposed/adswitch/AdSwitchHook.java  # 惠生活798 去广告
src/java/com/hookbox/xposed/ui/DashboardActivity.java   # 桌面图标「Hookbox」仪表盘 GUI
src/java/com/hookbox/xposed/ui/GlassDrawable.java        # 玻璃面板背景（渐变填充/高光边）
src/java/com/hookbox/xposed/ui/GlowDrawable.java         # 径向光晕（蓝圆柔光）
src/java/com/hookbox/xposed/ui/BlobDrawable.java         # 模糊灰斑
src/java/com/hookbox/xposed/ui/AuroraBackgroundView.java # 极光背景（顶部/左侧）
src/java/com/hookbox/xposed/ui/liquid/                    # 液态玻璃底栏（GlassLiquidNavBar 等，Apache-2.0）
tools/build.sh                                          # 手工构建脚本
tools/jishang-daily.sh                                  # 极赏星球定时拉起（KernelSU service.d）
libs/xposed-api-82.jar
jishang.keystore                                        # 签名密钥
```

## 极赏星球（jishang）说明

- 目标：支付宝 `com.eg.android.AlipayGphone` 主进程。
- 流程：hook `HttpUrlRequest.addHeader/getHeaders` 抓 `authorization`/`x-bs-apt`/`miniwua`/`cookie`；`Application.onCreate` 后 6s 跑当日兑换（只跑今天还没处理完的码）；调 App 自身 `SecurityGuardManager.getSecureSignatureComp().signRequest` 签名；POST `mgw.alipay.com/mgw.htm`；逐个码分类（SUCCESS / ALREADY_TODAY / BLOCKED / INVALID_CODE …）并写入 `files/jishang/<day>.txt`；结束发通知。
- 冷启动由 `service.d/jishang-daily.sh` 两步拉起：先 `am start -n AlipayLogin`（抓 x-bs-apt 等）→ sleep 8 → deeplink 进极赏星球（抓 cookie），四头齐后模块才跑兑换。
- `x-bs-apt` 是稳定值（sha fa3bb77a），抓到即落盘作冷启动兜底。

## 惠生活798 去广告（adswitch）说明

- 只修改开关本身的判定逻辑，**不注入、不修改任何广告 SDK**；
- 四层防护，任一层失效其余层仍能生效：
  1. `AdManager.shouldRecommend()` 恒 false —— 核心，覆盖全部广告位
  2. `AdManager.checkAdConfig()` 置空 —— 阻断 14 天自动恢复
  3. `n0.i0(boolean)` 强制 false —— 落盘状态保持一致
  4. `RecommendSettingActivity.K(boolean)` 强制 false —— 界面保持一致
- 卸载模块或关闭作用域即可完全恢复原版行为；
- 仅对 `com.cloudora.android` 生效，不影响其他应用。

### 逆向结论

目标：`com.cloudora.android` 3.1.11（versionCode 31011）

#### 判定入口

```java
// com.ilife.lib.common.ad.AdManager
public final boolean shouldRecommend() {
    return TimeUnit.MILLISECONDS.toDays(System.currentTimeMillis() - n0.x()) > 14
        || n0.H();
}
```

`n0.x()` 读 `recommendationEnabledTimestamp`，`n0.H()` 读 `isRecommendationEnabled`。
两者都存在 `PreferenceManager.getDefaultSharedPreferences()`，即
`/data/data/com.cloudora.android/shared_prefs/com.cloudora.android_preferences.xml`。

#### 所有广告位都经过同一入口

开屏、信息流、横幅、插屏、激励视频、门锁广告等全部调用
`AdManager.isShowAd(list, mask)`，其返回值为：

```java
return z10 && shouldRecommend() && (n0.g() > 1);
```

因此把 `shouldRecommend()` 固定为 `false` 即可覆盖全部广告位。

#### 14 天自动恢复的执行者

```java
// AdManager.checkAdConfig()，在 SplashActivity 与 NfcActivity 中调用
if (isExceedingTime()) {
    n0.i0(true);   // isRecommendationEnabled = true
    n0.j0(0L);     // recommendationEnabledTimestamp = 0
}
```

## 许可

MIT
