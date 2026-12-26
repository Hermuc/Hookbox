package com.hookbox.xposed.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.view.View;

/** 极光背景：灰白底 + 顶部/左侧极淡的淡紫/淡蓝径向光斑；页面下方不发光（纯灰白）。 */
final class AuroraBackgroundView extends View {
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);

    AuroraBackgroundView(Context c) {
        super(c);
    }

    @Override
    protected void onDraw(Canvas c) {
        float w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0) return;
        c.drawColor(0xFFF3F4F8);
        radial(c, w, h, 0.06f, 0.00f, 0.75f, 0xFFFFFFFF, 0x00FFFFFF);
        radial(c, w, h, 0.95f, 0.08f, 0.55f, 0x55E6E0FF, 0x00E6E0FF);
        radial(c, w, h, 0.10f, 0.42f, 0.55f, 0x66EAF3FF, 0x00EAF3FF);
    }

    private void radial(Canvas c, float w, float h, float fx, float fy, float fr, int inner, int outer) {
        float cx = fx * w, cy = fy * h, r = fr * w;
        p.setShader(new RadialGradient(cx, cy, r, inner, outer, Shader.TileMode.CLAMP));
        c.drawCircle(cx, cy, r, p);
    }
}
