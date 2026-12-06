package com.shuochen.util;

import android.app.Activity;
import android.content.Context;

import androidx.appcompat.app.AppCompatDelegate;
import androidx.core.os.LocaleListCompat;

/**
 * 应用内语言：简体中文 / 繁體中文 / English / 日本語。
 * 使用 AppCompat 的 per-app locale，资源目录 values-en / values-ja / values-zh-rTW 自动生效。
 */
public final class LocaleUtil {

    public static final String ZH_CN = "zh-CN";
    public static final String ZH_TW = "zh-TW";
    public static final String EN = "en";
    public static final String JA = "ja";

    private static volatile String lastApplied = null;
    private static volatile long lastResyncAt = 0L;
    private static volatile String resyncTag = "";
    private static volatile int resyncCount = 0;

    private LocaleUtil() {}

    public static String get(Context c) {
        String v = Config.getLanguage(c);
        if (ZH_TW.equals(v) || EN.equals(v) || JA.equals(v)) return v;
        return ZH_CN;
    }

    public static void apply(Context c) {
        String tag = get(c);
        lastApplied = tag;
        try {
            AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(tag));
        } catch (Throwable ignored) { }
    }

    public static void setLanguage(Activity a, String tag) {
        if (!ZH_TW.equals(tag) && !EN.equals(tag) && !JA.equals(tag)) tag = ZH_CN;
        Config.setLanguage(a, tag);
        lastApplied = tag;
        try {
            AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(tag));
        } catch (Throwable ignored) { }
        // 交给 AppCompat 的 per-app locale 自动重建；立即 recreate 会在 locale 尚未应用时
        // 用旧资源重建，随后又被自动重建，出现“语言没变/闪一下又回去”。onResume 做最终校验。
    }

    /** 防止个别 ROM 资源不刷新时 onResume 无限重建 */
    public static boolean allowResync() {
        long now = System.currentTimeMillis();
        if (now - lastResyncAt < 1500) return false;
        lastResyncAt = now;
        return true;
    }

    /** 语言资源兜底重建最多两次，避免个别 ROM 不刷新时每 1.5 秒反复重建 */
    public static boolean allowLocaleResync(Context c) {
        String want = get(c);
        if (!want.equals(resyncTag)) { resyncTag = want; resyncCount = 0; }
        if (resyncCount >= 2) return false;
        if (!allowResync()) return false;
        resyncCount++;
        return true;
    }

    /** 当前 Activity 的资源语言与用户选择不一致时，需要重建（从设置页返回也能生效） */
    public static boolean needsRecreate(Context c) {
        String want = get(c);
        try {
            String now = c.getResources().getConfiguration().getLocales().get(0).toLanguageTag();
            if (ZH_CN.equals(want)) return !(now.startsWith("zh") && !now.contains("TW") && !now.contains("Hant"));
            if (ZH_TW.equals(want)) return !(now.contains("TW") || now.contains("Hant"));
            if (EN.equals(want)) return !now.toLowerCase().startsWith("en");
            if (JA.equals(want)) return !now.toLowerCase().startsWith("ja");
        } catch (Throwable ignored) { }
        return false;
    }

    public static String label(Context c, String tag) {
        if (ZH_TW.equals(tag)) return T.get(c, "language_zh_tw");
        if (EN.equals(tag)) return T.get(c, "language_en");
        if (JA.equals(tag)) return T.get(c, "language_ja");
        return T.get(c, "language_zh_cn");
    }
}
