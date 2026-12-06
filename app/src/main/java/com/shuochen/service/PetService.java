package com.shuochen.service;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.drawable.ColorDrawable;
import android.os.Build;
import android.os.IBinder;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.PopupWindow;
import android.widget.TextView;

import androidx.core.app.NotificationCompat;
import androidx.core.content.ContextCompat;

import com.shuochen.R;
import com.shuochen.ui.MainActivity;
import com.shuochen.ui.PetOverlayView;
import com.shuochen.util.AppLog;
import com.shuochen.util.PetStore;
import com.shuochen.util.T;

/** 桌面宠物悬浮窗：默认安装的 DeepSeek 小鲸鱼，可拖拽、喂食、玩耍、睡觉、隐藏。 */
public class PetService extends Service implements PetOverlayView.Listener {
    private static final String CH = "deepseek_pet";
    private static final int NID = 7102;
    public static final String ACTION_SHOW = "com.shuochen.pet.SHOW";
    public static final String ACTION_HIDE = "com.shuochen.pet.HIDE";
    public static final String ACTION_SAY = "com.shuochen.pet.SAY";
    public static final String ACTION_FEED = "com.shuochen.pet.FEED";

    private static volatile boolean RUNNING = false;
    private WindowManager wm;
    private PetOverlayView petView;
    private WindowManager.LayoutParams lp;
    private PopupWindow menu;
    private String pendingSay;
    private final android.os.Handler walker = new android.os.Handler(android.os.Looper.getMainLooper());
    private boolean userDragging;

    public static void start(Context c) {
        if (!PetStore.isInstalled(c) || !PetStore.isEnabled(c)) return;
        if (RUNNING) return;
        if (!canOverlay(c)) { AppLog.w("Pet", "overlay permission missing"); return; }
        try {
            Intent i = new Intent(c, PetService.class).setAction(ACTION_SHOW);
            if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(i);
            else c.startService(i);
        } catch (Throwable t) {
            AppLog.e("Pet", "start failed", t);
        }
    }

    /** 让宠物说话；服务未运行或没有悬浮窗权限时静默失败，不影响主流程。 */
    public static void say(Context c, String text) {
        if (text == null || text.trim().isEmpty()) return;
        if (!PetStore.isEnabled(c) || !canOverlay(c)) return;
        try {
            Intent i = new Intent(c, PetService.class).setAction(ACTION_SAY).putExtra("text", text);
            if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(i);
            else c.startService(i);
        } catch (Throwable ignored) { }
    }

    public static void stop(Context c) {
        try {
            c.stopService(new Intent(c, PetService.class).setAction(ACTION_HIDE));
        } catch (Throwable ignored) { }
    }

    public static boolean canOverlay(Context c) {
        return Build.VERSION.SDK_INT < 23 || Settings.canDrawOverlays(c);
    }

    @Override public void onCreate() {
        super.onCreate();
        RUNNING = true;
        createChannel();
        Notification n = new NotificationCompat.Builder(this, CH)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(PetStore.name(this))
                .setContentText(T.get(this, "pet_notification"))
                .setOngoing(true)
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .setContentIntent(PendingIntent.getActivity(this, 0,
                        new Intent(this, MainActivity.class),
                        PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE))
                .build();
        try { startForeground(NID, n); } catch (Throwable t) { AppLog.e("Pet", "foreground failed", t); }
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent == null ? ACTION_SHOW : intent.getAction();
        if (ACTION_HIDE.equals(action)) {
            stopSelf();
            return START_NOT_STICKY;
        }
        if (ACTION_FEED.equals(action)) {
            PetStore.feed(this);
            if (petView != null) { petView.pet.eat(); petView.say(T.get(this, "pet_fed")); }
            return START_STICKY;
        }
        if (ACTION_SAY.equals(action) && intent != null) {
            pendingSay = intent.getStringExtra("text");
        }
        if (!canOverlay(this)) {
            AppLog.w("Pet", "no overlay permission, stop");
            stopSelf();
            return START_NOT_STICKY;
        }
        showPet();
        if (pendingSay != null && petView != null) {
            petView.say(pendingSay);
            pendingSay = null;
        }
        return START_STICKY;
    }

