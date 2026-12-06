package com.shuochen.ui;

import android.content.Context;
import android.graphics.Matrix;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.util.AttributeSet;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;

import androidx.appcompat.widget.AppCompatImageView;

/**
 * 可双指缩放、双击放大、单指拖动、边界回弹的图片查看控件。
 * 用于聊天图片/地图的全屏预览，解决“点了图片不能放大”的问题。
 */
public class ZoomImageView extends AppCompatImageView {

    private final Matrix matrix = new Matrix();
    private final float[] values = new float[9];
    private final RectF rect = new RectF();
    private ScaleGestureDetector scaleDetector;
    private GestureDetector gestureDetector;
    private float baseScale = 1f;
    private float minScale = 0.8f;
    private float maxScale = 6f;
    private float lastX, lastY;
    private boolean dragging;

    public ZoomImageView(Context context) {
        this(context, null);
    }

    public ZoomImageView(Context context, AttributeSet attrs) {
        super(context, attrs);
        init();
    }

    private void init() {
        setScaleType(ScaleType.MATRIX);
        setAdjustViewBounds(false);
        scaleDetector = new ScaleGestureDetector(getContext(), new ScaleGestureDetector.SimpleOnScaleGestureListener() {
            @Override public boolean onScale(ScaleGestureDetector detector) {
                float factor = detector.getScaleFactor();
                matrix.getValues(values);
                float current = values[Matrix.MSCALE_X];
                float target = current * factor;
                if (target < baseScale * minScale) factor = (baseScale * minScale) / current;
                if (target > baseScale * maxScale) factor = (baseScale * maxScale) / current;
                matrix.postScale(factor, factor, detector.getFocusX(), detector.getFocusY());
                clamp();
                setImageMatrix(matrix);
                return true;
            }
        });
        gestureDetector = new GestureDetector(getContext(), new GestureDetector.SimpleOnGestureListener() {
            @Override public boolean onDoubleTap(MotionEvent e) {
                toggleZoom(e.getX(), e.getY());
                return true;
            }
            @Override public boolean onDown(MotionEvent e) {
                return true;
            }
        });
    }

    @Override public void setImageBitmap(android.graphics.Bitmap bm) {
        super.setImageBitmap(bm);
        post(this::fitCenter);
    }

    @Override public void setImageDrawable(Drawable drawable) {
        super.setImageDrawable(drawable);
        post(this::fitCenter);
    }

    @Override protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        fitCenter();
    }

    /** 图片完整居中显示 */
    public void fitCenter() {
        Drawable d = getDrawable();
        if (d == null || getWidth() <= 0 || getHeight() <= 0) return;
        float dw = d.getIntrinsicWidth();
        float dh = d.getIntrinsicHeight();
        if (dw <= 0 || dh <= 0) return;
        float scale = Math.min(getWidth() / dw, getHeight() / dh);
        baseScale = scale;
        minScale = 1f;
        matrix.reset();
        matrix.postScale(scale, scale);
        matrix.postTranslate((getWidth() - dw * scale) / 2f, (getHeight() - dh * scale) / 2f);
        setImageMatrix(matrix);
    }

    private void toggleZoom(float x, float y) {
        matrix.getValues(values);
        float current = values[Matrix.MSCALE_X];
        float target = current > baseScale * 1.25f ? baseScale : baseScale * 2.5f;
        float factor = target / current;
        matrix.postScale(factor, factor, x, y);
        clamp();
        setImageMatrix(matrix);
    }

    @Override public boolean onTouchEvent(MotionEvent event) {
        scaleDetector.onTouchEvent(event);
        gestureDetector.onTouchEvent(event);
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                lastX = event.getX();
                lastY = event.getY();
                dragging = false;
                if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
                break;
            case MotionEvent.ACTION_POINTER_DOWN:
                dragging = true;
                break;
            case MotionEvent.ACTION_MOVE:
                if (!scaleDetector.isInProgress()) {
                    float dx = event.getX() - lastX;
                    float dy = event.getY() - lastY;
                    if (Math.abs(dx) > 1 || Math.abs(dy) > 1) dragging = true;
                    matrix.postTranslate(dx, dy);
                    clamp();
                    setImageMatrix(matrix);
                }
                lastX = event.getX();
                lastY = event.getY();
                break;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                dragging = false;
                break;
        }
        return true;
    }

    /** 把图片限制在视口内；小于视口时居中 */
    private void clamp() {
        Drawable d = getDrawable();
        if (d == null) return;
        rect.set(0, 0, d.getIntrinsicWidth(), d.getIntrinsicHeight());
        matrix.mapRect(rect);
        float dx = 0, dy = 0;
        int vw = getWidth(), vh = getHeight();
        if (rect.width() <= vw) {
            dx = vw / 2f - rect.centerX();
        } else if (rect.left > 0) {
            dx = -rect.left;
        } else if (rect.right < vw) {
            dx = vw - rect.right;
        }
        if (rect.height() <= vh) {
            dy = vh / 2f - rect.centerY();
        } else if (rect.top > 0) {
            dy = -rect.top;
        } else if (rect.bottom < vh) {
            dy = vh - rect.bottom;
        }
        if (dx != 0 || dy != 0) matrix.postTranslate(dx, dy);
    }
}
