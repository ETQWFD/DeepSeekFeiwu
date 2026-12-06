package com.shuochen.util;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.Calendar;

/** DeepSeek 小鲸鱼：宠物状态、默认安装与开关。数据只在本机。 */
public final class PetStore {
    private static final String SP = "deepseek_pet";
    private PetStore() { }

    private static SharedPreferences sp(Context c) {
        return c.getApplicationContext().getSharedPreferences(SP, Context.MODE_PRIVATE);
    }

    /** 插件默认安装，且默认启用；用户可在设置/插件市场关闭。 */
    public static boolean isInstalled(Context c) { return true; }
    public static boolean isEnabled(Context c) { return sp(c).getBoolean("enabled", true); }
    public static void setEnabled(Context c, boolean v) { sp(c).edit().putBoolean("enabled", v).apply(); }

    public static String name(Context c) { return sp(c).getString("name", T.get(c, "pet_name")); }

    /** 形象：whale_blue / whale_pink / cat / dog / robot / custom */
    public static String appearance(Context c) { return sp(c).getString("appearance", "whale_blue"); }
    public static void setAppearance(Context c, String v) { sp(c).edit().putString("appearance", v == null ? "whale_blue" : v).apply(); }
    public static String customImage(Context c) { return sp(c).getString("custom_image", ""); }
    public static void setCustomImage(Context c, String path) { sp(c).edit().putString("custom_image", path == null ? "" : path).apply(); }

    /** 形象显示名，设置页和 AI 状态共用。 */
    public static String appearanceName(Context c) {
        String a = appearance(c);
        if ("whale_pink".equals(a)) return T.get(c, "pet_skin_pink");
        if ("cat".equals(a)) return T.get(c, "pet_skin_cat");
        if ("dog".equals(a)) return T.get(c, "pet_skin_dog");
        if ("robot".equals(a)) return T.get(c, "pet_skin_robot");
        if ("custom".equals(a)) return T.get(c, "pet_skin_custom");
        return T.get(c, "pet_skin_blue");
    }
    public static void setName(Context c, String v) { sp(c).edit().putString("name", v == null ? "" : v.trim()).apply(); }

    public static int fullness(Context c) { return sp(c).getInt("fullness", 62); }
    public static int energy(Context c) { return sp(c).getInt("energy", 76); }
    public static int mood(Context c) { return sp(c).getInt("mood", 80); }

    public static void feed(Context c) {
        sp(c).edit().putInt("fullness", Math.min(100, fullness(c) + 22))
                .putInt("mood", Math.min(100, mood(c) + 6))
                .putLong("last_feed", System.currentTimeMillis()).apply();
    }

    public static void play(Context c) {
        sp(c).edit().putInt("mood", Math.min(100, mood(c) + 14))
                .putInt("energy", Math.max(0, energy(c) - 8)).apply();
    }

    public static void sleep(Context c) {
        sp(c).edit().putInt("energy", Math.min(100, energy(c) + 26))
                .putInt("mood", Math.min(100, mood(c) + 4)).apply();
    }

    /** 跨天自然衰减：不喂会饿、不睡会困，但不惩罚用户。 */
    public static void tick(Context c) {
        long last = sp(c).getLong("last_tick", 0L);
        long now = System.currentTimeMillis();
        if (last <= 0) { sp(c).edit().putLong("last_tick", now).apply(); return; }
        int hours = (int) ((now - last) / 3600000L);
        if (hours <= 0) return;
        sp(c).edit().putInt("fullness", Math.max(8, fullness(c) - Math.min(30, hours * 2)))
                .putInt("energy", Math.max(10, energy(c) - Math.min(24, hours)))
                .putLong("last_tick", now).apply();
    }

    public static String statusText(Context c) {
        int f = fullness(c), e = energy(c), m = mood(c);
        String state;
        if (f < 25) state = T.get(c, "pet_state_hungry");
        else if (e < 25) state = T.get(c, "pet_state_sleepy");
        else if (m < 30) state = T.get(c, "pet_state_bored");
        else if (m > 85 && f > 60) state = T.get(c, "pet_state_great");
        else state = T.get(c, "pet_state_chill");
        return T.fmt(c, "pet_status_fmt", f, e, m, state) + " · " + appearanceName(c);
    }

    public static String line(Context c) {
        int f = fullness(c), e = energy(c), m = mood(c);
        if (f < 25) return T.get(c, "pet_line_hungry");
        if (e < 25) return T.get(c, "pet_line_sleepy");
        if (m < 35) return T.get(c, "pet_line_bored");
        if (m > 85) return T.get(c, "pet_line_happy");
        int hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY);
        if (hour >= 23 || hour < 6) return T.get(c, "pet_line_night");
        if (hour < 11) return T.get(c, "pet_line_morning");
        return T.get(c, "pet_line_idle");
    }
}