    private void showPet() {
        if (petView != null) return;
        PetStore.tick(this);
        wm = (WindowManager) getSystemService(WINDOW_SERVICE);
        if (wm == null) { stopSelf(); return; }
        int type = Build.VERSION.SDK_INT >= 26
                ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                : WindowManager.LayoutParams.TYPE_PHONE;
        lp = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                type,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.TOP | Gravity.START;
        lp.x = getSharedPreferences("deepseek_pet", MODE_PRIVATE).getInt("x", 24);
        lp.y = getSharedPreferences("deepseek_pet", MODE_PRIVATE).getInt("y", 260);
        petView = new PetOverlayView(this, this);
        try {
            wm.addView(petView, lp);
            AppLog.i("Pet", "overlay shown");
            petView.postDelayed(() -> {
                if (petView != null) petView.say(PetStore.line(this));
            }, 700);
            walker.removeCallbacks(walk);
            walker.postDelayed(walk, 5200);
        } catch (Throwable t) {
            AppLog.e("Pet", "addView failed", t);
            petView = null;
            stopSelf();
        }
    }

    @Override public void onTap() {
        PetStore.play(this);
        petView.pet.celebrate();
        petView.say(PetStore.line(this));
        petView.postDelayed(() -> {
            if (petView != null) petView.say(PetStore.line(this));
        }, 2400);
    }

    @Override public void onLongPress() {
        showMenu();
    }

    @Override public void onDrag(float dx, float dy) {
        if (wm == null || petView == null || lp == null) return;
        userDragging = true;
        walker.removeCallbacks(walk);
        walker.postDelayed(walk, 7000);
        lp.x += (int) dx;
        lp.y += (int) dy;
        try { wm.updateViewLayout(petView, lp); } catch (Throwable ignored) { }
        getSharedPreferences("deepseek_pet", MODE_PRIVATE).edit()
                .putInt("x", lp.x).putInt("y", lp.y).apply();
    }

    /** 每 6–11 秒自己逛一圈；精力低就坐下打盹，不离开屏幕。 */
    private final Runnable walk = new Runnable() {
        @Override public void run() {
            if (petView == null || wm == null || lp == null) return;
            try {
                android.util.DisplayMetrics dm = getResources().getDisplayMetrics();
                int maxX = Math.max(0, dm.widthPixels - dp(130));
                int maxY = Math.max(dp(80), dm.heightPixels - dp(190));
                // 精力低一定休息；精力正常也有约 18% 概率跑累了坐一会儿。
                if (PetStore.energy(PetService.this) < 35 || Math.random() < 0.18) {
                    petView.pet.setSleeping(true);
                    petView.say(T.get(PetService.this, "pet_line_sleepy"));
                    petView.postDelayed(() -> {
                        if (petView != null) petView.pet.setSleeping(false);
                    }, 4200);
                } else {
                    // 随机走到屏幕另一处：带一点“晃悠”而不是瞬移
                    int nx = dp(12) + (int) (Math.random() * Math.max(1, maxX));
                    int ny = dp(90) + (int) (Math.random() * Math.max(1, maxY - dp(90)));
                    final int sx = lp.x, sy = lp.y;
                    petView.pet.setWalking(true);
                    android.animation.ValueAnimator va = android.animation.ValueAnimator.ofFloat(0f, 1f);
                    va.setDuration(900);
                    va.addListener(new android.animation.AnimatorListenerAdapter() {
                        @Override public void onAnimationEnd(android.animation.Animator a) {
                            if (petView != null) petView.pet.setWalking(false);
                        }
                    });
                    va.addUpdateListener(a -> {
                        if (petView == null || lp == null) return;
                        float f = a.getAnimatedFraction();
                        lp.x = (int) (sx + (nx - sx) * f);
                        lp.y = (int) (sy + (ny - sy) * f);
                        try { wm.updateViewLayout(petView, lp); } catch (Throwable ignored) { }
                    });
                    va.start();
                    getSharedPreferences("deepseek_pet", MODE_PRIVATE).edit()
                            .putInt("x", nx).putInt("y", ny).apply();
                }
            } catch (Throwable t) {
                AppLog.e("Pet", "walk failed", t);
            }
            userDragging = false;
            walker.postDelayed(this, 6000 + (long) (Math.random() * 5000));
        }
    };

