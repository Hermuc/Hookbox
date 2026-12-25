package com.hookbox.xposed;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

import com.hookbox.xposed.adswitch.AdSwitchHook;
import com.hookbox.xposed.jishang.JishangHook;

/**
 * 统一入口：按目标应用包名把 hook 分发到对应实现。
 *
 * <ul>
 *   <li>{@code com.eg.android.AlipayGphone}（支付宝主进程）→ {@link JishangHook}（极赏星球自动兑换）</li>
 *   <li>{@code com.cloudora.android}（惠生活798）→ {@link AdSwitchHook}（永久关闭个性化信息展示开关）</li>
 * </ul>
 *
 * <p>各 hook 自己判断 packageName/processName，本入口只做一次分发，不做业务逻辑。
 */
public final class HookEntry implements IXposedHookLoadPackage {

    @Override
    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam lpparam) {
        if (lpparam == null || lpparam.packageName == null) return;
        switch (lpparam.packageName) {
            case "com.eg.android.AlipayGphone":
                JishangHook.install(lpparam);
                break;
            case "com.cloudora.android":
                AdSwitchHook.install(lpparam);
                break;
            default:
                break;
        }
    }
}
