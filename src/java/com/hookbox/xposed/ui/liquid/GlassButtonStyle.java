package com.hookbox.xposed.ui.liquid;

import android.graphics.drawable.GradientDrawable;

/**
 * 玻璃拟态样式常量与背景工厂。
 *
 * <p>改编自 GJR787878/GlassButtons（Apache-2.0）的
 * {@code glassbutton/GlassButtonStyle.java}：默认强调色改为 Hookbox 蓝，新增「未选中项
 * 文字/图标颜色」以适配浅色玻璃主题，其余保留原样。</p>
 */
public final class GlassButtonStyle {

    /** 选中态强调色，可通过 {@link #setAccentColor(int)} 全局修改。 */
    private static int sColorAccent = 0xFF1E88F7;

    /** 未选中项文字/图标颜色（浅色玻璃主题默认深灰；深色主题可改回 0xFFFFFFFF）。 */
    private static int sColorUnselected = 0xFF3A3A3C;

    /** 普通文字白色。 */
    public static final int COLOR_WHITE = 0xFFFFFFFF;

    /** 玻璃底：半透明深灰（约 70% 不透明度）。 */
    private static int sColorNavBg = 0xB31C1C1E;

    /** 默认细描边：25% 白。 */
    public static final int COLOR_NAV_BORDER = 0x40FFFFFF;

    /** 选中态淡白底：18% 白（轻量高亮）。 */
    private static int sColorTabSelectedBg = 0x2EFFFFFF;

    private GlassButtonStyle() {
    }

    // ==================== 全局主题配置 ====================

    public static int getAccentColor() { return sColorAccent; }

    public static void setAccentColor(int color) { sColorAccent = color; }

    public static int getUnselectedColor() { return sColorUnselected; }

    public static void setUnselectedColor(int color) { sColorUnselected = color; }

    public static int getNavBgColor() { return sColorNavBg; }

    public static void setNavBgColor(int color) { sColorNavBg = color; }

    public static int getSelectedBgColor() { return sColorTabSelectedBg; }

    public static void setSelectedBgColor(int color) { sColorTabSelectedBg = color; }

    /**
     * 创建玻璃胶囊按钮背景。
     *
     * @param density        屏幕密度（{@code context.getResources().getDisplayMetrics().density}）
     * @param cornerRadiusDp 圆角半径，单位 dp
     * @param selected       是否选中态：选中 = 2dp 纯白描边，否则 1dp 淡白描边
     */
    public static GradientDrawable createGlassBackground(float density, float cornerRadiusDp, boolean selected) {
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(sColorNavBg);
        bg.setCornerRadius(Math.round(cornerRadiusDp * density));
        if (selected) {
            bg.setStroke(Math.round(2 * density), COLOR_WHITE);
        } else {
            bg.setStroke(Math.round(1 * density), COLOR_NAV_BORDER);
        }
        return bg;
    }

    /** 创建选中态淡白高亮背景（导航项等），全圆角。 */
    public static GradientDrawable createSelectedHighlight() {
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(sColorTabSelectedBg);
        bg.setCornerRadius(1000f);
        return bg;
    }
}
