package com.shuochen.util;

import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.core.content.ContextCompat;

import com.google.gson.JsonObject;
import com.shuochen.R;
import com.shuochen.api.Api;

/**
 * 检查更新（正式版）：请求官方接口，对比版本，发现新版本弹出更新对话框。
 * 宿主无关实现，手机全屏设置页与平板弹窗设置页共用同一套逻辑。
 */
public final class UpdateChecker {
    private UpdateChecker() {}

    /** 新仓库的 GitHub Releases API：检查更新只认这个仓库 */
    public static final String URL =
            "https://api.github.com/repos/ETQWFD/DeepSeekFeiwu/releases/latest";

    /** GitHub API 被限流时的静态兜底，放在官网 Pages 上，不需要 Token。 */
    public static final String FALLBACK =
            "https://etqwfd.github.io/DeepSeekFeiwu/version.json";

    public static void check(final Activity host, final boolean silentIfLatest) {
        new Thread(() -> {
            String tag = "", notes = "", apk = "";
            try {
                JsonObject o = fetchRelease(URL);
                tag = o.has("tag_name") ? o.get("tag_name").getAsString() : "";
                notes = o.has("body") && !o.get("body").isJsonNull()
                        ? o.get("body").getAsString() : "";
                if (o.has("assets") && o.get("assets").isJsonArray()) {
                    for (com.google.gson.JsonElement e : o.getAsJsonArray("assets")) {
                        if (!e.isJsonObject()) continue;
                        JsonObject a = e.getAsJsonObject();
                        String n = a.has("name") ? a.get("name").getAsString() : "";
                        if (n.toLowerCase(java.util.Locale.ROOT).endsWith(".apk")) {
                            apk = a.has("browser_download_url")
                                    ? a.get("browser_download_url").getAsString() : "";
                            break;
                        }
                    }
                }
            } catch (Throwable apiError) {
                AppLog.w("Update", "GitHub API failed, fallback to Pages: " + apiError.getMessage());
            }
            if (tag.isEmpty() || apk.isEmpty()) {
                try {
                    JsonObject o = fetchRelease(FALLBACK);
                    tag = opt(o, "tag");
                    if (tag.isEmpty()) tag = opt(o, "version");
                    notes = opt(o, "notes");
                    apk = opt(o, "apk");
                } catch (Throwable fallbackError) {
                    AppLog.w("Update", "fallback failed " + fallbackError.getMessage());
                }
            }
            final String fTag = tag, fNotes = notes, fApk = apk;
            host.runOnUiThread(() -> {
                if (fTag == null || fTag.trim().isEmpty()) {
                    if (!silentIfLatest) ToastUtil.show(host, "update_check_fail");
                    return;
                }
                if (sameVersion(host, fTag)) {
                    if (!silentIfLatest) {
                        ToastUtil.showFmt(host, "update_latest", versionName(host));
                    }
                    return;
                }
                showUpdateDialog(host, fTag, fApk, fNotes, false);
            });
        }, "update-check").start();
    }

    private static JsonObject fetchRelease(String url) throws Exception {
        okhttp3.OkHttpClient client = new okhttp3.OkHttpClient.Builder()
                .connectTimeout(15, java.util.concurrent.TimeUnit.SECONDS)
                .readTimeout(20, java.util.concurrent.TimeUnit.SECONDS)
                .build();
        okhttp3.Request req = new okhttp3.Request.Builder()
                .url(url)
                .header("Accept", "application/vnd.github+json")
                .header("User-Agent", "DeepSeekFeiwu-Android")
                .build();
        try (okhttp3.Response resp = client.newCall(req).execute()) {
            if (!resp.isSuccessful() || resp.body() == null) {
                throw new Exception("HTTP " + resp.code());
            }
            return com.google.gson.JsonParser.parseString(resp.body().string()).getAsJsonObject();
        }
    }

    private static String opt(JsonObject o, String k) {
        try {
            return o != null && o.has(k) && !o.get(k).isJsonNull() ? o.get(k).getAsString() : "";
        } catch (Throwable ignored) {
            return "";
        }
    }

    private static boolean sameVersion(Context c, String tag) {
        String cur = versionName(c);
        String a = digits(cur), b = digits(tag);
        if (a.isEmpty() || b.isEmpty()) return false;
        return a.equals(b);
    }

    private static String digits(String s) {
        if (s == null) return "";
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("(\\d+\\.\\d+(?:\\.\\d+)?)").matcher(s);
        return m.find() ? m.group(1) : "";
    }

