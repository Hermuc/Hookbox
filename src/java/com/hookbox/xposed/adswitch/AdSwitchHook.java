package com.hookbox.xposed.adswitch;

import java.lang.reflect.Method;
import java.util.concurrent.atomic.AtomicBoolean;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

/**
 * 永久关闭「惠生活798」的个性化信息展示开关。
 *
 * <p>逆向结论（目标 3.1.11，包名 com.cloudora.android）：
 * <ul>
 *   <li>{@code AdManager.shouldRecommend()} 是唯一判定入口，原实现为
 *       {@code 距上次关闭超过14天 || n0.H()}。</li>
 *   <li>全部广告位（开屏/信息流/横幅/插屏/激励视频/门锁）都经过
 *       {@code AdManager.isShowAd(list, mask)}，其返回值直接依赖 shouldRecommend()。</li>
 *   <li>{@code AdManager.checkAdConfig()} 会在启动时把超期状态改回 true，
 *       这就是「两周后自己变回开启」的机制。</li>
 * </ul>
 *
 * <p>四层防护，任一层失效其余层仍能生效：
 * <ol>
 *   <li>shouldRecommend() 恒 false —— 核心，覆盖全部广告位</li>
 *   <li>checkAdConfig() 置空 —— 阻断 14 天自动恢复</li>
 *   <li>n0.i0(boolean) 强制 false —— 落盘状态保持一致</li>
 *   <li>RecommendSettingActivity.K(boolean) 强制 false —— 界面保持一致</li>
 * </ol>
 *
 * <p>只固定开关本身的判定与显示，不注入、不修改任何广告 SDK 的类与方法。
 */
public final class AdSwitchHook {

    private static final String TAG = "AdSwitchHook";

    private static final String TARGET_PACKAGE = "com.cloudora.android";

    /** 逆向时确认的版本号，用于日志提示；不匹配时仍尝试 hook。 */
    private static final int KNOWN_VERSION_CODE = 31011;

    /** 判定入口。 */
    private static final String CLASS_AD_MANAGER = "com.ilife.lib.common.ad.AdManager";

    /** 开关状态与时间戳的持有者（混淆名）。 */
    private static final String CLASS_PREFS = "com.ilife.lib.common.util.n0";

    /** 推荐设置页，负责把开关状态画到界面上。 */
    private static final String CLASS_SETTING_ACTIVITY =
            "com.ilife.module.me.view.activity.setting.RecommendSettingActivity";

    private AdSwitchHook() {}

    /** 防止同一 ClassLoader 被重复安装（某些框架会多次回调）。 */
    private static final AtomicBoolean INSTALLED = new AtomicBoolean(false);

    /** 由统一入口按 packageName 路由调用；仅处理惠生活798。 */
    public static void install(XC_LoadPackage.LoadPackageParam lpparam) {
        if (lpparam == null || !TARGET_PACKAGE.equals(lpparam.packageName)) {
            return;
        }
        if (!INSTALLED.compareAndSet(false, true)) {
            return;
        }

        // 主进程才打详细日志，子进程（pushservice 等）静默安装，避免刷屏。
        boolean mainProcess = lpparam.processName == null
                || TARGET_PACKAGE.equals(lpparam.processName);

        if (mainProcess) {
            log("命中目标应用，开始安装 hook（进程: " + lpparam.processName + "）");
            warnIfVersionMismatch(lpparam);
        }

        int ok = 0;
        ok += hookShouldRecommend(lpparam.classLoader, mainProcess) ? 1 : 0;
        ok += hookCheckAdConfig(lpparam.classLoader, mainProcess) ? 1 : 0;
        ok += hookPreferenceWrite(lpparam.classLoader, mainProcess) ? 1 : 0;
        ok += hookSwitchRender(lpparam.classLoader, mainProcess) ? 1 : 0;

        if (ok == 0) {
            // 全部失败说明类还没就绪或结构已变。重置标记，允许后续回调重试。
            INSTALLED.set(false);
            XposedBridge.log("[" + TAG + "] 严重: 全部 hook 均失败，模块对当前版本无效");
        } else if (mainProcess) {
            log("安装完成，成功 " + ok + "/4 层");
        }
    }

    /** 版本不一致时提示，但仍继续尝试（混淆名通常跨小版本稳定）。 */
    private static void warnIfVersionMismatch(XC_LoadPackage.LoadPackageParam lpparam) {
        try {
            Class<?> at = Class.forName("android.app.ActivityThread");
            Object app = XposedHelpers.callStaticMethod(at, "currentApplication");
            if (app == null) {
                return;
            }
            Object pm = XposedHelpers.callMethod(app, "getPackageManager");
            Object info = XposedHelpers.callMethod(pm, "getPackageInfo",
                    TARGET_PACKAGE, 0);
            long vc = XposedHelpers.getLongField(info, "longVersionCode");
            if (vc != KNOWN_VERSION_CODE) {
                XposedBridge.log("[" + TAG + "] 提示: 应用版本 " + vc
                        + " 与逆向基准 " + KNOWN_VERSION_CODE + " 不同，若失效请重新核对混淆名");
            }
        } catch (Throwable ignored) {
            // 版本探测失败不影响功能，静默跳过。
        }
    }

