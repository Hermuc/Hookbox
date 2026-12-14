# 惠生活798 去广告（LSPosed 模块）

永久关闭「设置 → 推荐管理 → 个性化信息展示」开关，使惠生活798 不再弹出广告。
原版该开关只有 14 天有效期，到期后自动恢复开启；本模块把判定逻辑固定为「已关闭」。

## 快速开始

**前置条件**：手机已 root，且已安装 LSPosed（或兼容的 Xposed 框架）。

1. 从 [Releases](../../releases) 下载最新的 `app-release.apk`
2. 安装到手机
3. 打开 LSPosed → 模块 → 勾选「惠生活798 去广告」
4. 在「作用域」中勾选 `惠生活798`（`com.cloudora.android`）
5. 强制停止惠生活798，重新打开

生效后「设置 → 推荐管理 → 个性化信息展示」会恒定显示为关闭，且不会再自行恢复。

## 功能特点

- 只修改开关本身的判定逻辑，**不注入、不修改任何广告 SDK**
- 四层防护，任一层失效其余层仍能生效
- 卸载模块或关闭作用域即可完全恢复原版行为
- 仅对 `com.cloudora.android` 生效，不影响其他应用

## 逆向结论

目标：`com.cloudora.android` 3.1.11（versionCode 31011）

### 判定入口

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

### 所有广告位都经过同一入口

开屏、信息流、横幅、插屏、激励视频、门锁广告等全部调用
`AdManager.isShowAd(list, mask)`，其返回值为：

```java
return z10 && shouldRecommend() && (n0.g() > 1);
```

因此把 `shouldRecommend()` 固定为 `false` 即可覆盖全部广告位。

### 14 天自动恢复的执行者

```java
// AdManager.checkAdConfig()，在 SplashActivity 与 NfcActivity 中调用
if (isExceedingTime()) {
    n0.i0(true);   // isRecommendationEnabled = true
    n0.j0(0L);     // recommendationEnabledTimestamp = 0
}
```

## 实现

模块只 hook 应用自身的类，**不触碰任何广告 SDK**。四层防护，任一层失效其余层仍能生效：

| # | Hook | 作用 |
|---|---|---|
| 1 | `AdManager.shouldRecommend()` | 恒返回 `false`，覆盖全部广告位判定（**核心**） |
| 2 | `AdManager.checkAdConfig()` | 置为 no-op，阻断 14 天自动恢复 |
| 3 | `n0.i0(boolean)` | 强制落盘为 `false`，避免模块停用后开关是开启的 |
| 4 | `RecommendSettingActivity.K(boolean)` | 固定渲染为关闭，与判定结果一致 |

### 为什么不再拦截时间戳 `j0(long)`

早期版本把 `n0.j0(long)` 也强制改成 `0`，导致两个问题：点击开关后时间戳被清成 `0`，
且界面显示开启、存储却是关闭，三者互相矛盾。

现在时间戳保持应用写入的真实时间。这样即使第 1 层 hook 因版本变化失效，
「距上次关闭超过 14 天」的判定也不会立刻放行广告，多一层缓冲。

### 容错设计

- **精确查找**：不用 `findMethodExact(cls, name)`（存在重载时会抛异常），改为遍历
  `getDeclaredMethods()` 匹配「零参数 + 指定返回类型」，避免误伤同名方法。
- **分层降级**：四层各自独立 try/catch，单层失败不影响其余层，核心层成功即可去广告。
- **全失败可重试**：四层全部失败时重置安装标记，允许框架后续回调时重试。
- **版本提示**：启动时比对 `versionCode`，与逆向基准（31011）不同则打日志提醒，
  但仍继续尝试 hook——混淆名通常跨小版本稳定。
- **子进程静默**：仅主进程输出详细日志，`pushservice` 等子进程静默安装，避免刷屏。
- **失败可见**：全部 hook 失败时输出「严重」级日志，不会静默失效。

## 构建

```bash
gradle assembleRelease
```

产物：`app/build/outputs/apk/release/app-release.apk`

依赖 Android SDK（compileSdk 36）与 JDK 17+。Xposed API 通过阿里云 Maven 镜像获取。

## 安装

```bash
adb install -r app-release.apk
# 在 LSPosed 中启用模块，作用域勾选 com.cloudora.android
```

也可以用 CLI：

```bash
su -c '/data/adb/lspd/cli modules enable io.github.hsh798.adswitch'
su -c '/data/adb/lspd/cli scope add io.github.hsh798.adswitch com.cloudora.android/0'
```

## 验证方法

1. 把 `recommendationEnabledTimestamp` 改成 15 天前，`isRecommendationEnabled` 设为 `true`（模拟已过期）
2. 停用模块启动应用 → 开关显示蓝色开启，时间戳被清零（原版行为）
3. 启用模块启动应用 → 开关显示灰色关闭，时间戳保持不变

## 限制

- 依赖 `n0` 这类混淆名，应用大版本更新后需重新核对。
- 仅作用于 `com.cloudora.android`，不影响其他应用。
