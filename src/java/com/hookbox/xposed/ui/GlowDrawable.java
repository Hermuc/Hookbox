package com.hookbox.xposed.ui;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;

/** 柔光：径向渐变可向下偏移（参考图蓝圆是偏下的淡蓝柔光，不是粗亮环）。 */
final class GlowDrawable extends Drawable {
    private final int[] colors;
    private final float[] stops;
    private final float offsetY;
    private final float radiusScale;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);

    GlowDrawable(int[] colors, float[] stops, float offsetY, float radiusScale) {
        this.colors = colors;
        this.stops = stops;
        this.offsetY = offsetY;
        this.radiusScale = radiusScale;
    }

    @Override
    public void draw(Canvas c) {
        Rect b = getBounds();
        if (b.isEmpty()) return;
        float cx = b.exactCenterX();
        float cy = b.exactCenterY() + offsetY;
        float rad = Math.max(b.width(), b.height()) / 2f * radiusScale;
        p.setShader(new RadialGradient(cx, cy, rad, colors, stops, Shader.TileMode.CLAMP));
        c.drawCircle(cx, cy, rad, p);
    }

    @Override public void setAlpha(int alpha) { p.setAlpha(alpha); }

    @Override public void setColorFilter(ColorFilter cf) { p.setColorFilter(cf); }

    @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
}