    private static int versionCode(Context c) {
        try {
            return c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionCode;
        } catch (Exception e) {
            return -1;
        }
    }

    private static String versionName(Context c) {
        try {
            return c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionName;
        } catch (Exception e) {
            return "";
        }
    }

    private static int dp(Context c, int v) {
        return Math.round(c.getResources().getDisplayMetrics().density * v);
    }

    /** 更新提示对话框（含更新说明） */
    private static void showUpdateDialog(final Activity host, final String latest,
                                         final String url, final String changelog,
                                         final boolean force) {
        LinearLayout content = new LinearLayout(host);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setBackground(ContextCompat.getDrawable(host, R.drawable.dialog_bg));
        content.setPadding(dp(host, 20), dp(host, 16), dp(host, 20), dp(host, 12));

        TextView title = new TextView(host);
        title.setText(T.fmt(host, "update_found_title", latest));
        title.setTextColor(ContextCompat.getColor(host, R.color.text_primary));
        title.setTextSize(16);
        title.setTypeface(null, android.graphics.Typeface.BOLD);
        content.addView(title);

        TextView msg = new TextView(host);
        String body = T.fmt(host, "update_found_body", versionName(host));
        String notes = changelog == null ? "" : changelog.trim();
        // Release 说明可能非常长：只保留前 1600 字，并放进固定高度可滚动区域，
        // 保证“立即更新”按钮始终在屏幕内、可点击。
        if (notes.length() > 1600) notes = notes.substring(0, 1600) + "…";
        if (!notes.isEmpty()) body = body + "\n\n" + notes;
        msg.setText(body);
        msg.setTextColor(ContextCompat.getColor(host, R.color.text_secondary));
        msg.setTextSize(14);
        msg.setLineSpacing(dp(host, 3), 1.0f);
        msg.setTextIsSelectable(true);
        android.widget.ScrollView scroll = new android.widget.ScrollView(host);
        scroll.setVerticalScrollBarEnabled(true);
        scroll.addView(msg);
        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                Math.min(dp(host, 360),
                        Math.round(host.getResources().getDisplayMetrics().heightPixels * 0.48f)));
        mlp.topMargin = dp(host, 10);
        content.addView(scroll, mlp);

        LinearLayout btns = new LinearLayout(host);
        btns.setOrientation(LinearLayout.HORIZONTAL);
        btns.setGravity(Gravity.END);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        blp.topMargin = dp(host, 6);
        content.addView(btns, blp);

        if (!force) {
            TextView skip = new TextView(host);
            skip.setText(T.get(host, "update_skip"));
            skip.setTextColor(ContextCompat.getColor(host, R.color.text_secondary));
            skip.setTextSize(14);
            skip.setPadding(dp(host, 12), dp(host, 10), dp(host, 12), dp(host, 10));
            btns.addView(skip);
        }
        TextView go = new TextView(host);
        go.setText(T.get(host, "update_go"));
        go.setTextColor(ContextCompat.getColor(host, R.color.primary));
        go.setTextSize(14);
        go.setTypeface(null, android.graphics.Typeface.BOLD);
        go.setPadding(dp(host, 16), dp(host, 10), dp(host, 4), dp(host, 10));
        btns.addView(go);

        final Dialog d = new Dialog(host);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        d.setContentView(content);
        Window w = d.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT));
            w.setLayout((int) Math.min(host.getResources().getDimensionPixelSize(R.dimen.dialog_max_width),
                            host.getResources().getDisplayMetrics().widthPixels - dp(host, 32)),
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            w.setGravity(Gravity.CENTER);
        }
        Motion.enterDialog(d, host);
        d.setCanceledOnTouchOutside(!force);
        d.setCancelable(!force);

        if (!force) {
            ((TextView) btns.getChildAt(0)).setOnClickListener(v -> d.dismiss());
        }
        go.setOnClickListener(v -> {
            if (url == null || url.isEmpty()) {
                ToastUtil.show(host, "update_no_link");
                return;
            }
            d.dismiss();
            try {
                host.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
            } catch (Exception e) {
                ToastUtil.show(host, "update_link_fail");
            }
        });
        d.show();
        // 按钮永远在滚动区外，且弹窗最大高度受控。
        if (w != null) {
            w.setLayout((int) Math.min(host.getResources().getDimensionPixelSize(R.dimen.dialog_max_width),
                            host.getResources().getDisplayMetrics().widthPixels - dp(host, 32)),
                    ViewGroup.LayoutParams.WRAP_CONTENT);
        }
    }
}
