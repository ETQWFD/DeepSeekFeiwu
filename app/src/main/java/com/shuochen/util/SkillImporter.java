package com.shuochen.util;

import android.content.Context;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;

import com.shuochen.api.Api;

import java.io.File;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;

import java.util.concurrent.TimeUnit;

/**
 * 技能导入：支持
 *   /storage/emulated/0/Download/my-skill.md
 *   file:///...
 *   github:owner/repo/skills/foo.md
 *   github:owner/repo                （自动找 SKILL.md / README.md）
 *   https://raw.githubusercontent.com/...
 */
public final class SkillImporter {

    public interface Cb {
        void onOk(PlazaStore.Item item);
        void onErr(String msg);
    }

    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    /** 技能下载专用：不能复用聊天 SSE 的无限 readTimeout，否则市场加载会一直转圈 */
    private static final OkHttpClient CLIENT = Api.CLIENT.newBuilder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .build();


    private SkillImporter() {}

    public static void importFrom(Context c, String source, Cb cb) {
        final String raw = source == null ? "" : source.trim();
        if (raw.isEmpty()) {
            cb.onErr("请输入文件路径或 github:作者/仓库/文件");
            return;
        }
        if (raw.startsWith("github:") || raw.contains("github.com/")) {
            importGithub(c, raw, cb);
        } else if (raw.startsWith("http://") || raw.startsWith("https://")) {
            fetchText(c, raw, cb, raw);
        } else {
            importLocal(c, raw, cb);
        }
    }

    private static void importLocal(Context c, String raw, Cb cb) {
        String p = raw;
        if (p.startsWith("file://")) p = p.substring("file://".length());
        File f = new File(p);
        if (!f.isAbsolute()) {
            f = new File(Environment.getExternalStorageDirectory(), p);
        }
        if (!f.isFile()) {
            // 常见简写：只给文件名时去 Download 找
            File alt = new File(Environment.getExternalStoragePublicDirectory(
                    Environment.DIRECTORY_DOWNLOADS), new File(p).getName());
            if (alt.isFile()) f = alt;
        }
        if (!f.isFile()) {
            cb.onErr("找不到文件：" + raw);
            return;
        }
        try {
            String text = new String(FileIo.readAllBytes(f), "UTF-8");
            cb.onOk(toItem(text, f.getName(), raw));
        } catch (Throwable t) {
            cb.onErr("读取失败：" + (t.getMessage() == null ? t.getClass().getSimpleName() : t.getMessage()));
        }
    }

    private static void importGithub(Context c, String raw, Cb cb) {
        String s = raw;
        if (s.startsWith("github:")) s = s.substring("github:".length());
        if (s.startsWith("https://github.com/")) s = s.substring("https://github.com/".length());
        if (s.startsWith("http://github.com/")) s = s.substring("http://github.com/".length());
        s = s.replaceFirst("^/+", "");
        String[] seg = s.split("/");
        if (seg.length < 2) {
            cb.onErr("格式应为 github:作者/仓库/文件路径");
            return;
        }
        final String owner = seg[0];
        final String repo = seg[1].replaceAll("\\.git$", "");
        String path = "";
        if (seg.length > 2) {
            StringBuilder sb = new StringBuilder();
            for (int i = 2; i < seg.length; i++) {
                if (sb.length() > 0) sb.append('/');
                sb.append(seg[i]);
            }
            path = sb.toString();
        }
        List<String> candidates = new ArrayList<>();
        if (!path.isEmpty()) {
            // 支持 github:作者/仓库/技能名 这种简写：依次尝试原路径、补 .md、
            // skills/<技能名>.md、<技能名>/SKILL.md，尽量点一下就能导入
            candidates.add(path);
            if (!path.contains(".")) {
                candidates.add(path + ".md");
                candidates.add("skills/" + path + ".md");
                candidates.add(path + "/SKILL.md");
                candidates.add(path + "/README.md");
            }
        } else {
            candidates.add("SKILL.md");
            candidates.add("README.md");
            candidates.add("skill.md");
        }
        final List<String> urls = new ArrayList<>();
        for (String branch : new String[]{"main", "master"}) {
            for (String p : candidates) {
                // jsDelivr 镜像优先（国内更稳定），raw.githubusercontent.com 兜底
                urls.add("https://cdn.jsdelivr.net/gh/" + owner + "/" + repo + "@"
                        + branch + "/" + p);
                urls.add("https://raw.githubusercontent.com/" + owner + "/" + repo + "/"
                        + branch + "/" + p);
            }
        }
        fetchFirst(c, urls, 0, cb, raw);
    }