    private void showMenu() {
        if (menu != null) menu.dismiss();
        LinearLayoutBox box = new LinearLayoutBox(this);
        box.add(menuItem(T.get(this, "pet_feed"), () -> {
            PetStore.feed(this);
            petView.pet.eat();
            petView.say(T.get(this, "pet_fed"));
        }));
        box.add(menuItem(T.get(this, "pet_play"), () -> {
            PetStore.play(this);
            petView.pet.celebrate();
            petView.say(T.get(this, "pet_played"));
        }));
        box.add(menuItem(T.get(this, "pet_sleep"), () -> {
            PetStore.sleep(this);
            petView.pet.setSleeping(true);
            petView.say(T.get(this, "pet_sleeping"));
            petView.postDelayed(() -> {
                if (petView != null) petView.pet.setSleeping(false);
            }, 5000);
        }));
        box.add(menuItem(T.get(this, "pet_status"), () -> petView.say(PetStore.statusText(this))));
        box.add(menuItem(T.get(this, "pet_hide"), () -> {
            PetStore.setEnabled(this, false);
            stopSelf();
        }));
        menu = new PopupWindow(box, dp(150), WindowManager.LayoutParams.WRAP_CONTENT, true);
        menu.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        menu.setOutsideTouchable(true);
        menu.setFocusable(true);
        try {
            menu.showAsDropDown(petView, dp(6), -dp(170));
        } catch (Throwable t) {
            AppLog.e("Pet", "menu failed", t);
        }
    }

    private View menuItem(String text, Runnable action) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextSize(13);
        tv.setTextColor(ContextCompat.getColor(this, R.color.text_primary));
        tv.setPadding(dp(14), dp(11), dp(14), dp(11));
        tv.setBackgroundResource(R.drawable.menu_item_bg);
        tv.setOnClickListener(v -> {
            if (menu != null) menu.dismiss();
            try { action.run(); } catch (Throwable t) { AppLog.e("Pet", "action failed", t); }
        });
        return tv;
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    @Override public void onDestroy() {
        walker.removeCallbacks(walk);
        if (menu != null) { try { menu.dismiss(); } catch (Throwable ignored) { } menu = null; }
        if (petView != null && wm != null) {
            try { wm.removeView(petView); } catch (Throwable ignored) { }
            petView = null;
        }
        try { stopForeground(true); } catch (Throwable ignored) { }
        RUNNING = false;
        AppLog.i("Pet", "service destroyed");
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent intent) { return null; }

    private void createChannel() {
        if (Build.VERSION.SDK_INT < 26) return;
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (nm == null) return;
        NotificationChannel ch = new NotificationChannel(CH, T.get(this, "pet_channel"),
                NotificationManager.IMPORTANCE_LOW);
        ch.setShowBadge(false);
        nm.createNotificationChannel(ch);
    }

    /** 极简竖向菜单容器，避免额外 XML。 */
    private static class LinearLayoutBox extends android.widget.LinearLayout {
        LinearLayoutBox(Context c) {
            super(c);
            setOrientation(VERTICAL);
            setBackgroundResource(R.drawable.menu_bg);
            setPadding(dp(c, 4), dp(c, 4), dp(c, 4), dp(c, 4));
        }
        void add(View v) { addView(v, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)); }
        static int dp(Context c, int v) { return Math.round(v * c.getResources().getDisplayMetrics().density); }
    }
}
