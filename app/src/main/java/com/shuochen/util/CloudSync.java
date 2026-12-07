package com.shuochen.util;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Base64;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.shuochen.BuildConfig;
import com.shuochen.local.LocalStore;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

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
 * 云同步：GitHub 私有仓库 + 客户端 AES-GCM。
 *
 * 账号目录：user/<sha256(email)>/
 * profile.json：明文账号信息（邮箱、salt、校验值、注销冷静期），方便管理员看清是谁的账号。
 * accounts.json：明文总索引，列出邮箱与目录，不再需要猜 hash。
 * chats.enc / ai.enc：聊天与 AI 配置仍然加密，避免 Token 泄露后聊天和 API Key 被直读。
 * avatar.jpg：用户头像原图，换设备可恢复。
 */
public final class CloudSync {

    public static final long DELETE_COOL_MS = 7L * 24 * 60 * 60 * 1000;

    private static final String PREFS = "cloud_sync";
    private static final String PREFS_LOCAL = "account_local";
    private static final String K_LOCAL_HASH = "hash";
    private static final String K_EMAIL = "email";
    private static final String K_HASH = "hash";
    private static final String K_KEY = "key";
    private static final String K_LAST = "last_sync";
    private static final String K_DELETE_DUE = "delete_due";
    private static final String K_NAME = "name";
    private static final MediaType JSON = MediaType.parse("application/json; charset=utf-8");
    private static final OkHttpClient HTTP = new OkHttpClient.Builder()
            // 登录/同步必须有明确上限：旧版 30s connect + 120s read + 3 次重试，
            // 弱网下按钮会永远停在“登录中”，用户只能杀进程。
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(35, TimeUnit.SECONDS)
            .writeTimeout(60, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build();
    private static final ScheduledExecutorService SYNC = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "cloud-sync");
        t.setDaemon(true);
        return t;
    });
    private static volatile long pendingAt = 0L;
    private static final AtomicBoolean SYNCING = new AtomicBoolean(false);

    private CloudSync() {}

    public static class Result {
        public boolean isNew;
        public String email;
        public int conversations;
    }

    /** 登录阶段回调：true=检测到新账号，正在注册；false=老账号，正在校验密码。 */
    public interface ModeListener {
        void onMode(boolean isNew);
    }

    private static SharedPreferences sp(Context c) {
        return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public static boolean isConfigured() {
        return TokenVault.hasGithubToken();
    }

    public static boolean isLoggedIn(Context c) {
        return !sp(c).getString(K_EMAIL, "").isEmpty() && !sp(c).getString(K_KEY, "").isEmpty();
    }

    public static String email(Context c) {
        return sp(c).getString(K_EMAIL, "");
    }

    /** 账号名称：新用户默认“deepseek废物_第N个用户”，可修改。 */
    public static String name(Context c) {
        String n = sp(c).getString(K_NAME, "");
        if (n == null) n = "";
        n = n.trim();
        if (!n.isEmpty()) return n;
        String e = email(c);
        if (e == null || e.isEmpty()) return "你";
        int at = e.indexOf('@');
        String fallback = at > 0 ? e.substring(0, at) : e;
        fallback = fallback.trim();
        return fallback.isEmpty() ? "你" : fallback;
    }

    /** 供 AI 称呼的名字；与账号名称一致。 */
    public static String displayName(Context c) {
        return name(c);
    }

    /** 修改账号名称，并立即写入云端 profile/index。 */
    public static void rename(Context c, String newName) throws Exception {
        requireLogin(c);
        String n = newName == null ? "" : newName.replace("\r", " ").replace("\n", " ").trim();
        if (n.isEmpty()) throw new Exception("名称不能为空");
        if (n.length() > 24) throw new Exception("名称最多 24 个字符");
        String dir = userDir(c);
        JsonObject p = readProfile(c, dir);
        p.addProperty("name", n);
        p.addProperty("name_updated_at", System.currentTimeMillis());
        putText(c, dir + "profile.json", p.toString(), "rename account");
        sp(c).edit().putString(K_NAME, n).apply();
        try { upsertIndex(c, email(c), sp(c).getString(K_HASH, ""), deleteDue(c)); }
        catch (Throwable ignored) { }
    }

    /** 账号在 accounts.json 里的序号，用于默认名称；找不到返回 1。 */
    private static int indexPosition(String email) throws Exception {
        String text = getText("accounts.json");
        if (text == null || text.trim().isEmpty()) return 1;
        try {
            JsonElement e = JsonParser.parseString(text);
            if (!e.isJsonArray()) return 1;
            JsonArray arr = e.getAsJsonArray();
            for (int i = 0; i < arr.size(); i++) {
                if (arr.get(i).isJsonObject()
                        && email.equalsIgnoreCase(opt(arr.get(i).getAsJsonObject(), "email"))) {
                    return i + 1;
                }
            }
            return arr.size() + 1;
        } catch (Throwable ignored) {
            return 1;
        }
    }

    public static String status(Context c) {
        if (!isConfigured()) return "未配置云仓库";
        if (!isLoggedIn(c)) return "未登录";
        if (isDeletePending(c)) return email(c) + " · 注销冷静期";
        return email(c);
    }

    public static String lastSyncText(Context c) {
        long t = sp(c).getLong(K_LAST, 0);
        if (t <= 0) return "尚未同步";
        return new java.text.SimpleDateFormat("MM-dd HH:mm", java.util.Locale.CHINA).format(new java.util.Date(t));
    }

    public static boolean isDeletePending(Context c) {
        return deleteDue(c) > 0;
    }

    /** 注销冷静期内禁止使用 AI；取消注销后解除。 */
    public static boolean isAiBlocked(Context c) {
        return isDeletePending(c);
    }

    public static String aiBlockedText(Context c) {
        return "你的账号正在注销冷静期，暂时不能使用 AI。\n\n请到「设置 → 账户与云同步」点击「取消注销」，取消后即可继续使用。";
    }

    public static long deleteDue(Context c) {
        return sp(c).getLong(K_DELETE_DUE, 0);
    }

    /** 注销冷静期文案；空字符串表示没有申请注销。 */
    public static String deleteStatusText(Context c) {
        long due = deleteDue(c);
        if (due <= 0) return "";
        long left = due - System.currentTimeMillis();
        if (left <= 0) return "冷静期已结束，下次联网将删除云端账号";
        long days = left / (24L * 60 * 60 * 1000);
        long hours = (left / (60L * 60 * 1000)) % 24;
        if (days > 0) return "注销冷静期：" + days + " 天 " + hours + " 小时后删除";
        return "注销冷静期：" + Math.max(1, hours) + " 小时后删除";
    }

    public static void logout(Context c) {
        // 记住本机数据属于哪个账号；换账号登录时清掉旧数据，避免串号。
        try {
            c.getSharedPreferences(PREFS_LOCAL, Context.MODE_PRIVATE).edit()
                    .putString(K_LOCAL_HASH, sp(c).getString(K_HASH, "")).apply();
        } catch (Throwable ignored) { }
        // 退出时清掉本机头像，避免下一个账号登录后短暂看到上一个账号的头像。
        try { Config.setAvatar(c, ""); } catch (Throwable ignored) { }
        sp(c).edit().clear().apply();
    }

    private static void clearLocalForAccountSwitch(Context c) {
        try {
            LocalStore.get(c).replaceCloudJson("{\"version\":1,\"folders\":[],\"conversations\":[]}");
        } catch (Throwable ignored) { }
        try {
            Config.setApiBase(c, "");
            Config.setApiKey(c, "");
            Config.setModel(c, "");
            Config.setAvatar(c, "");
        } catch (Throwable ignored) { }
    }

    private static boolean ownerDiff(Context c, String hash) {
        String old = c.getSharedPreferences(PREFS_LOCAL, Context.MODE_PRIVATE)
                .getString(K_LOCAL_HASH, "");
        return old != null && !old.isEmpty() && !old.equals(hash);
    }

    private static void rememberOwner(Context c, String hash) {
        try {
            c.getSharedPreferences(PREFS_LOCAL, Context.MODE_PRIVATE).edit()
                    .putString(K_LOCAL_HASH, hash).apply();
        } catch (Throwable ignored) { }
    }

    /** 登录；不存在则自动注册。网络与加解密都在当前线程执行，调用方需放在后台线程。 */
    public static Result loginOrRegister(Context c, String email, String password) throws Exception {
        return loginOrRegister(c, email, password, null);
    }

    /** 登录/注册；onMode 会在确定“新账号/老账号”后立即回调，用于弹窗标题切换。 */
    public static Result loginOrRegister(Context c, String email, String password,
                                         ModeListener onMode) throws Exception {
        if (!isConfigured()) throw new Exception("云仓库令牌未配置");
        email = email == null ? "" : email.trim().toLowerCase(java.util.Locale.ROOT);
        password = password == null ? "" : password;
        if (!email.matches("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$")) throw new Exception("邮箱格式不正确");
        if (password.length() < 6) throw new Exception("密码至少 6 位");
        if (TokenVault.githubToken().isEmpty()) throw new Exception("云仓库令牌未配置");

        String hash = sha256Hex(email);
        String dir = "user/" + hash + "/";
        String profileText = getText(dir + "profile.json");
        JsonObject profile = (profileText == null || profileText.trim().isEmpty())
                ? null : JsonParser.parseString(profileText).getAsJsonObject();
        Result r = new Result();
        r.email = email;
        if (profile == null) {
            // 防止网络抖动/索引可见但资料暂时读不到时，误把老账号注册成新号。
            if (indexHasEmail(email)) {
                throw new Exception("检测到该邮箱已注册，但云端资料暂时读取失败，请稍后重试，不要重新注册");
            }
            if (onMode != null) onMode.onMode(true);
            // 新账号从空白数据开始，避免把上一台设备/上一个账号的聊天带给新用户。
            clearLocalForAccountSwitch(c);
            register(c, email, password, hash, dir);
            r.isNew = true;
        } else {
            if (onMode != null) onMode.onMode(false);
            String salt = opt(profile, "salt");
            String verifier = opt(profile, "verifier");
            if (salt.isEmpty() || verifier.isEmpty()) throw new Exception("云端账号资料损坏");
            if (!sha256Hex(salt + ":" + password).equals(verifier)) throw new Exception("密码不正确");
            if (ownerDiff(c, hash)) clearLocalForAccountSwitch(c);

            String cloudName = opt(profile, "name");
            if (cloudName.isEmpty()) {
                cloudName = "deepseek废物_第" + indexPosition(email) + "个用户";
                try {
                    profile.addProperty("name", cloudName);
                    putText(c, dir + "profile.json", profile.toString(), "migrate account name");
                } catch (Throwable ignored) { }
            }
            sp(c).edit().putString(K_NAME, cloudName).apply();
            long due = optLong(profile, "delete_due_at", 0);
            if (due > 0 && System.currentTimeMillis() >= due) {
                deleteUser(c, dir);
                throw new Exception("账号已注销（7 天冷静期已结束）");
            }
            sp(c).edit().putLong(K_DELETE_DUE, due).apply();

            int iter = (int) optLong(profile, "kdf_iter", 120000);
            byte[] key = deriveKey(password, Base64.decode(salt, Base64.DEFAULT), iter);
            sp(c).edit().putString(K_EMAIL, email).putString(K_HASH, hash)
                    .putString(K_KEY, Base64.encodeToString(key, Base64.NO_WRAP)).apply();

            // 登录即恢复：先拉云端快照；云端为空才把本机数据推上去。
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
            else { try { syncAi(c, key, dir); } catch (Throwable ignored) { } }
            applyAvatar(c, dir, profile);
        }
        r.conversations = LocalStore.get(c).listConversations().size();
        rememberOwner(c, hash);
        sp(c).edit().putLong(K_LAST, System.currentTimeMillis()).apply();
        return r;
    }

    private static void register(Context c, String email, String password, String hash, String dir) throws Exception {
        SecureRandom rnd = new SecureRandom();
        byte[] salt = new byte[16];
        rnd.nextBytes(salt);
        int iter = 60000;
        byte[] key = deriveKey(password, salt, iter);
        int seq = indexPosition(email);
        String defaultName = "deepseek废物_第" + seq + "个用户";
        JsonObject profile = new JsonObject();
        profile.addProperty("email", email);
        profile.addProperty("name", defaultName);
        profile.addProperty("email_masked", mask(email));
        profile.addProperty("salt", Base64.encodeToString(salt, Base64.NO_WRAP));
        profile.addProperty("verifier", sha256Hex(Base64.encodeToString(salt, Base64.NO_WRAP) + ":" + password));
        profile.addProperty("kdf_iter", iter);
        profile.addProperty("created_at", System.currentTimeMillis());
        profile.addProperty("plan", "normal");
        profile.addProperty("version", 2);
        putText(c, dir + "profile.json", profile.toString(), "create user " + hash.substring(0, 8));
        putText(c, dir + "chats.enc", encrypt(LocalStore.get(c).exportCloudJson(), key), "init chats");
        try { syncAi(c, key, dir); } catch (Throwable ignored) { }
        try { syncAvatar(c, key, dir); } catch (Throwable ignored) { }
        sp(c).edit().putString(K_NAME, defaultName).apply();
        try { upsertIndex(c, email, hash, 0); } catch (Throwable ignored) { }
        sp(c).edit().putString(K_EMAIL, email).putString(K_HASH, hash)
                .putString(K_KEY, Base64.encodeToString(key, Base64.NO_WRAP))
                .putString(K_NAME, defaultName).apply();
    }

    /** 把本机数据推送到云端。只应在消息完成/删除/导入/手动同步时调用。 */
    public static void syncNow(Context c) throws Exception {
        if (!isLoggedIn(c) || !isConfigured()) return;
        byte[] key = currentKey(c);
        String hash = sp(c).getString(K_HASH, "");
        if (key == null || hash.isEmpty()) throw new Exception("尚未登录");
        String dir = "user/" + hash + "/";
        String chats = LocalStore.get(c).exportCloudJson();
        putText(c, dir + "chats.enc", encrypt(chats, key), "sync chats");
        syncAi(c, key, dir);
        syncAvatar(c, key, dir);
        sp(c).edit().putLong(K_LAST, System.currentTimeMillis()).apply();
    }

    /** 发送完成/删除/导入后调用；2 秒合并，避免每个 token 都打 GitHub。 */
    public static void requestSync(Context c) {
        if (!isLoggedIn(c) || !isConfigured()) return;
        pendingAt = System.currentTimeMillis();
        final Context app = c.getApplicationContext();
        SYNC.schedule(() -> {
            try {
                if (System.currentTimeMillis() - pendingAt < 1500) return;
                if (!SYNCING.compareAndSet(false, true)) return;
                try { syncNow(app); } finally { SYNCING.set(false); }
            } catch (Throwable ignored) {
            }
        }, 2, TimeUnit.SECONDS);
    }

    /** 申请注销：写入 7 天冷静期，不立即删除。 */
    public static void requestDelete(Context c) throws Exception {
        requireLogin(c);
        long now = System.currentTimeMillis();
        long due = now + DELETE_COOL_MS;
        String dir = userDir(c);
        JsonObject p = readProfile(c, dir);
        p.addProperty("delete_requested_at", now);
        p.addProperty("delete_due_at", due);
        putText(c, dir + "profile.json", p.toString(), "request delete");
        sp(c).edit().putLong(K_DELETE_DUE, due).apply();
        upsertIndex(c, email(c), sp(c).getString(K_HASH, ""), due);
    }

    /** 反悔：取消注销。 */
    public static void cancelDelete(Context c) throws Exception {
        requireLogin(c);
        String dir = userDir(c);
        JsonObject p = readProfile(c, dir);
        p.remove("delete_requested_at");
        p.remove("delete_due_at");
        putText(c, dir + "profile.json", p.toString(), "cancel delete");
        sp(c).edit().remove(K_DELETE_DUE).apply();
        upsertIndex(c, email(c), sp(c).getString(K_HASH, ""), 0);
    }

    /** 启动/登录前检查到期注销；返回 true 表示本次已删除账号。 */
    public static boolean checkDeleteDue(Context c) {
        if (!isLoggedIn(c) || deleteDue(c) <= 0) return false;
        if (System.currentTimeMillis() < deleteDue(c)) return false;
        try {
            deleteUser(c, userDir(c));
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    private static void deleteUser(Context c, String dir) throws Exception {
        deletePath(dir + "avatar.jpg");
        deletePath(dir + "ai.enc");
        deletePath(dir + "chats.enc");
        deletePath(dir + "profile.json");
        String hash = sp(c).getString(K_HASH, "");
        removeIndex(c, hash);
        logout(c);
    }

    private static void requireLogin(Context c) throws Exception {
        if (!isLoggedIn(c)) throw new Exception("请先登录");
        if (!isConfigured()) throw new Exception("云仓库令牌未配置");
    }

    private static String userDir(Context c) throws Exception {
        String hash = sp(c).getString(K_HASH, "");
        if (hash.isEmpty()) throw new Exception("尚未登录");
        return "user/" + hash + "/";
    }

    private static JsonObject readProfile(Context c, String dir) throws Exception {
        String text = getText(dir + "profile.json");
        if (text == null || text.trim().isEmpty()) throw new Exception("云端账号资料不存在");
        return JsonParser.parseString(text).getAsJsonObject();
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

    private static void syncAvatar(Context c, byte[] key, String dir) throws Exception {
        String src = Config.getAvatar(c);
        if (src == null) src = "";
        if (src.isEmpty()) {
            deletePath(dir + "avatar.jpg");
            JsonObject p = readProfile(c, dir);
            if (p.has("avatar")) {
                p.remove("avatar");
                putText(c, dir + "profile.json", p.toString(), "clear avatar");
            }
            return;
        }
        if (src.startsWith("http://") || src.startsWith("https://")) {
            JsonObject p = readProfile(c, dir);
            if (src.equals(opt(p, "avatar"))) return;
            p.addProperty("avatar", src);
            putText(c, dir + "profile.json", p.toString(), "sync avatar url");
            return;
        }
        if (src.startsWith("file:")) {
            File f = new File(src.substring(5));
            if (f.isFile() && f.length() > 0 && f.length() <= 2 * 1024 * 1024) {
                byte[] bytes = readFile(f);
                String hash = sha256Hex(Base64.encodeToString(bytes, Base64.NO_WRAP));
                JsonObject p = readProfile(c, dir);
                if (hash.equals(opt(p, "avatar_hash"))) return;
                putBase64(c, dir + "avatar.jpg", Base64.encodeToString(bytes, Base64.NO_WRAP), "sync avatar");
                p.remove("avatar");
                p.addProperty("avatar_hash", hash);
                putText(c, dir + "profile.json", p.toString(), "sync avatar file");
            }
        }
    }

    private static void applyAvatar(Context c, String dir, JsonObject profile) {
        try {
            String url = opt(profile, "avatar");
            if (url.startsWith("http://") || url.startsWith("https://")) {
                Config.setAvatar(c, url);
                return;
            }
            String b64 = getBase64(dir + "avatar.jpg");
            if (b64 == null || b64.isEmpty()) return;
            byte[] bytes = Base64.decode(b64, Base64.DEFAULT);
            File f = new File(c.getFilesDir(), "avatar_cloud.jpg");
            try (FileOutputStream out = new FileOutputStream(f)) { out.write(bytes); }
            Config.setAvatar(c, "file:" + f.getAbsolutePath());
        } catch (Throwable ignored) {
        }
    }

    private static byte[] readFile(File f) throws Exception {
        java.io.FileInputStream in = new java.io.FileInputStream(f);
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) != -1) out.write(buf, 0, n);
            return out.toByteArray();
        } finally { try { in.close(); } catch (Throwable ignored) { } }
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

    private static byte[] deriveKey(String password, byte[] salt, int iter) throws Exception {
        PBEKeySpec spec = new PBEKeySpec(password.toCharArray(), salt, iter, 256);
        SecretKeyFactory f = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256");
        byte[] k = f.generateSecret(spec).getEncoded();
        spec.clearPassword();
        return k;
    }

    private static String encrypt(String plain, byte[] key) throws Exception {
        byte[] iv = new byte[12];
        new SecureRandom().nextBytes(iv);
        // v2：先 gzip 再 AES-GCM，聊天记录里的 JSON/Markdown 通常能缩到 1/3，
        // 避免一多就超过 GitHub Contents API 1MB 内联返回上限。
        ByteArrayOutputStream gz = new ByteArrayOutputStream();
        try (java.util.zip.GZIPOutputStream gzip = new java.util.zip.GZIPOutputStream(gz)) {
            gzip.write(plain.getBytes(StandardCharsets.UTF_8));
        }
        Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(key, "AES"), new GCMParameterSpec(128, iv));
        byte[] data = c.doFinal(gz.toByteArray());
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write('G'); out.write('Z'); out.write('1');
        out.write(iv);
        out.write(data);
        return Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP);
    }

    private static String decrypt(String enc, byte[] key) throws Exception {
        byte[] all = Base64.decode(enc, Base64.DEFAULT);
        boolean gzip = all.length >= 4 && all[0] == 'G' && all[1] == 'Z' && all[2] == '1';
        int off = gzip ? 3 : 0;
        if (all.length - off < 13) return "";
        byte[] iv = java.util.Arrays.copyOfRange(all, off, off + 12);
        byte[] data = java.util.Arrays.copyOfRange(all, off + 12, all.length);
        Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.DECRYPT_MODE, new SecretKeySpec(key, "AES"), new GCMParameterSpec(128, iv));
        byte[] plain = c.doFinal(data);
        if (!gzip) return new String(plain, StandardCharsets.UTF_8);
        try (java.util.zip.GZIPInputStream in = new java.util.zip.GZIPInputStream(
                new java.io.ByteArrayInputStream(plain))) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) != -1) out.write(buf, 0, n);
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        }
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
        String b64 = getBase64(path);
        if (b64 == null || b64.isEmpty()) return b64;
        return new String(Base64.decode(b64, Base64.DEFAULT), StandardCharsets.UTF_8);
    }

    private static String getBase64(String path) throws Exception {
        JsonObject o = getJson(path);
        if (o == null) return null;
        String content = opt(o, "content").replace("\n", "").replace("\r", "");
        if (!content.isEmpty()) return content;
        // GitHub Contents API 对 >1MB 的文件不返回 content，只给 download_url。
        // 旧实现直接返回空字符串，导致 2MB+ 的 chats.enc 永远恢复不了：
        // 换手机后看起来“登录成功但没有历史/图片/头像”，正是这个分支造成的。
        String download = opt(o, "download_url");
        if (download.isEmpty()) return "";
        Request req = new Request.Builder().url(download)
                .header("Authorization", "Bearer " + TokenVault.githubToken())
                .header("Accept", "application/vnd.github+json")
                .header("User-Agent", "DeepSeekFeiwu-Android")
                .get().build();
        try (Response resp = HTTP.newCall(req).execute()) {
            if (!resp.isSuccessful() || resp.body() == null) {
                throw new Exception("云端文件下载失败 HTTP " + resp.code());
            }
            byte[] bytes = resp.body().bytes();
            return Base64.encodeToString(bytes, Base64.NO_WRAP);
        }
    }

    private static JsonObject getJson(String path) throws Exception {
        Exception last = null;
        for (int attempt = 0; attempt < 2; attempt++) {
            Request req = new Request.Builder().url(apiUrl(path))
                    .header("Authorization", "Bearer " + TokenVault.githubToken())
                    .header("Accept", "application/vnd.github+json")
                    .header("User-Agent", "DeepSeekFeiwu-Android")
                    .get().build();
            try (Response resp = HTTP.newCall(req).execute()) {
                if (resp.code() == 404) return null;
                if (!resp.isSuccessful() || resp.body() == null) {
                    String s = resp.body() == null ? "" : resp.body().string();
                    if ((resp.code() == 429 || resp.code() == 502 || resp.code() == 503
                            || resp.code() == 504) && attempt < 2) {
                        last = new Exception("云仓库读取失败 HTTP " + resp.code());
                        Thread.sleep(700L * (attempt + 1));
                        continue;
                    }
                    throw new Exception("云仓库读取失败 HTTP " + resp.code() + (s.isEmpty() ? "" : "：" + brief(s)));
                }
                return JsonParser.parseString(resp.body().string()).getAsJsonObject();
            } catch (java.io.IOException e) {
                last = e;
                if (attempt < 2) {
                    try { Thread.sleep(700L * (attempt + 1)); } catch (InterruptedException ie) {
                        Thread.currentThread().interrupt();
                        throw e;
                    }
                }
            }
        }
        throw new Exception("网络连接失败，已自动重试 3 次：" + (last == null ? "未知错误" : last.getMessage()), last);
    }

    private static void putText(Context c, String path, String text, String message) throws Exception {
        putBase64(c, path, Base64.encodeToString(text.getBytes(StandardCharsets.UTF_8), Base64.NO_WRAP), message);
    }

    private static void putBase64(Context c, String path, String b64, String message) throws Exception {
        JsonObject body = new JsonObject();
        body.addProperty("message", message);
        body.addProperty("content", b64);
        body.addProperty("branch", "main");
        JsonObject old = getJson(path);
        if (old != null && old.has("sha")) body.addProperty("sha", old.get("sha").getAsString());
        Request req = new Request.Builder().url(apiUrl(path))
                .header("Authorization", "Bearer " + TokenVault.githubToken())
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

    private static void deletePath(String path) throws Exception {
        JsonObject o = getJson(path);
        if (o == null || !o.has("sha")) return;
        JsonObject body = new JsonObject();
        body.addProperty("message", "delete " + path);
        body.addProperty("sha", o.get("sha").getAsString());
        body.addProperty("branch", "main");
        Request req = new Request.Builder().url(apiUrl(path))
                .header("Authorization", "Bearer " + TokenVault.githubToken())
                .header("Accept", "application/vnd.github+json")
                .header("User-Agent", "DeepSeekFeiwu-Android")
                .delete(RequestBody.create(JSON, body.toString())).build();
        try (Response resp = HTTP.newCall(req).execute()) {
            if (!resp.isSuccessful() && resp.code() != 404) {
                String s = resp.body() == null ? "" : resp.body().string();
                throw new Exception("云仓库删除失败 HTTP " + resp.code() + (s.isEmpty() ? "" : "：" + brief(s)));
            }
        }
    }

    /** 明文的账号总索引：一眼看到邮箱，而不是只看到 hash 目录。 */
    private static boolean indexHasEmail(String email) throws Exception {
        if (email == null || email.isEmpty()) return false;
        String text = getText("accounts.json");
        if (text == null || text.trim().isEmpty()) return false;
        try {
            JsonElement e = JsonParser.parseString(text);
            if (!e.isJsonArray()) return false;
            for (JsonElement it : e.getAsJsonArray()) {
                if (!it.isJsonObject()) continue;
                if (email.equalsIgnoreCase(opt(it.getAsJsonObject(), "email"))) return true;
            }
        } catch (Throwable ignored) { }
        return false;
    }

    private static void upsertIndex(Context c, String email, String hash, long deleteDue) throws Exception {
        if (email == null || email.isEmpty() || hash == null || hash.isEmpty()) return;
        String text = getText("accounts.json");
        JsonArray arr = new JsonArray();
        if (text != null && !text.trim().isEmpty()) {
            try {
                JsonElement e = JsonParser.parseString(text);
                if (e.isJsonArray()) arr = e.getAsJsonArray();
            } catch (Throwable ignored) { }
        }
        boolean hit = false;
        for (int i = 0; i < arr.size(); i++) {
            if (!arr.get(i).isJsonObject()) continue;
            JsonObject o = arr.get(i).getAsJsonObject();
            if (hash.equals(opt(o, "hash")) || email.equalsIgnoreCase(opt(o, "email"))) {
                o.addProperty("email", email);
                o.addProperty("hash", hash);
                o.addProperty("name", sp(c).getString(K_NAME, ""));
                o.addProperty("updated_at", System.currentTimeMillis());
                o.addProperty("delete_due_at", deleteDue);
                hit = true;
                break;
            }
        }
        if (!hit) {
            JsonObject o = new JsonObject();
            o.addProperty("email", email);
            o.addProperty("hash", hash);
            o.addProperty("name", sp(c).getString(K_NAME, ""));
            o.addProperty("plan", "normal");
            o.addProperty("created_at", System.currentTimeMillis());
            o.addProperty("delete_due_at", deleteDue);
            arr.add(o);
        }
        putText(c, "accounts.json", arr.toString(), "update accounts index");
    }

    private static void removeIndex(Context c, String hash) {
        try {
            String text = getText("accounts.json");
            if (text == null || text.trim().isEmpty()) return;
            JsonElement e = JsonParser.parseString(text);
            if (!e.isJsonArray()) return;
            JsonArray arr = e.getAsJsonArray();
            JsonArray next = new JsonArray();
            for (JsonElement it : arr) {
                if (it.isJsonObject() && hash.equals(opt(it.getAsJsonObject(), "hash"))) continue;
                next.add(it);
            }
            putText(c, "accounts.json", next.toString(), "remove account index");
        } catch (Throwable ignored) { }
    }

    private static String opt(JsonObject o, String k) {
        try {
            return o != null && o.has(k) && !o.get(k).isJsonNull() ? o.get(k).getAsString() : "";
        } catch (Throwable t) {
            return "";
        }
    }

    private static long optLong(JsonObject o, String k, long def) {
        try {
            return o != null && o.has(k) && !o.get(k).isJsonNull() ? o.get(k).getAsLong() : def;
        } catch (Throwable t) {
            return def;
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
