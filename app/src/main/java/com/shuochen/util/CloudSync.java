package com.shuochen.util;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Base64;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.shuochen.BuildConfig;
import com.shuochen.local.LocalStore;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

import javax.crypto.Cipher;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.PBEKeySpec;
import javax.crypto.spec.SecretKeySpec;

import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;

/**
 * 方案 A：客户端加密 + GitHub 私有仓库。
 *
 * - 账号目录：user/<sha256(email)>/
 * - profile.json 明文保存 salt / verifier，不含密码
 * - chats.enc / ai.enc 用 PBKDF2(password) 派生密钥做 AES-GCM 加密
 * - 仓库 Token 由本机构建参数注入，不进入公开源码
 *
 * 风险：Token 被逆向提取后可删除仓库数据；但聊天/图片内容因加密不可读。
 */
public final class CloudSync {

    private static final String PREFS = "cloud_sync";
    private static final String K_EMAIL = "email";
    private static final String K_HASH = "hash";
    private static final String K_KEY = "key";
    private static final String K_LAST = "last_sync";
    private static final MediaType JSON = MediaType.parse("application/json; charset=utf-8");
    private static final OkHttpClient HTTP = new OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .writeTimeout(90, TimeUnit.SECONDS)
            .build();
    private static final ScheduledExecutorService SYNC = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "cloud-sync");
        t.setDaemon(true);
        return t;
    });
    private static volatile long pendingAt = 0L;

    private CloudSync() {}

    public static class Result {
        public boolean isNew;
        public String email;
        public int conversations;
    }

    private static SharedPreferences sp(Context c) {
        return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public static boolean isConfigured() {
        return BuildConfig.CLOUD_GITHUB_TOKEN != null && !BuildConfig.CLOUD_GITHUB_TOKEN.trim().isEmpty();
    }

    public static boolean isLoggedIn(Context c) {
        return !sp(c).getString(K_EMAIL, "").isEmpty() && !sp(c).getString(K_KEY, "").isEmpty();
    }

    public static String email(Context c) {
        return sp(c).getString(K_EMAIL, "");
    }

    public static String status(Context c) {
        if (!isConfigured()) return "未配置云仓库";
        if (!isLoggedIn(c)) return "未登录";
        return email(c);
    }

    public static String lastSyncText(Context c) {
        long t = sp(c).getLong(K_LAST, 0);
        if (t <= 0) return "尚未同步";
        return new java.text.SimpleDateFormat("MM-dd HH:mm", java.util.Locale.CHINA).format(new java.util.Date(t));
    }

    public static void logout(Context c) {
        sp(c).edit().clear().apply();
    }

    /** 登录；不存在则自动注册。网络与加解密都在当前线程执行，调用方需放在后台线程。 */
    public static Result loginOrRegister(Context c, String email, String password) throws Exception {
        if (!isConfigured()) throw new Exception("云仓库令牌未配置");
        email = email == null ? "" : email.trim().toLowerCase(java.util.Locale.ROOT);
        password = password == null ? "" : password;
        if (!email.matches("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$")) throw new Exception("邮箱格式不正确");
        if (password.length() < 6) throw new Exception("密码至少 6 位");
        if (BuildConfig.CLOUD_GITHUB_TOKEN.trim().isEmpty()) throw new Exception("云仓库令牌未配置");

        String hash = sha256Hex(email);
        String dir = "user/" + hash + "/";
        String profileText = getText(dir + "profile.json");
        JsonObject profile = (profileText == null || profileText.trim().isEmpty())
                ? null : JsonParser.parseString(profileText).getAsJsonObject();
        Result r = new Result();
        r.email = email;
        if (profile == null) {
            register(c, email, password, hash, dir);
            r.isNew = true;
        } else {
            String salt = opt(profile, "salt");
            String verifier = opt(profile, "verifier");
            if (salt.isEmpty() || verifier.isEmpty()) throw new Exception("云端账号资料损坏");
            if (!sha256Hex(salt + ":" + password).equals(verifier)) throw new Exception("密码不正确");
            byte[] key = deriveKey(password, Base64.decode(salt, Base64.DEFAULT));
            sp(c).edit().putString(K_EMAIL, email).putString(K_HASH, hash)
                    .putString(K_KEY, Base64.encodeToString(key, Base64.NO_WRAP)).apply();
            // 先用云端快照恢复；云端为空才把本机数据推上去
            String encChats = getText(dir + "chats.enc");
            if (encChats != null && !encChats.trim().isEmpty()) {
                String chats = decrypt(encChats, key);
                if (chats != null && !chats.trim().isEmpty()) {
                    LocalStore.get(c).replaceCloudJson(chats);
                }
            } else {
                putText(c, dir + "chats.enc", encrypt(LocalStore.get(c).exportCloudJson(), key), "init chats");
            }
            String encAi = getText(dir + "ai.enc");
            if (encAi != null && !encAi.trim().isEmpty()) applyAi(c, decrypt(encAi, key));
            else syncAi(c, key, dir);
        }
        r.conversations = LocalStore.get(c).listConversations().size();
        sp(c).edit().putLong(K_LAST, System.currentTimeMillis()).apply();
        return r;
    }

    private static void register(Context c, String email, String password, String hash, String dir) throws Exception {
        SecureRandom rnd = new SecureRandom();
        byte[] salt = new byte[16];
        rnd.nextBytes(salt);
        byte[] key = deriveKey(password, salt);
        JsonObject profile = new JsonObject();
        profile.addProperty("email", email);
        profile.addProperty("email_masked", mask(email));
        profile.addProperty("salt", Base64.encodeToString(salt, Base64.NO_WRAP));
        profile.addProperty("verifier", sha256Hex(Base64.encodeToString(salt, Base64.NO_WRAP) + ":" + password));
        profile.addProperty("created_at", System.currentTimeMillis());
        profile.addProperty("plan", "normal");
        profile.addProperty("version", 1);
        putText(c, dir + "profile.json", profile.toString(), "create user " + hash.substring(0, 8));
        putText(c, dir + "chats.enc", encrypt(LocalStore.get(c).exportCloudJson(), key), "init chats");
        syncAi(c, key, dir);
        sp(c).edit().putString(K_EMAIL, email).putString(K_HASH, hash)
                .putString(K_KEY, Base64.encodeToString(key, Base64.NO_WRAP)).apply();
    }

    /** 手动/定时把本机数据推送到云端。 */
    public static void syncNow(Context c) throws Exception {
        if (!isLoggedIn(c) || !isConfigured()) return;
        byte[] key = currentKey(c);
        String hash = sp(c).getString(K_HASH, "");
        if (key == null || hash.isEmpty()) throw new Exception("尚未登录");
        String dir = "user/" + hash + "/";
        String chats = LocalStore.get(c).exportCloudJson();
        putText(c, dir + "chats.enc", encrypt(chats, key), "sync chats");
        syncAi(c, key, dir);
        sp(c).edit().putLong(K_LAST, System.currentTimeMillis()).apply();
    }

    /** 聊天/删除/导入后调用；2 秒合并，避免每个 token 都打 GitHub。 */
    public static void requestSync(Context c) {
        if (!isLoggedIn(c) || !isConfigured()) return;
        pendingAt = System.currentTimeMillis();
        final Context app = c.getApplicationContext();
        SYNC.schedule(() -> {
            try {
                // 只让最后一次请求真正执行
                if (System.currentTimeMillis() - pendingAt < 1500) return;
                syncNow(app);
            } catch (Throwable ignored) {
            }
        }, 2, TimeUnit.SECONDS);
    }

    private static void syncAi(Context c, byte[] key, String dir) throws Exception {
        JsonObject ai = new JsonObject();
        ai.addProperty("version", 1);
        ai.addProperty("base_url", Config.getApiBase(c));
        ai.addProperty("model", Config.getModel(c));
        ai.addProperty("api_key", Config.getApiKey(c));
        ai.addProperty("source", "user");
        ai.addProperty("builtin_model", BuildConfig.BUILTIN_AI_MODEL);
        putText(c, dir + "ai.enc", encrypt(ai.toString(), key), "sync ai");
    }

    private static void applyAi(Context c, String json) {
        if (json == null || json.trim().isEmpty()) return;
        try {
            JsonObject o = JsonParser.parseString(json).getAsJsonObject();
            String base = opt(o, "base_url");
            String key = opt(o, "api_key");
            String model = opt(o, "model");
            if (!base.isEmpty()) Config.setApiBase(c, base);
            if (!key.isEmpty()) Config.setApiKey(c, key);
            if (!model.isEmpty()) Config.setModel(c, model);
        } catch (Throwable ignored) {
        }
    }

    private static byte[] currentKey(Context c) {
        String b = sp(c).getString(K_KEY, "");
        if (b.isEmpty()) return null;
        try {
            return Base64.decode(b, Base64.NO_WRAP);
        } catch (Throwable t) {
            return null;
        }
    }

    private static byte[] deriveKey(String password, byte[] salt) throws Exception {
        PBEKeySpec spec = new PBEKeySpec(password.toCharArray(), salt, 120_000, 256);
        SecretKeyFactory f = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256");
        byte[] k = f.generateSecret(spec).getEncoded();
        spec.clearPassword();
        return k;
    }

    private static String encrypt(String plain, byte[] key) throws Exception {
        byte[] iv = new byte[12];
        new SecureRandom().nextBytes(iv);
        Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(key, "AES"), new GCMParameterSpec(128, iv));
        byte[] data = c.doFinal(plain.getBytes(StandardCharsets.UTF_8));
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(iv);
        out.write(data);
        return Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP);
    }

    private static String decrypt(String enc, byte[] key) throws Exception {
        byte[] all = Base64.decode(enc, Base64.DEFAULT);
        if (all.length < 13) return "";
        byte[] iv = java.util.Arrays.copyOfRange(all, 0, 12);
        byte[] data = java.util.Arrays.copyOfRange(all, 12, all.length);
        Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.DECRYPT_MODE, new SecretKeySpec(key, "AES"), new GCMParameterSpec(128, iv));
        return new String(c.doFinal(data), StandardCharsets.UTF_8);
    }

    private static String apiUrl(String path) {
        return "https://api.github.com/repos/" + BuildConfig.CLOUD_REPO_OWNER + "/"
                + BuildConfig.CLOUD_REPO_NAME + "/contents/" + encodePath(path);
    }

    private static String encodePath(String path) {
        StringBuilder out = new StringBuilder();
        for (String seg : path.split("/")) {
            if (out.length() > 0) out.append('/');
            out.append(android.net.Uri.encode(seg));
        }
        return out.toString();
    }

    private static String getText(String path) throws Exception {
        JsonObject o = getJson(path);
        if (o == null) return null;
        String content = opt(o, "content").replace("\n", "").replace("\r", "");
        if (content.isEmpty()) return "";
        return new String(Base64.decode(content, Base64.DEFAULT), StandardCharsets.UTF_8);
    }

    private static JsonObject getJson(String path) throws Exception {
        Request req = new Request.Builder().url(apiUrl(path))
                .header("Authorization", "Bearer " + BuildConfig.CLOUD_GITHUB_TOKEN)
                .header("Accept", "application/vnd.github+json")
                .header("User-Agent", "DeepSeekFeiwu-Android")
                .get().build();
        try (Response resp = HTTP.newCall(req).execute()) {
            if (resp.code() == 404) return null;
            if (!resp.isSuccessful() || resp.body() == null) {
                String s = resp.body() == null ? "" : resp.body().string();
                throw new Exception("云仓库读取失败 HTTP " + resp.code() + (s.isEmpty() ? "" : "：" + brief(s)));
            }
            return JsonParser.parseString(resp.body().string()).getAsJsonObject();
        }
    }

    private static void putText(Context c, String path, String text, String message) throws Exception {
        JsonObject body = new JsonObject();
        body.addProperty("message", message);
        body.addProperty("content", Base64.encodeToString(text.getBytes(StandardCharsets.UTF_8), Base64.NO_WRAP));
        body.addProperty("branch", "main");
        JsonObject old = getJson(path);
        if (old != null && old.has("sha")) body.addProperty("sha", old.get("sha").getAsString());
        Request req = new Request.Builder().url(apiUrl(path))
                .header("Authorization", "Bearer " + BuildConfig.CLOUD_GITHUB_TOKEN)
                .header("Accept", "application/vnd.github+json")
                .header("User-Agent", "DeepSeekFeiwu-Android")
                .put(RequestBody.create(JSON, body.toString())).build();
        try (Response resp = HTTP.newCall(req).execute()) {
            if (!resp.isSuccessful()) {
                String s = resp.body() == null ? "" : resp.body().string();
                throw new Exception("云仓库写入失败 HTTP " + resp.code() + (s.isEmpty() ? "" : "：" + brief(s)));
            }
        }
    }

    private static String opt(JsonObject o, String k) {
        try {
            return o != null && o.has(k) && !o.get(k).isJsonNull() ? o.get(k).getAsString() : "";
        } catch (Throwable t) {
            return "";
        }
    }

    private static String brief(String s) {
        if (s == null) return "";
        s = s.replace("\n", " ").trim();
        return s.length() > 180 ? s.substring(0, 180) : s;
    }

    private static String mask(String email) {
        int at = email.indexOf('@');
        if (at <= 1) return "***" + (at >= 0 ? email.substring(at) : "");
        return email.charAt(0) + "***" + email.substring(at);
    }

    private static String sha256Hex(String s) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        byte[] d = md.digest(s.getBytes(StandardCharsets.UTF_8));
        StringBuilder sb = new StringBuilder();
        for (byte b : d) sb.append(String.format("%02x", b));
        return sb.toString();
    }
}
