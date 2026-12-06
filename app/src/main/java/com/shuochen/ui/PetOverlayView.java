package com.shuochen.ui;

import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.TextView;

import androidx.core.content.ContextCompat;

import com.shuochen.R;

/** 悬浮宠物容器：对话气泡 + 小鲸鱼，处理拖拽/点击/长按。 */
public class PetOverlayView extends FrameLayout {
    public interface Listener {
        void onTap();
        void onLongPress();
        void onDrag(float dx, float dy);
    }

    private final TextView bubble;
    public final PetView pet;
    private final Listener listener;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private float downX, downY;
    private boolean dragging;
    private boolean longPressFired;
    private final Runnable longPress;

    public PetOverlayView(Context c, Listener l) {
        super(c);
        this.listener = l;
        setClipChildren(false);
        setClipToPadding(false);

        bubble = new TextView(c);
        bubble.setTextSize(12);
        bubble.setTextColor(ContextCompat.getColor(c, R.color.text_primary));
        bubble.setMaxWidth(Math.round(170 * getResources().getDisplayMetrics().density));
        bubble.setPadding(dp(10), dp(6), dp(10), dp(6));
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(12));
        bg.setColor(ContextCompat.getColor(c, R.color.surface));
        bg.setStroke(dp(1), ContextCompat.getColor(c, R.color.border));
        bubble.setBackground(bg);
        bubble.setVisibility(GONE);
        LayoutParams blp = new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        blp.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
        addView(bubble, blp);

        longPress = () -> {
            if (!dragging) {
                longPressFired = true;
                bubble.setVisibility(VISIBLE);
                listener.onLongPress();
            }
        };

        pet = new PetView(c);
        LayoutParams plp = new LayoutParams(dp(120), dp(120));
        plp.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
        plp.topMargin = dp(26);
        addView(pet, plp);

        hideBubble = () -> bubble.setVisibility(GONE);

        setOnTouchListener((v, e) -> {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    downX = e.getRawX();
                    downY = e.getRawY();
                    dragging = false;
                    longPressFired = false;
                    handler.postDelayed(longPress, 480);
                    return true;
                case MotionEvent.ACTION_MOVE:
                    float dx = e.getRawX() - downX;
                    float dy = e.getRawY() - downY;
                    if (Math.abs(dx) > dp(4) || Math.abs(dy) > dp(4)) {
                        dragging = true;
                        handler.removeCallbacks(longPress);
                        listener.onDrag(dx, dy);
                        downX = e.getRawX();
                        downY = e.getRawY();
                    }
                    return true;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    handler.removeCallbacks(longPress);
                    if (!dragging && !longPressFired) listener.onTap();
                    return true;
            }
            return false;
        });
    }

    public void say(String text) {
        bubble.setText(text == null ? "" : text);
        bubble.setVisibility(VISIBLE);
        handler.removeCallbacks(hideBubble);
        handler.postDelayed(hideBubble, 3600);
    }

    private final Runnable hideBubble;

    public void hideBubble() { bubble.setVisibility(GONE); }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