    /**
     * 核心：shouldRecommend() 恒为 false。
     *
     * <p>返回 false 等价于「用户刚刚关闭了开关」，所有 isShowAd() 都会得到 false。
     */
    private static boolean hookShouldRecommend(ClassLoader cl, boolean verbose) {
        try {
            Method m = findNoArgMethod(CLASS_AD_MANAGER, cl, "shouldRecommend", boolean.class);
            XposedBridge.hookMethod(m, new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    param.setResult(Boolean.FALSE);
                }
            });
            if (verbose) log("hook 成功: AdManager.shouldRecommend() -> false");
            return true;
        } catch (Throwable t) {
            XposedBridge.log("[" + TAG + "] hook shouldRecommend 失败: " + t);
            return false;
        }
    }

    /**
     * checkAdConfig() 是「14 天后自动恢复」的执行者：把开关改回 true 并清零时间戳。
     * 置空以阻断周期性的状态篡改。
     */
    private static boolean hookCheckAdConfig(ClassLoader cl, boolean verbose) {
        try {
            Method m = findNoArgMethod(CLASS_AD_MANAGER, cl, "checkAdConfig", void.class);
            XposedBridge.hookMethod(m, new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    param.setResult(null);
                }
            });
            if (verbose) log("hook 成功: AdManager.checkAdConfig() -> no-op");
            return true;
        } catch (Throwable t) {
            XposedBridge.log("[" + TAG + "] hook checkAdConfig 失败（不影响主功能）: " + t);
            return false;
        }
    }

    /**
     * 让落盘状态也保持「关闭」。
     *
     * <p>设置页点击时会调用 {@code i0(!shouldRecommend())}，若不拦截就会把 true 写进
     * SharedPreferences，导致模块停用后开关是开启的。这里强制写入 false，
     * 与界面、判定结果三者保持一致。
     *
     * <p>注意：只拦 i0（开关），不拦 j0（时间戳）。时间戳保持应用写入的真实时间，
     * 这样即使 shouldRecommend() 的 hook 失效，天数判定也不会立刻放行广告。
     */
    private static boolean hookPreferenceWrite(ClassLoader cl, boolean verbose) {
        try {
            Class<?> cls = XposedHelpers.findClass(CLASS_PREFS, cl);
            XposedHelpers.findAndHookMethod(cls, "i0", boolean.class, new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    param.args[0] = Boolean.FALSE;
                }
            });
            if (verbose) log("hook 成功: n0.i0(boolean) -> false");
            return true;
        } catch (Throwable t) {
            XposedBridge.log("[" + TAG + "] hook n0.i0 失败（不影响去广告）: " + t);
            return false;
        }
    }

    /**
     * 设置页用 {@code K(boolean)} 把开关画成开/关两种背景。
     *
     * <p>入参来自 {@code !shouldRecommend()}，用户点击时会传 true 而显示为「开启」。
     * 这里固定传 false，让界面与判定结果、落盘状态保持一致。
     */
    private static boolean hookSwitchRender(ClassLoader cl, boolean verbose) {
        try {
            Class<?> cls = XposedHelpers.findClass(CLASS_SETTING_ACTIVITY, cl);
            XposedHelpers.findAndHookMethod(cls, "K", boolean.class, new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    param.args[0] = Boolean.FALSE;
                }
            });
            if (verbose) log("hook 成功: RecommendSettingActivity.K(boolean) -> false");
            return true;
        } catch (Throwable t) {
            XposedBridge.log("[" + TAG + "] hook 开关渲染失败（不影响去广告）: " + t);
            return false;
        }
    }

    /**
     * 按「无参数 + 指定返回类型」精确查找方法，避免同名重载误伤。
     *
     * <p>不用 {@code findMethodExact(cls, name)}：该方法在存在重载时会抛异常，
     * 而这里明确要求零参数且返回类型匹配。
     */
    private static Method findNoArgMethod(String className, ClassLoader cl,
                                          String methodName, Class<?> returnType)
            throws NoSuchMethodException {
        Class<?> cls = XposedHelpers.findClass(className, cl);
        for (Method m : cls.getDeclaredMethods()) {
            if (m.getName().equals(methodName)
                    && m.getParameterCount() == 0
                    && m.getReturnType() == returnType) {
                m.setAccessible(true);
                return m;
            }
        }
        throw new NoSuchMethodException(className + "." + methodName
                + "() 返回 " + returnType.getSimpleName() + " 未找到");
    }

    private static void log(String msg) {
        XposedBridge.log("[" + TAG + "] " + msg);
    }
}
