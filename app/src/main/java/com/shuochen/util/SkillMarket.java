package com.shuochen.util;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import com.shuochen.api.Api;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.util.ArrayList;
import java.util.List;

import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;

import java.util.concurrent.TimeUnit;

/** 公开技能市场：GitHub 仓库 ETQWFD/deepseek-feiwu-v1-skills 的 index.json。 */
public final class SkillMarket {

    public static final String OWNER = "ETQWFD";
    public static final String REPO = "deepseek-feiwu-v1-skills";
    /** 固定到本次发布的提交，避免 jsDelivr 的 main 分支缓存继续返回只有 4 个技能的旧索引 */
    public static final String REVISION = "3f51ead3a43fc9ab09291c841abf4a62ffb92b04";
    public static final String INDEX_URL =
            "https://raw.githubusercontent.com/" + OWNER + "/" + REPO + "/main/index.json";
    /** 国内网络对 raw.githubusercontent.com 不稳定，按顺序尝试镜像。 */
    public static final String[] INDEX_URLS = new String[]{
            "https://cdn.jsdelivr.net/gh/" + OWNER + "/" + REPO + "@" + REVISION + "/index.json",
            INDEX_URL,
            "https://fastly.jsdelivr.net/gh/" + OWNER + "/" + REPO + "@" + REVISION + "/index.json"
    };
    public static final String RAW_BASE =
            "https://raw.githubusercontent.com/" + OWNER + "/" + REPO + "/main/";
    public static final String REPO_URL = "https://github.com/" + OWNER + "/" + REPO;

    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    /** 技能下载专用：不能复用聊天 SSE 的无限 readTimeout，否则市场加载会一直转圈 */
    private static final OkHttpClient CLIENT = Api.CLIENT.newBuilder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .build();


    private SkillMarket() {}

    public static final class Item {
        public String id = "";
        public String name = "";
        public String desc = "";
        public String author = "";
        public String icon = "";
        public String version = "";
        public String path = "";
        /** 可选：技能压缩包路径（优先于单文件 path） */
        public String zip = "";
        public String manual = "";
        public String license = "";
        public String category = "";
    }

    public interface Cb {
        void onOk(List<Item> items);
        void onErr(String msg);
    }

    public static void load(Context c, Cb cb) {
        new Thread(() -> loadAt(c, 0, cb), "skill-market").start();
    }

    private static void loadAt(final Context context, final int idx, final Cb cb) {
        if (idx >= INDEX_URLS.length) {
            List<Item> builtin = loadBuiltin(context);
            if (!builtin.isEmpty()) {
                MAIN.post(() -> cb.onOk(builtin));
            } else {
                MAIN.post(() -> cb.onErr("GitHub 与镜像均不可达"));
            }
            return;
        }
        try {
            Request req = new Request.Builder().url(INDEX_URLS[idx])
                    .header("User-Agent", "deepseek-feiwu-v1").get().build();
            try (Response r = CLIENT.newCall(req).execute()) {
                if (!r.isSuccessful() || r.body() == null) {
                    loadAt(context, idx + 1, cb);
                    return;
                }
                JsonObject o = JsonParser.parseString(r.body().string()).getAsJsonObject();
                List<Item> out = new ArrayList<>();
                if (o.has("skills") && o.get("skills").isJsonArray()) {
                    JsonArray arr = o.getAsJsonArray("skills");
                    for (JsonElement e : arr) {
                        if (!e.isJsonObject()) continue;
                        JsonObject j = e.getAsJsonObject();
                        Item it = new Item();
                        it.id = str(j, "id");
                        it.name = str(j, "name");
                        it.desc = str(j, "desc");
                        it.author = str(j, "author");
                        it.icon = str(j, "icon");
                        it.version = str(j, "version");
                        it.path = str(j, "path");
                        it.zip = str(j, "zip");
                        it.manual = str(j, "manual");
                        it.license = str(j, "license");
                        it.category = str(j, "category");
                        if (!it.name.isEmpty() && (!it.path.isEmpty() || !it.zip.isEmpty())) out.add(it);
                    }
                }
                if (out.isEmpty()) {
                    loadAt(context, idx + 1, cb);
                    return;
                }
                // 云端可能还返回旧索引（只有 4 个）。与 APK 内置目录合并，保证 20 个技能都显示。
                List<Item> builtin = loadBuiltin(context);
                // 云端索引里的中文名会覆盖本地化名称：同 id 时以内置的多语言条目为准
                for (Item rr : out) {
                    for (Item b : builtin) {
                        if (rr.id.equals(b.id)) {
                            rr.name = b.name;
                            rr.desc = b.desc;
                            rr.category = b.category;
                            break;
                        }
                    }
                }
                for (Item b : builtin) {
                    boolean dup = false;
                    for (Item rr : out) {
                        if (rr.id.equals(b.id) || rr.name.equals(b.name)) { dup = true; break; }
                    }
                    if (!dup) out.add(b);
                }
                MAIN.post(() -> cb.onOk(out));
            }
        } catch (Throwable t) {
            loadAt(context, idx + 1, cb);
        }
    }