    private static void fetchFirst(Context c, List<String> urls, int idx, Cb cb, String source) {
        if (idx >= urls.size()) {
            cb.onErr("GitHub 上没有找到技能文件（试过 main/master 的 SKILL.md、README.md）");
            return;
        }
        final String url = urls.get(idx);
        fetchText(c, url, new Cb() {
            @Override public void onOk(PlazaStore.Item item) { cb.onOk(item); }
            @Override public void onErr(String msg) { fetchFirst(c, urls, idx + 1, cb, source); }
        }, source);
    }

    private static void fetchText(Context c, String url, Cb cb, String source) {
        new Thread(() -> {
            try {
                Request req = new Request.Builder().url(url).header("User-Agent", "deepseek-feiwu-v1")
                        .get().build();
                try (Response r = CLIENT.newCall(req).execute()) {
                    if (!r.isSuccessful() || r.body() == null) {
                        final String msg = "HTTP " + r.code();
                        MAIN.post(() -> cb.onErr(msg));
                        return;
                    }
                    String text = r.body().string();
                    PlazaStore.Item it = toItem(text, fileName(url), source);
                    MAIN.post(() -> cb.onOk(it));
                }
            } catch (Throwable t) {
                final String msg = t.getMessage() == null ? t.getClass().getSimpleName() : t.getMessage();
                MAIN.post(() -> cb.onErr("下载失败：" + msg));
            }
        }, "skill-import").start();
    }

    /** 解析 YAML 头 + 正文；兼容没有头的纯 Markdown。 */
    public static PlazaStore.Item toItem(String text, String fallbackName, String source) {
        String body = text == null ? "" : text.replace("\r\n", "\n");
        Map<String, String> meta = new LinkedHashMap<>();
        if (body.startsWith("---")) {
            int end = body.indexOf("\n---", 3);
            if (end > 0) {
                String head = body.substring(3, end);
                for (String line : head.split("\n")) {
                    int p = line.indexOf(':');
                    if (p > 0) {
                        String k = line.substring(0, p).trim().toLowerCase();
                        String v = line.substring(p + 1).trim();
                        if (v.startsWith("\"") && v.endsWith("\"") && v.length() >= 2) {
                            v = v.substring(1, v.length() - 1);
                        }
                        meta.put(k, v);
                    }
                }
                int bodyStart = end + 4;
                if (bodyStart < body.length() && body.charAt(bodyStart) == '\n') bodyStart++;
                body = body.substring(Math.min(bodyStart, body.length()));
            }
        }
        String name = meta.get("name");
        if (name == null || name.trim().isEmpty()) {
            name = fallbackName == null ? "自定义技能" : fallbackName;
            int dot = name.lastIndexOf('.');
            if (dot > 0) name = name.substring(0, dot);
        }
        String desc = meta.get("description");
        if (desc == null || desc.trim().isEmpty()) {
            desc = "从 " + (source == null ? "本地" : source) + " 导入";
        }
        PlazaStore.Item it = new PlazaStore.Item();
        it.id = "custom_" + Integer.toHexString((source == null ? name : source).hashCode());
        it.name = name.trim();
        it.desc = desc.trim();
        it.author = meta.get("author") == null || meta.get("author").isEmpty() ? "本地" : meta.get("author");
        it.version = meta.get("version") == null ? "1.0.0" : meta.get("version");
        it.icon = meta.get("icon") == null || meta.get("icon").isEmpty() ? "🧩" : meta.get("icon");
        it.prompt = body.trim();
        return it;
    }

    private static String fileName(String url) {
        if (url == null) return "skill.md";
        int q = url.indexOf('?');
        if (q >= 0) url = url.substring(0, q);
        int slash = url.lastIndexOf('/');
        return slash >= 0 ? url.substring(slash + 1) : url;
    }
}
