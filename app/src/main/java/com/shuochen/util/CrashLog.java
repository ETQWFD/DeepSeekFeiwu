package com.shuochen.util;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.os.Build;

import java.io.File;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * 全局崩溃日志：同时写 logcat、应用私有目录、公共 Download 目录、SharedPreferences，
 * 并立即复制到剪贴板，用户可以把日志直接粘贴给开发者。
 */
public final class CrashLog {

    private CrashLog() {}

    public static String build(Context c, Thread t, Throwable e) {
        String stack;
        StringWriter sw = new StringWriter();
        e.printStackTrace(new PrintWriter(sw));
        stack = sw.toString();

        String version = "";
        int code = 0;
        try {
            android.content.pm.PackageInfo pi = c.getPackageManager()
                    .getPackageInfo(c.getPackageName(), 0);
            version = pi.versionName == null ? "" : pi.versionName;
            code = pi.versionCode;
        } catch (Throwable ignored) { }

        StringBuilder b = new StringBuilder();
        b.append("App: ").append(c.getPackageName()).append('\n');
        b.append("Version: ").append(version).append(" (").append(code).append(")\n");
        b.append("Time: ").append(new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
                .format(new Date())).append('\n');
        b.append("Device: ").append(Build.MANUFACTURER).append(' ').append(Build.MODEL).append('\n');
        b.append("Android: ").append(Build.VERSION.RELEASE).append(" (API ").append(Build.VERSION.SDK_INT).append(")\n");
        b.append("ABI: ").append(Build.SUPPORTED_ABIS == null ? "" : android.text.TextUtils.join(",", Build.SUPPORTED_ABIS)).append('\n');
        b.append("Thread: ").append(t == null ? "" : t.getName()).append('\n');
        b.append('\n').append(stack);
        // 最近的运行日志（环形缓冲）也带上，很多崩溃不是异常本身能看出来的
        try {
            String log = AppLog.dump(c, false);
            if (log != null && !log.trim().isEmpty()) {
                if (log.length() > 8000) log = log.substring(log.length() - 8000);
                b.append("\n\n--- AppLog（最近 8000 字）---\n").append(log);
            }
        } catch (Throwable ignored) { }
        return b.toString();
    }

    public static void handle(Context c, Thread t, Throwable e) {
        if (c == null || e == null) return;
        String content = build(c, t, e);
        android.util.Log.e("Shuochen-Crash", "未捕获异常 thread=" + (t == null ? "" : t.getName()), e);
        AppLog.e("Crash", "未捕获异常 thread=" + (t == null ? "" : t.getName()), e);

        // 1) 应用私有目录：最可靠
        try {
            File dir = new File(c.getExternalFilesDir(null), "crash");
            if (!dir.exists()) dir.mkdirs();
            write(new File(dir, "crash_" + System.currentTimeMillis() + ".log"), content);
        } catch (Throwable ignored) { }

        // 2) 公共下载目录：没有 adb 也能在文件管理器里找到
        try {
            File pub = new File(android.os.Environment.getExternalStoragePublicDirectory(
                    android.os.Environment.DIRECTORY_DOWNLOADS), "deepseek_feiwu_v1_crash");
            if (!pub.exists()) pub.mkdirs();
            write(new File(pub, "crash_" + System.currentTimeMillis() + ".log"), content);
        } catch (Throwable ignored) { }

        // 3) 剪贴板：崩溃时进程还没结束，立即复制；后台线程也尝试一次
        copy(c, content);

        // 4) 下次启动展示 + 再复制一次（防止崩溃时剪贴板被系统限制）
        try {
            c.getSharedPreferences("shuochen_crash", Context.MODE_PRIVATE).edit()
                    .putString("last", content)
                    .putLong("at", System.currentTimeMillis())
                    .apply();
        } catch (Throwable ignored) { }
    }

    public static void copy(Context c, String content) {
        if (c == null || content == null) return;
        try {
            ClipboardManager cm = (ClipboardManager) c.getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null) {
                cm.setPrimaryClip(ClipData.newPlainText("deepseek_feiwu_v1 崩溃日志", content));
            }
        } catch (Throwable ignored) { }
    }

    private static void write(File f, String content) {
        try {
            java.io.FileWriter w = new java.io.FileWriter(f);
            w.write(content);
            w.close();
        } catch (Throwable ignored) { }
    }
}
