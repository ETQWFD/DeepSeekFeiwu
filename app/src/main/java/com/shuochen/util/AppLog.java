package com.shuochen.util;

import android.content.Context;
import android.content.SharedPreferences;

import java.text.SimpleDateFormat;
import java.util.ArrayDeque;
import java.util.Date;
import java.util.Locale;

/**
 * 应用内轻量日志（环形缓冲）：设置页「运行日志」直接展示，可一键复制发给开发者。
 * 只记录诊断所需信息：启动、接口请求/响应码、工具执行、异常。
 * 不记录 API Key、完整对话内容等隐私数据。
 */
public final class AppLog {

    private static final int MAX_LINES = 1200;
    private static final ArrayDeque<String> LINES = new ArrayDeque<>();
    private static final SimpleDateFormat FMT =
            new SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.US);

    private AppLog() {}

    public static void i(String tag, String msg) {
        add("I/" + tag, msg);
    }

    public static void w(String tag, String msg) {
        add("W/" + tag, msg);
    }

    public static void e(String tag, String msg) {
        add("E/" + tag, msg);
        try {
            android.util.Log.e(tag, msg);
        } catch (Throwable ignored) {}
    }

    public static void e(String tag, String msg, Throwable t) {
        StringBuilder sb = new StringBuilder(msg == null ? "" : msg);
        if (t != null) {
            sb.append(" | ").append(t.getClass().getSimpleName());
            if (t.getMessage() != null) sb.append(": ").append(t.getMessage());
        }
        e(tag, sb.toString());
    }

    private static void add(String level, String msg) {
        String line = FMT.format(new Date()) + "  " + level + "  " + (msg == null ? "" : msg);
        synchronized (LINES) {
            LINES.addLast(line);
            while (LINES.size() > MAX_LINES) LINES.removeFirst();
        }
        try {
            android.util.Log.println(level.startsWith("E") ? android.util.Log.ERROR
                    : level.startsWith("W") ? android.util.Log.WARN : android.util.Log.INFO,
                    "deepseek_feiwu", msg == null ? "" : msg);
        } catch (Throwable ignored) {}
    }

    /** 当前进程日志 + 上次崩溃堆栈（若有） */
    public static String dump(Context c) { return dump(c, true); }

    /** includeCrash=false 时只导出当前运行日志（崩溃报告使用，避免把上一次崩溃重复嵌套） */
    public static String dump(Context c, boolean includeCrash) {
        StringBuilder sb = new StringBuilder();
        sb.append("deepseek_feiwu_v1 运行日志\n");
        try {
            sb.append("版本: ").append(c.getPackageManager()
                    .getPackageInfo(c.getPackageName(), 0).versionName).append('\n');
        } catch (Throwable ignored) {}
        sb.append("时间: ").append(new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
                .format(new Date())).append('\n');
        sb.append("设备: ").append(android.os.Build.MANUFACTURER).append(' ')
                .append(android.os.Build.MODEL).append(" / Android ")
                .append(android.os.Build.VERSION.RELEASE)
                .append(" / ABI ").append(android.os.Build.SUPPORTED_ABIS.length > 0
                        ? android.os.Build.SUPPORTED_ABIS[0] : "?").append('\n');
        sb.append("--------------------------------------------------\n");
        synchronized (LINES) {
            for (String l : LINES) sb.append(l).append('\n');
        }
        if (includeCrash) {
            try {
                SharedPreferences sp = c.getSharedPreferences("shuochen_crash", Context.MODE_PRIVATE);
                String crash = sp.getString("last", "");
                if (crash != null && !crash.isEmpty()) {
                    sb.append("\n----------------- 上次崩溃 -----------------\n").append(crash).append('\n');
                }
            } catch (Throwable ignored) {}
        }
        sb.append("\n开发者联系邮箱: ").append(Config.DEV_EMAIL).append('\n');
        return sb.toString();
    }

    public static void clear() {
        synchronized (LINES) { LINES.clear(); }
    }
}
