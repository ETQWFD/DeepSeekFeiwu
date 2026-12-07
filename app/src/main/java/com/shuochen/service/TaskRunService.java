package com.shuochen.service;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.os.IBinder;
import android.os.PowerManager;

/**
 * 后台任务前台服务：
 * AI 会话任务执行期间拉起前台通知 + 持有弱唤醒锁，保证切到后台后任务仍能继续跑，
 * 任务结束（引擎 finishEnd）自动停止。
 */
public class TaskRunService extends Service {

    private static final String CHANNEL_ID = "task_running";
    private static final int NOTIF_ID = 2001;
    private static PowerManager.WakeLock wakeLock;
    private static volatile boolean running = false;
    private static volatile String taskTitle = "AI 任务";
    private static volatile String taskDetail = "正在准备…";

    /** 启动前台服务（引擎任务开始时调用；幂等） */
    public static void start(Context c) {
        try {
            final Context app = c.getApplicationContext();
            // 放到主线程启动，避免引擎线程与 Activity 生命周期竞争。
            new android.os.Handler(android.os.Looper.getMainLooper()).post(() -> {
                try {
                    if (android.os.Build.VERSION.SDK_INT >= 26) {
                        app.startForegroundService(new Intent(app, TaskRunService.class));
                    } else {
                        app.startService(new Intent(app, TaskRunService.class));
                    }
                } catch (Throwable ignored) { }
            });
            acquireWake(app);
        } catch (Throwable ignored) {
        }
    }

    /** 更新通知栏里“当前在做什么”，工具/阶段变化时调用；服务未运行则忽略。 */
    public static void update(Context c, String title, String detail) {
        // 先落标题/详情，再判断服务是否已创建：startForegroundService 是异步的，
        // 紧随其后的第一次 update 往往早于 onCreate，不能把“当前项目”丢掉。
        if (title != null && !title.trim().isEmpty()) taskTitle = title.trim();
        if (detail != null) taskDetail = detail.trim();
        if (!running) return;
        try {
            NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm != null) nm.notify(NOTIF_ID, build(c));
        } catch (Throwable ignored) { }
    }

    /** 停止前台服务（引擎所有结束路径调用；幂等） */
    public static void stop(Context c) {
        try {
            c.stopService(new Intent(c, TaskRunService.class));
        } catch (Exception ignored) {
        }
        releaseWake();
    }

    private static synchronized void acquireWake(Context c) {
        try {
            if (wakeLock == null) {
                PowerManager pm = (PowerManager) c.getApplicationContext().getSystemService(POWER_SERVICE);
                if (pm != null) {
                    wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Shuochen:TaskRun");
                    wakeLock.setReferenceCounted(false);
                }
            }
            if (wakeLock != null && !wakeLock.isHeld()) {
                wakeLock.acquire(30 * 60 * 1000L); // 单次最长 30 分钟，防泄漏
            }
        } catch (Exception ignored) {
        }
    }

    private static synchronized void releaseWake() {
        try {
            if (wakeLock != null && wakeLock.isHeld()) wakeLock.release();
        } catch (Exception ignored) {
        }
    }

    @Override
    public void onCreate() {
        super.onCreate();
        running = true;
        // Android 8+ 对 startForegroundService 有 5 秒硬超时：必须先用最简通知完成
        // startForeground，再去做任何可能抛异常/耗时的本地化与主题处理。
        // 这里不再调用 T.get / 动态资源，避免国产 ROM 上资源初始化慢导致
        // RemoteServiceException: did not then call Service.startForeground。
        try {
            createChannel();
            startForeground(NOTIF_ID, simpleNotification(this));
        } catch (Throwable t) {
            running = false;
            try { stopSelf(); } catch (Throwable ignored) { }
            return;
        }
        // 成功进入前台后，再异步换成带项目名/模型的详细通知。
        new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(() -> {
            if (!running) return;
            try {
                NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
                if (nm != null) nm.notify(NOTIF_ID, build(this));
            } catch (Throwable ignored) { }
        }, 150);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        // 双保险：部分 ROM 可能在 onCreate 之后重新走 onStartCommand，重复调用是幂等的。
        try {
            createChannel();
            startForeground(NOTIF_ID, simpleNotification(this));
        } catch (Throwable ignored) { }
        return START_NOT_STICKY;
    }

    @Override
    public void onDestroy() {
        running = false;
        releaseWake();
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    private void createChannel() {
        if (android.os.Build.VERSION.SDK_INT < 26) return;
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (nm == null) return;
        try {
            if (nm.getNotificationChannel(CHANNEL_ID) == null) {
                NotificationChannel ch = new NotificationChannel(CHANNEL_ID, "AI 任务", NotificationManager.IMPORTANCE_LOW);
                ch.setDescription("AI 任务运行时的通知");
                nm.createNotificationChannel(ch);
            }
        } catch (Exception ignored) {
        }
    }

    private static Notification simpleNotification(Context c) {
        Notification.Builder b = android.os.Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(c, CHANNEL_ID)
                : new Notification.Builder(c);
        PendingIntent pi = PendingIntent.getActivity(c, 0,
                new Intent(c, com.shuochen.ui.MainActivity.class),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        return b.setSmallIcon(android.R.drawable.stat_notify_sync)
                .setContentTitle("deepseek_废物")
                .setContentText("AI 任务运行中")
                .setContentIntent(pi)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setPriority(Notification.PRIORITY_LOW)
                .build();
    }

    private static Notification build(Context c) {
        Notification.Builder b = android.os.Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(c, CHANNEL_ID)
                : new Notification.Builder(c);
        PendingIntent pi = PendingIntent.getActivity(c, 0,
                new Intent(c, com.shuochen.ui.MainActivity.class),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        return b.setSmallIcon(android.R.drawable.stat_notify_sync)
                .setContentTitle(com.shuochen.util.T.fmt(c, "task_notify_title", taskTitle))
                .setContentText(taskDetail)
                .setSubText(com.shuochen.util.T.get(c, "task_notify_sub"))
                .setContentIntent(pi)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setPriority(Notification.PRIORITY_LOW)
                .build();
    }
}