    public static void install(Context c, Item item, SkillImporter.Cb cb) {
        install(c, item, null, cb);
    }

    public static void install(Context c, Item item, SkillPackageImporter.Progress progress,
                               SkillImporter.Cb cb) {
        if (item == null) {
            cb.onErr("技能条目为空");
            return;
        }
        String source = "github:" + OWNER + "/" + REPO + "/"
                + (item.zip == null || item.zip.isEmpty() ? item.path : item.zip);
        if (item.zip != null && !item.zip.isEmpty()) {
            // jsDelivr 国内快，raw 兜底；zip 拉不到时再退回单文件 Markdown
            String[] urls = new String[]{
                    "https://cdn.jsdelivr.net/gh/" + OWNER + "/" + REPO + "@" + REVISION + "/" + item.zip,
                    "https://raw.githubusercontent.com/" + OWNER + "/" + REPO + "/main/" + item.zip,
                    "https://fastly.jsdelivr.net/gh/" + OWNER + "/" + REPO + "@" + REVISION + "/" + item.zip
            };
            installZipAt(c, urls, 0, item, source, progress, cb);
            return;
        }
        if (item.path == null || item.path.isEmpty()) {
            cb.onErr("技能条目缺少文件路径");
            return;
        }
        if (progress != null) progress.onProgress(15);
        SkillImporter.importFrom(c, source, new SkillImporter.Cb() {
            @Override public void onOk(PlazaStore.Item skill) {
                if (progress != null) progress.onProgress(100);
                cb.onOk(skill);
            }
            @Override public void onErr(String msg) { cb.onErr(msg); }
        });
    }

    private static void installZipAt(Context c, String[] urls, int idx, Item item,
                                     String source, SkillPackageImporter.Progress progress,
                                     SkillImporter.Cb cb) {
        if (idx >= urls.length) {
            // 镜像都失败时，如果仓库里还有单文件 Markdown，继续用旧方式安装
            if (item.path != null && !item.path.isEmpty()) {
                SkillImporter.importFrom(c, "github:" + OWNER + "/" + REPO + "/" + item.path, cb);
            } else {
                cb.onErr("技能包下载失败，请检查网络后重试");
            }
            return;
        }
        SkillPackageImporter.importZip(c, urls[idx], source, progress, new SkillImporter.Cb() {
            @Override public void onOk(PlazaStore.Item skill) { cb.onOk(skill); }
            @Override public void onErr(String msg) { installZipAt(c, urls, idx + 1, item, source, progress, cb); }
        });
    }

    /** 读取 APK 内置技能目录，作为云端不可达/旧缓存时的兜底 */
    private static List<Item> loadBuiltin(Context context) {
        List<Item> out = new ArrayList<>();
        try (java.io.InputStream in = context.getAssets().open("builtin_skills.json")) {
            byte[] buf = new byte[in.available()];
            int off = 0, n;
            while ((n = in.read(buf, off, buf.length - off)) > 0) off += n;
            JsonObject root = JsonParser.parseString(new String(buf, 0, off,
                    java.nio.charset.StandardCharsets.UTF_8)).getAsJsonObject();
            if (root.has("skills") && root.get("skills").isJsonArray()) {
                for (JsonElement e : root.getAsJsonArray("skills")) {
                    if (!e.isJsonObject()) continue;
                    JsonObject j = e.getAsJsonObject();
                    Item it = new Item();
                    it.id = str(j, "id");
                    it.name = BuiltinSkills.localized(j, "name", context);
                    it.desc = BuiltinSkills.localized(j, "desc", context);
                    it.author = str(j, "author");
                    it.icon = str(j, "icon");
                    it.version = str(j, "version");
                    it.path = str(j, "path");
                    it.zip = str(j, "zip");
                    it.manual = str(j, "manual");
                    it.license = str(j, "license");
                    it.category = str(j, "category");
                    if (!it.name.isEmpty()) out.add(it);
                }
            }
        } catch (Throwable ignored) {}
        return out;
    }

    private static String str(JsonObject o, String k) {
        try {
            return o.has(k) && !o.get(k).isJsonNull() ? o.get(k).getAsString() : "";
        } catch (Throwable e) {
            return "";
        }
    }
}
