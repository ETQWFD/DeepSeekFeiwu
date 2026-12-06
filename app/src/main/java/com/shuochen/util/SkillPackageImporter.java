package com.shuochen.util;

import android.content.Context;

import com.shuochen.api.Api;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;

import java.util.concurrent.TimeUnit;

/**
 * 技能压缩包导入：从 GitHub 下载 .zip，解压出 SKILL.md 并导入为本地技能。
 * 兼容两种仓库：单文件 Markdown 技能（旧格式）和带 README/LICENSE 的 zip 技能包。
 */
public final class SkillPackageImporter {

    public interface Progress { void onProgress(int percent); }

    private static final OkHttpClient CLIENT = Api.CLIENT.newBuilder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(40, TimeUnit.SECONDS)
            .build();

    private SkillPackageImporter() {}

    public static void importZip(Context c, String url, String source,
                                 Progress progress, SkillImporter.Cb cb) {
        new Thread(() -> {
            try {
                Request req = new Request.Builder().url(url)
                        .header("User-Agent", "deepseek-feiwu-v1").get().build();
                try (Response r = CLIENT.newCall(req).execute()) {
                    if (!r.isSuccessful() || r.body() == null) {
                        cb.onErr("技能包下载失败：HTTP " + r.code());
                        return;
                    }
                    long total = r.body().contentLength();
                    InputStream in = r.body().byteStream();
                    ByteArrayOutputStream bos = new ByteArrayOutputStream();
                    byte[] buf = new byte[32 * 1024];
                    long done = 0;
                    int n;
                    int last = -1;
                    while ((n = in.read(buf)) != -1) {
                        bos.write(buf, 0, n);
                        done += n;
                        if (total > 0 && progress != null) {
                            int pct = (int) Math.min(95, done * 95 / total);
                            if (pct != last) { last = pct; progress.onProgress(pct); }
                        }
                    }
                    byte[] bytes = bos.toByteArray();
                    if (progress != null) progress.onProgress(96);
                    String skill = findSkillMarkdown(bytes);
                    if (skill == null) {
                        cb.onErr("技能包里没有找到 SKILL.md");
                        return;
                    }
                    PlazaStore.Item item = SkillImporter.toItem(skill, "SKILL.md",
                            source == null ? url : source);
                    if (progress != null) progress.onProgress(100);
                    cb.onOk(item);
                }
            } catch (Throwable t) {
                String msg = t.getMessage() == null ? t.getClass().getSimpleName() : t.getMessage();
                cb.onErr("技能包安装失败：" + msg);
            }
        }, "skill-zip").start();
    }

    private static String findSkillMarkdown(byte[] zip) throws Exception {
        String rootSkill = null;
        String anySkill = null;
        String anyMd = null;
        try (ZipInputStream zin = new ZipInputStream(new java.io.ByteArrayInputStream(zip))) {
            ZipEntry e;
            while ((e = zin.getNextEntry()) != null) {
                if (e.isDirectory()) continue;
                String name = e.getName().replace('\\', '/');
                String lower = name.toLowerCase();
                if (!lower.endsWith(".md")) continue;
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                byte[] buf = new byte[8192];
                int n;
                while ((n = zin.read(buf)) != -1) out.write(buf, 0, n);
                String text = new String(out.toByteArray(), "UTF-8");
                if (lower.equals("skill.md")) return text;
                if (lower.endsWith("/skill.md")) {
                    if (rootSkill == null || name.split("/").length < rootSkill.split("/").length) {
                        rootSkill = text;
                    }
                }
                if (lower.endsWith("/readme.md") || lower.equals("readme.md")) {
                    if (anyMd == null) anyMd = text;
                } else if (anySkill == null) {
                    anySkill = text;
                }
            }
        }
        if (rootSkill != null) return rootSkill;
        if (anySkill != null) return anySkill;
        return anyMd;
    }
}
