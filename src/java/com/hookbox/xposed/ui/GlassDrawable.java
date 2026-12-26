package com.hookbox.xposed.ui;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;

/** 玻璃面板背景：半透明渐变填充 + 白到冷蓝的渐变描边，圆角轮廓供 elevation 投影。 */
final class GlassDrawable extends Drawable {
    private final float radius;
    private final int[] fill;
    private final int[] stroke;
    private final float strokeW;
    private final Paint fp = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint sp = new Paint(Paint.ANTI_ALIAS_FLAG);

    GlassDrawable(float radius, int[] fill, int[] stroke, float strokeW) {
        this.radius = radius;
        this.fill = fill;
        this.stroke = stroke;
        this.strokeW = strokeW;
    }

    @Override
    public void draw(Canvas canvas) {
        Rect b = getBounds();
        if (b.isEmpty()) return;
        RectF r = new RectF(b);
        float rad = Math.min(radius, Math.min(b.width(), b.height()) / 2f);
        fp.setShader(new LinearGradient(0, b.top, 0, b.bottom, fill, null, Shader.TileMode.CLAMP));
        canvas.drawRoundRect(r, rad, rad, fp);
        if (stroke != null && strokeW > 0 && stroke.length >= 2) {
            sp.setStyle(Paint.Style.STROKE);
            sp.setStrokeWidth(strokeW);
            sp.setShader(new LinearGradient(b.left, b.top, b.right, b.bottom, stroke, null, Shader.TileMode.CLAMP));
            canvas.drawRoundRect(r, rad, rad, sp);
        }
    }

    @Override
    public void getOutline(Outline outline) {
        Rect b = getBounds();
        float rad = Math.min(radius, Math.min(b.width(), b.height()) / 2f);
        outline.setRoundRect(b, rad);
    }

    @Override public void setAlpha(int alpha) { fp.setAlpha(alpha); sp.setAlpha(alpha); }

    @Override public void setColorFilter(ColorFilter cf) { fp.setColorFilter(cf); sp.setColorFilter(cf); }

    @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
}
