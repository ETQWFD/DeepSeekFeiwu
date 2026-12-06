package com.shuochen.ui;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.net.Uri;
import android.os.SystemClock;
import android.view.View;

/** 手绘 DeepSeek 小鲸鱼：不依赖网络素材，悬浮窗里也能稳定显示。 */
public class PetView extends View {
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final RectF oval = new RectF();
    private long born = SystemClock.uptimeMillis();
    private long happyUntil = 0L;
    private long eatUntil = 0L;
    private boolean sleeping = false;
    private boolean walking = false;
    private Bitmap customBmp;
    private String customLoadedPath = "";
    private final Runnable ticker = new Runnable() {
        @Override public void run() {
            invalidate();
            postDelayed(this, 50);
        }
    };

    public PetView(Context c) {
        super(c);
        setLayerType(LAYER_TYPE_SOFTWARE, null);
    }

    public void celebrate() { happyUntil = SystemClock.uptimeMillis() + 1400; invalidate(); }
    public void eat() { eatUntil = SystemClock.uptimeMillis() + 1600; invalidate(); }
    public void setSleeping(boolean v) { sleeping = v; invalidate(); }
    public void setWalking(boolean v) { walking = v; invalidate(); }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        removeCallbacks(ticker);
        post(ticker);
    }

    @Override protected void onDetachedFromWindow() {
        removeCallbacks(ticker);
        super.onDetachedFromWindow();
    }

    private float dp(float v) { return v * getResources().getDisplayMetrics().density; }

    @Override protected void onDraw(Canvas c) {
        super.onDraw(c);
        long now = SystemClock.uptimeMillis();
        float t = (now - born) / 1000f;
        float w = getWidth(), h = getHeight();
        // 悬浮窗里没有外力驱动重绘，自己按 20fps 跑轻量呼吸/游动动画；离屏即停，不耗后台电。
        float bob = sleeping ? 0 : (float) Math.sin(t * (walking ? 7.2f : 2.1f))
                * dp(walking ? 3.6f : 2.2f);
        // 打盹时整体下沉、身体压扁一点，视觉上像坐下来而不是站着闭眼。
        float cx = w / 2f, cy = h * (sleeping ? 0.66f : 0.58f) + bob;
        float bodyW = w * 0.66f, bodyH = h * (sleeping ? 0.38f : 0.44f);
        boolean happy = now < happyUntil;
        boolean eating = now < eatUntil;

        String skin = com.shuochen.util.PetStore.appearance(getContext());
        if ("custom".equals(skin) && drawCustom(c, w, h, cx, cy, bodyW, sleeping, happy)) {
            postInvalidateOnAnimation();
            return;
        }
        if ("cat".equals(skin) || "dog".equals(skin) || "robot".equals(skin)) {
            drawFace(c, skin, cx, cy, bodyW, bodyH, sleeping, happy);
            postInvalidateOnAnimation();
            return;
        }
        boolean pink = "whale_pink".equals(skin);
        int tailColor = pink ? 0xFFF06292 : 0xFF2D7FF9;
        int finColor = pink ? 0xFFC2185B : 0xFF1E63D6;
        int[] bodyGrad = pink
                ? new int[]{0xFFFFC1D9, 0xFFFF6FA5, 0xFFD81B60}
                : new int[]{0xFF7CC4FF, 0xFF2F7CF6, 0xFF1557C8};

        // 阴影
        p.setShader(null);
        p.setColor(0x22000000);
        c.drawOval(new RectF(cx - bodyW * 0.42f, cy + bodyH * 0.34f,
                cx + bodyW * 0.42f, cy + bodyH * 0.52f), p);

        // 尾巴
        p.setColor(tailColor);
        path.reset();
        path.moveTo(cx + bodyW * 0.40f, cy - bodyH * 0.02f);
        path.cubicTo(cx + bodyW * 0.62f, cy - bodyH * 0.30f,
                cx + bodyW * 0.80f, cy - bodyH * 0.18f,
                cx + bodyW * 0.62f, cy - bodyH * 0.42f);
        path.cubicTo(cx + bodyW * 0.58f, cy - bodyH * 0.05f,
                cx + bodyW * 0.52f, cy + bodyH * 0.18f,
                cx + bodyW * 0.34f, cy + bodyH * 0.24f);
        path.close();
        c.drawPath(path, p);

        // 身体渐变
        p.setShader(new LinearGradient(cx - bodyW / 2, cy - bodyH / 2, cx + bodyW / 2, cy + bodyH / 2,
                bodyGrad, null, Shader.TileMode.CLAMP));
        oval.set(cx - bodyW / 2, cy - bodyH / 2, cx + bodyW / 2, cy + bodyH / 2);
        c.drawOval(oval, p);
        p.setShader(null);

        // 肚皮
        p.setColor(0xCCEAF6FF);
        oval.set(cx - bodyW * 0.30f, cy + bodyH * 0.02f, cx + bodyW * 0.24f, cy + bodyH * 0.44f);
        c.drawOval(oval, p);

        // 侧鳍
        p.setColor(finColor);
        path.reset();
        path.moveTo(cx - bodyW * 0.10f, cy + bodyH * 0.08f);
        path.quadTo(cx - bodyW * 0.02f, cy + bodyH * 0.40f,
                cx - bodyW * 0.26f, cy + bodyH * 0.26f);
        path.quadTo(cx - bodyW * 0.22f, cy + bodyH * 0.10f,
                cx - bodyW * 0.10f, cy + bodyH * 0.08f);
        c.drawPath(path, p);

        // 眼睛
        float ex = cx + bodyW * 0.16f, ey = cy - bodyH * 0.12f;
        p.setColor(Color.WHITE);
        c.drawCircle(ex, ey, dp(7.5f), p);
        if (sleeping) {
            p.setColor(0xFF15325C);
            p.setStrokeWidth(dp(2.2f));
            p.setStyle(Paint.Style.STROKE);
            c.drawArc(new RectF(ex - dp(5), ey - dp(2), ex + dp(5), ey + dp(4)), 200, 140, false, p);
            p.setStyle(Paint.Style.FILL);
        } else {
            p.setColor(0xFF10233F);
            c.drawCircle(ex + dp(1.4f), ey + dp(0.8f), dp(4.1f), p);
            p.setColor(Color.WHITE);
            c.drawCircle(ex + dp(2.8f), ey - dp(1.2f), dp(1.2f), p);
        }

        // 腮红
        p.setColor(0x66FF8FA3);
        c.drawCircle(cx + bodyW * 0.31f, cy + bodyH * 0.03f, dp(5.2f), p);

        // 嘴
        p.setColor(0xFF0E2C55);
        p.setStrokeWidth(dp(1.8f));
        p.setStyle(Paint.Style.STROKE);
        if (happy || eating) {
            c.drawArc(new RectF(cx + bodyW * 0.18f, cy + bodyH * 0.02f,
                    cx + bodyW * 0.34f, cy + bodyH * 0.20f), 10, 160, false, p);
        } else {
            c.drawLine(cx + bodyW * 0.24f, cy + bodyH * 0.10f,
                    cx + bodyW * 0.29f, cy + bodyH * 0.12f, p);
        }
        p.setStyle(Paint.Style.FILL);

        // 喷水 / 睡眠气泡
        if (sleeping) {
            p.setColor(0x99FFFFFF);
            p.setStyle(Paint.Style.STROKE);
            for (int i = 0; i < 3; i++) {
                float r = dp(4 + i * 3);
                c.drawCircle(cx + bodyW * 0.34f + i * dp(9), cy - bodyH * 0.46f - i * dp(8), r, p);
            }
            p.setStyle(Paint.Style.FILL);
        } else {
            p.setColor(0x99BFE8FF);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(dp(1.6f));
            path.reset();
            path.moveTo(cx - bodyW * 0.16f, cy - bodyH * 0.46f);
            path.quadTo(cx - bodyW * 0.20f, cy - bodyH * 0.70f,
                    cx - bodyW * 0.04f, cy - bodyH * 0.64f);
            c.drawPath(path, p);
            p.setStyle(Paint.Style.FILL);
        }

        if (happy) {
            p.setColor(0xFFFFD45C);
            c.drawCircle(cx - bodyW * 0.34f, cy - bodyH * 0.38f, dp(2.4f), p);
            c.drawCircle(cx + bodyW * 0.36f, cy - bodyH * 0.30f, dp(1.8f), p);
        }

        postInvalidateOnAnimation();
    }

    /** 自定义图片：圆形裁切 + 呼吸浮动；读不到图时回退小鲸鱼，不让悬浮窗空白。 */
    private boolean drawCustom(Canvas c, float w, float h, float cx, float cy,
                               float bodyW, boolean sleeping, boolean happy) {
        String path = com.shuochen.util.PetStore.customImage(getContext());
        if (path == null || path.trim().isEmpty()) return false;
        if (customBmp == null || !path.equals(customLoadedPath)) {
            try {
                Bitmap raw = BitmapFactory.decodeFile(path);
                if (raw == null) return false;
                int side = Math.min(raw.getWidth(), raw.getHeight());
                Bitmap sq = Bitmap.createBitmap(raw, (raw.getWidth() - side) / 2,
                        (raw.getHeight() - side) / 2, side, side);
                customBmp = Bitmap.createScaledBitmap(sq, 256, 256, true);
                if (sq != raw) sq.recycle();
                if (customBmp != sq) raw.recycle();
                customLoadedPath = path;
            } catch (Throwable t) {
                return false;
            }
        }
        float d = w * 0.72f;
        p.setShader(null);
        p.setColor(0x22000000);
        c.drawOval(new RectF(cx - d * 0.42f, cy + d * 0.34f, cx + d * 0.42f, cy + d * 0.52f), p);
        c.save();
        Path clip = new Path();
        clip.addCircle(cx, cy, d / 2f, Path.Direction.CW);
        c.clipPath(clip);
        RectF dst = new RectF(cx - d / 2f, cy - d / 2f, cx + d / 2f, cy + d / 2f);
        c.drawBitmap(customBmp, null, dst, p);
        c.restore();
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(dp(3));
        p.setColor(0xCCFFFFFF);
        c.drawCircle(cx, cy, d / 2f, p);
        p.setStyle(Paint.Style.FILL);
        if (sleeping) drawZZ(c, cx + d * 0.32f, cy - d * 0.42f);
        if (happy) {
            p.setColor(0xFFFFD45C);
            c.drawCircle(cx - d * 0.42f, cy - d * 0.40f, dp(2.4f), p);
            c.drawCircle(cx + d * 0.44f, cy - d * 0.28f, dp(1.8f), p);
        }
        return true;
    }

    /** 猫 / 狗 / 机器人：同一套表情体系，耳朵/天线区分形象。 */
    private void drawFace(Canvas c, String kind, float cx, float cy, float bodyW, float bodyH,
                          boolean sleeping, boolean happy) {
        float r = Math.min(bodyW, bodyH) * 0.52f;
        p.setShader(null);
        p.setColor(0x22000000);
        c.drawOval(new RectF(cx - r * 0.86f, cy + r * 0.82f, cx + r * 0.86f, cy + r * 1.16f), p);

        int main = "cat".equals(kind) ? 0xFFFFB74D : "dog".equals(kind) ? 0xFFB98A5E : 0xFF6FA8FF;
        int dark = "cat".equals(kind) ? 0xFFE08A1E : "dog".equals(kind) ? 0xFF8A5A34 : 0xFF3D6FD1;

        if ("cat".equals(kind)) {
            p.setColor(main);
            path.reset();
            path.moveTo(cx - r * 0.72f, cy - r * 0.55f);
            path.lineTo(cx - r * 0.90f, cy - r * 1.18f);
            path.lineTo(cx - r * 0.22f, cy - r * 0.86f);
            path.close(); c.drawPath(path, p);
            path.reset();
            path.moveTo(cx + r * 0.72f, cy - r * 0.55f);
            path.lineTo(cx + r * 0.90f, cy - r * 1.18f);
            path.lineTo(cx + r * 0.22f, cy - r * 0.86f);
            path.close(); c.drawPath(path, p);
        } else if ("dog".equals(kind)) {
            p.setColor(dark);
            oval.set(cx - r * 1.02f, cy - r * 0.62f, cx - r * 0.44f, cy + r * 0.55f);
            c.drawOval(oval, p);
            oval.set(cx + r * 0.44f, cy - r * 0.62f, cx + r * 1.02f, cy + r * 0.55f);
            c.drawOval(oval, p);
        } else {
            p.setColor(dark);
            p.setStrokeWidth(dp(3));
            p.setStyle(Paint.Style.STROKE);
            c.drawLine(cx, cy - r * 0.92f, cx, cy - r * 1.26f, p);
            p.setStyle(Paint.Style.FILL);
            c.drawCircle(cx, cy - r * 1.34f, dp(5), p);
        }

        p.setColor(main);
        c.drawCircle(cx, cy, r, p);
        // 肚子/面板
        if ("robot".equals(kind)) {
            p.setColor(0xFFEAF2FF);
            oval.set(cx - r * 0.66f, cy - r * 0.56f, cx + r * 0.66f, cy + r * 0.46f);
            c.drawRoundRect(oval, dp(12), dp(12), p);
        } else {
            p.setColor(0xCCFFF3E0);
            oval.set(cx - r * 0.42f, cy + r * 0.10f, cx + r * 0.42f, cy + r * 0.78f);
            c.drawOval(oval, p);
        }

        float ex = r * 0.34f, ey = cy - r * 0.18f;
        p.setColor(0xFF2B2B2B);
        if ("robot".equals(kind)) {
            p.setColor(0xFF1B5E20);
            c.drawCircle(cx - ex, ey, dp(6), p);
            c.drawCircle(cx + ex, ey, dp(6), p);
        } else if (sleeping) {
            p.setStrokeWidth(dp(2.4f));
            p.setStyle(Paint.Style.STROKE);
            c.drawArc(new RectF(cx - ex - dp(7), ey - dp(2), cx - ex + dp(7), ey + dp(6)), 200, 140, false, p);
            c.drawArc(new RectF(cx + ex - dp(7), ey - dp(2), cx + ex + dp(7), ey + dp(6)), 200, 140, false, p);
            p.setStyle(Paint.Style.FILL);
        } else {
            c.drawCircle(cx - ex, ey, dp(5.2f), p);
            c.drawCircle(cx + ex, ey, dp(5.2f), p);
            p.setColor(Color.WHITE);
            c.drawCircle(cx - ex + dp(1.6f), ey - dp(1.8f), dp(1.6f), p);
            c.drawCircle(cx + ex + dp(1.6f), ey - dp(1.8f), dp(1.6f), p);
        }

        p.setColor(0xFFFF8FA3);
        c.drawCircle(cx - r * 0.66f, cy + r * 0.12f, dp(6), p);
        c.drawCircle(cx + r * 0.66f, cy + r * 0.12f, dp(6), p);

        p.setColor(0xFF5A3A2A);
        p.setStrokeWidth(dp(2));
        p.setStyle(Paint.Style.STROKE);
        if (happy) {
            c.drawArc(new RectF(cx - r * 0.22f, cy + r * 0.04f, cx + r * 0.22f, cy + r * 0.34f), 10, 160, false, p);
        } else {
            c.drawArc(new RectF(cx - r * 0.14f, cy + r * 0.10f, cx + r * 0.14f, cy + r * 0.30f), 20, 140, false, p);
        }
        p.setStyle(Paint.Style.FILL);

        if (sleeping) drawZZ(c, cx + r * 0.74f, cy - r * 0.86f);
        if (happy) {
            p.setColor(0xFFFFD45C);
            c.drawCircle(cx - r * 0.86f, cy - r * 0.56f, dp(2.4f), p);
            c.drawCircle(cx + r * 0.90f, cy - r * 0.42f, dp(1.8f), p);
        }
    }

    private void drawZZ(Canvas c, float x, float y) {
        p.setColor(0x99FFFFFF);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(dp(2));
        for (int i = 0; i < 3; i++) {
            float r = dp(4 + i * 3);
            c.drawCircle(x + i * dp(9), y - i * dp(8), r, p);
        }
        p.setStyle(Paint.Style.FILL);
    }

}
