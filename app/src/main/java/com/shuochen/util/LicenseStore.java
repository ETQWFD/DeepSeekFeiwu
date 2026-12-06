package com.shuochen.util;

import android.content.Context;

/** 首次使用许可协议状态。只在本机记录，不随账号同步。 */
public final class LicenseStore {
    private LicenseStore() { }

    public static boolean isAccepted(Context c) {
        return c.getSharedPreferences("legal", Context.MODE_PRIVATE)
                .getBoolean("accepted_v1", false);
    }

    public static void accept(Context c) {
        c.getSharedPreferences("legal", Context.MODE_PRIVATE)
                .edit().putBoolean("accepted_v1", true).apply();
    }
}
