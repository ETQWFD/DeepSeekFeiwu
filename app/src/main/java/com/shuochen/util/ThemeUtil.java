package com.shuochen.util;

import android.content.Context;
import android.content.res.Configuration;
import android.os.Build;

import androidx.appcompat.app.AppCompatDelegate;

/**
 * 主题工具：支持「跟随系统 / 浅色 / 深色」三种模式。
 * 通过 AppCompatDelegate.setDefaultNightMode 全局生效（工程主题为 DayNight，资源自动适配），
 * 手动判断暗色的页面统一走 isDark()，保证与用户选择一致。
 */
public final class ThemeUtil {

    private static volatile long lastResyncAt = 0L;
    private static volatile String resyncMode = "";
    private static volatile int resyncCount = 0;

    private ThemeUtil() {}

    /** 防止个别 ROM 资源不刷新时 onResume 无限重建 */
    public static boolean allowResync(Context c) {
        long now = System.currentTimeMillis();
        if (now - lastResyncAt < 1500) return false;
        String mode = Config.getThemeMode(c);
        if (!mode.equals(resyncMode)) { resyncMode = mode; resyncCount = 0; }
        if (resyncCount >= 2) return false;
        resyncCount++;
        lastResyncAt = now;
        return true;
    }

    /** 应用当前保存的主题模式（App 启动与切换时调用） */
    public static void apply(Context c) {
        String mode = Config.getThemeMode(c);
        int night;
        if ("dark".equals(mode)) {
            night = AppCompatDelegate.MODE_NIGHT_YES;
        } else if ("light".equals(mode)) {
            night = AppCompatDelegate.MODE_NIGHT_NO;
        } else {
            night = AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM;
        }
        AppCompatDelegate.setDefaultNightMode(night);
    }

    /** 切换主题：写配置 + 立即应用；由调用页决定是否重建 */
    public static void setMode(android.app.Activity a, String mode) {
        Config.setThemeMode(a, mode);
        apply(a);
        // 交给 AppCompatDelegate 自动重建：手动再 recreate 一次会和它的重建竞争，
        // 旧 Activity 抢先恢复，表现就是“切了跟没切一样”。没自动重建时由 onResume 兜底。
    }

    /** 当前 Activity 的资源主题与用户选择不一致时，需要重建（修复返回设置页仍是旧配色） */
    public static boolean needsRecreate(Context c) {
        String mode = Config.getThemeMode(c);
        boolean dark = (c.getResources().getConfiguration().uiMode
                & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
        if ("dark".equals(mode)) return !dark;
        if ("light".equals(mode)) return dark;
        return false;
    }

    /** 当前是否深色（手动模式下与用户选择一致，跟随模式下读系统） */
    public static boolean isDarkMode(Context c) {
        String mode = Config.getThemeMode(c);
        if ("dark".equals(mode)) return true;
        if ("light".equals(mode)) return false;
        Configuration cfg = c.getResources().getConfiguration();
        int uiMode = cfg.uiMode & Configuration.UI_MODE_NIGHT_MASK;
        if (Build.VERSION.SDK_INT >= 29) {
            return uiMode == Configuration.UI_MODE_NIGHT_YES;
        }
        return uiMode == Configuration.UI_MODE_NIGHT_YES;
    }
}