package com.hookbox.xposed.ui;

import android.graphics.BlurMaskFilter;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;

/** 模糊不规则灰斑（参考状态卡的磨砂 blob）；所在 View 需开软件层才支持 BlurMaskFilter。 */
final class BlobDrawable extends Drawable {
    private final int color;
    private final float blurPx;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);

    BlobDrawable(int color, float blurPx) {
        this.color = color;
        this.blurPx = blurPx;
    }

    @Override
    public void draw(Canvas c) {
        Rect b = getBounds();
        if (b.isEmpty()) return;
        float w = b.width(), h = b.height();
        p.setColor(color);
        p.setMaskFilter(new BlurMaskFilter(blurPx, BlurMaskFilter.Blur.NORMAL));
        Path path = new Path();
        path.addOval(new RectF(w * 0.06f, h * 0.10f, w * 0.84f, h * 0.88f), Path.Direction.CW);
        path.addOval(new RectF(w * 0.16f, h * 0.16f, w * 0.96f, h * 0.94f), Path.Direction.CW);
        path.addOval(new RectF(w * 0.22f, h * 0.04f, w * 0.80f, h * 0.80f), Path.Direction.CW);
        c.drawPath(path, p);
    }

    @Override public void setAlpha(int alpha) { p.setAlpha(alpha); }

    @Override public void setColorFilter(ColorFilter cf) { p.setColorFilter(cf); }

    @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
}
