package com.shuochen.util;

import android.content.Context;
import android.content.SharedPreferences;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.util.concurrent.TimeUnit;

import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;

/** GitHub 账号授权：只在本机保存 Personal Access Token，不上传、不写日志。 */
public final class GitHubAuth {
    private static final String SP = "github_auth";
    private static final String K_TOKEN = "token";
    private static final String K_LOGIN = "login";
    private static final String K_NAME = "name";
    private static final String K_AVATAR = "avatar";
    private static final OkHttpClient HTTP = new OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS).readTimeout(20, TimeUnit.SECONDS).build();

    private GitHubAuth() { }

    private static SharedPreferences sp(Context c) {
        return c.getApplicationContext().getSharedPreferences(SP, Context.MODE_PRIVATE);
    }

    public static boolean isAuthorized(Context c) {
        return !token(c).isEmpty();
    }

    public static String token(Context c) {
        String t = sp(c).getString(K_TOKEN, "");
        return t == null ? "" : t.trim();
    }

    public static String login(Context c) {
        String v = sp(c).getString(K_LOGIN, "");
        return v == null ? "" : v;
    }

    public static String name(Context c) {
        String v = sp(c).getString(K_NAME, "");
        return v == null || v.isEmpty() ? login(c) : v;
    }

    public static String avatar(Context c) {
        String v = sp(c).getString(K_AVATAR, "");
        return v == null ? "" : v;
    }

    /** 用 /user 校验 token；成功返回 GitHub 用户 JSON，失败抛异常（不打印 token）。 */
    public static JsonObject verify(String token) throws Exception {
        Request req = new Request.Builder()
                .url("https://api.github.com/user")
                .header("Authorization", "Bearer " + token.trim())
                .header("Accept", "application/vnd.github+json")
                .header("User-Agent", "deepseek-feiwu-v5")
                .build();
        try (Response r = HTTP.newCall(req).execute()) {
            String body = r.body() == null ? "" : r.body().string();
            if (!r.isSuccessful()) throw new Exception("GitHub 返回 HTTP " + r.code());
            return JsonParser.parseString(body).getAsJsonObject();
        }
    }

    public static void save(Context c, String token, JsonObject user) {
        String login = str(user, "login");
        String name = str(user, "name");
        String avatar = str(user, "avatar_url");
        sp(c).edit().putString(K_TOKEN, token.trim()).putString(K_LOGIN, login)
                .putString(K_NAME, name).putString(K_AVATAR, avatar).apply();
    }

    public static void clear(Context c) {
        sp(c).edit().clear().apply();
    }

    private static String str(JsonObject o, String k) {
        try {
            return o != null && o.has(k) && !o.get(k).isJsonNull() ? o.get(k).getAsString() : "";
        } catch (Throwable e) { return ""; }
    }
}
