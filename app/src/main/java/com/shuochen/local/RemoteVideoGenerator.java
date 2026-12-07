package com.shuochen.local;

import android.content.Context;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.shuochen.util.Config;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.concurrent.TimeUnit;

import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;

/**
 * 用户自填视频接口的通用适配层。
 *
 * 不绑定某一家供应商：POST JSON（prompt/model/duration/size）后，兼容
 * - 直接返回 {url} / {video_url} / {data:[{url}]} / {output:{url}}；
 * - 返回 {id} / {task_id}，随后 GET 同一地址 + "/" + id 或 "?id=..." 轮询；
 * - 直接返回视频二进制。
 * 任一步失败由调用方回退内置免费通道。
 */
public final class RemoteVideoGenerator {
    public interface Progress { void on(int percent, String stage); }
    public static final class Result {
        public File file;
        public String note;
    }

    private static final MediaType JSON = MediaType.parse("application/json; charset=utf-8");
    private static final OkHttpClient HTTP = new OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .writeTimeout(60, TimeUnit.SECONDS)
            .followRedirects(true)
            .build();

    private RemoteVideoGenerator() {}

    public static Result generate(Context c, String prompt, Progress p) throws Exception {
        String endpoint = Config.getVideoApiUrl(c);
        if (endpoint.isEmpty()) throw new Exception("未配置视频接口");
        String key = Config.getVideoApiKey(c);
        String model = Config.getVideoApiModel(c);
        if (p != null) p.on(5, "正在请求自定义视频接口");

        JsonObject body = new JsonObject();
        body.addProperty("model", model);
        body.addProperty("prompt", prompt);
        body.addProperty("duration", 5);
        body.addProperty("size", "960x540");
        body.addProperty("width", 960);
        body.addProperty("height", 540);

        Request.Builder rb = new Request.Builder().url(endpoint)
                .header("Content-Type", "application/json")
                .header("Accept", "application/json, video/mp4, */*")
                .header("User-Agent", "DeepSeekFeiwu-Android")
                .post(RequestBody.create(JSON, body.toString()));
        if (!key.isEmpty()) {
            rb.header("Authorization", key.startsWith("Bearer ") ? key : "Bearer " + key);
            rb.header("x-api-key", key);
        }

        long deadline = System.currentTimeMillis() + 180_000L;
        String taskId = "";
        String videoUrl = "";
        JsonObject last = null;
        try (Response resp = HTTP.newCall(rb.build()).execute()) {
            if (!resp.isSuccessful()) throw new Exception("HTTP " + resp.code());
            String type = resp.header("Content-Type", "");
            if (type != null && type.toLowerCase(java.util.Locale.ROOT).startsWith("video/")) {
                File out = saveStream(c, resp.body().byteStream(), resp.body().contentLength());
                Result r = new Result();
                r.file = out;
                r.note = "用户自定义视频接口（直接返回视频）";
                return r;
            }
            byte[] raw = resp.body() == null ? new byte[0] : resp.body().bytes();
            if (raw.length > 1024 && !looksJson(raw)) {
                File out = new File(dir(c), "remote_" + System.currentTimeMillis() + ".mp4");
                try (FileOutputStream fos = new FileOutputStream(out)) { fos.write(raw); }
                Result r = new Result();
                r.file = out;
                r.note = "用户自定义视频接口（直接返回视频）";
                return r;
            }
            String text = new String(raw, java.nio.charset.StandardCharsets.UTF_8);
            last = parse(text);
            videoUrl = findUrl(last);
            taskId = findTaskId(last);
        }

        int tick = 0;
        while (videoUrl.isEmpty() && System.currentTimeMillis() < deadline) {
            if (taskId.isEmpty()) break;
            if (p != null) p.on(10 + Math.min(65, (tick += 3)), "自定义接口生成中");
            Thread.sleep(3000);
            JsonObject poll = null;
            String[] urls = {
                    endpoint + (endpoint.endsWith("/") ? "" : "/") + android.net.Uri.encode(taskId),
                    endpoint + (endpoint.contains("?") ? "&" : "?") + "id=" + android.net.Uri.encode(taskId)
            };
            for (String u : urls) {
                try {
                    Request.Builder pr = new Request.Builder().url(u)
                            .header("Accept", "application/json, video/mp4, */*")
                            .header("User-Agent", "DeepSeekFeiwu-Android")
                            .get();
                    if (!key.isEmpty()) {
                        pr.header("Authorization", key.startsWith("Bearer ") ? key : "Bearer " + key);
                        pr.header("x-api-key", key);
                    }
                    try (Response prs = HTTP.newCall(pr.build()).execute()) {
                        if (!prs.isSuccessful() || prs.body() == null) continue;
                        String type = prs.header("Content-Type", "");
                        if (type != null && type.toLowerCase(java.util.Locale.ROOT).startsWith("video/")) {
                            File out = saveStream(c, prs.body().byteStream(), prs.body().contentLength());
                            Result r = new Result();
                            r.file = out;
                            r.note = "用户自定义视频接口";
                            return r;
                        }
                        byte[] raw = prs.body().bytes();
                        if (raw.length > 1024 && !looksJson(raw)) {
                            File out = new File(dir(c), "remote_" + System.currentTimeMillis() + ".mp4");
                            try (FileOutputStream fos = new FileOutputStream(out)) { fos.write(raw); }
                            Result r = new Result();
                            r.file = out;
                            r.note = "用户自定义视频接口";
                            return r;
                        }
                        poll = parse(new String(raw, java.nio.charset.StandardCharsets.UTF_8));
                        if (poll != null) {
                            last = poll;
                            videoUrl = findUrl(poll);
                            String nt = findTaskId(poll);
                            if (!nt.isEmpty()) taskId = nt;
                            if (!videoUrl.isEmpty()) break;
                        }
                    }
                } catch (Throwable ignored) { }
            }
        }

        if (videoUrl.isEmpty() && last != null) {
            String b64 = findB64(last);
            if (!b64.isEmpty()) {
                byte[] bytes = android.util.Base64.decode(b64, android.util.Base64.DEFAULT);
                File out = new File(dir(c), "remote_" + System.currentTimeMillis() + ".mp4");
                try (FileOutputStream fos = new FileOutputStream(out)) { fos.write(bytes); }
                Result r = new Result();
                r.file = out;
                r.note = "用户自定义视频接口（base64 返回）";
                return r;
            }
        }
        if (videoUrl.isEmpty()) throw new Exception("接口没有返回视频地址或任务编号");

        if (p != null) p.on(72, "正在下载视频");
        Request.Builder dr = new Request.Builder().url(videoUrl)
                .header("User-Agent", "DeepSeekFeiwu-Android").get();
        if (!key.isEmpty()) dr.header("Authorization", key.startsWith("Bearer ") ? key : "Bearer " + key);
        try (Response resp = HTTP.newCall(dr.build()).execute()) {
            if (!resp.isSuccessful() || resp.body() == null) throw new Exception("视频下载失败 HTTP " + resp.code());
            File out = saveStream(c, resp.body().byteStream(), resp.body().contentLength());
            Result r = new Result();
            r.file = out;
            r.note = "用户自定义视频接口";
            return r;
        }
    }

    private static File dir(Context c) {
        File d = new File(c.getFilesDir(), "videos");
        if (!d.exists()) d.mkdirs();
        return d;
    }

    private static File saveStream(Context c, InputStream in, long total) throws Exception {
        File out = new File(dir(c), "remote_" + System.currentTimeMillis() + ".mp4");
        long got = 0;
        try (FileOutputStream fos = new FileOutputStream(out)) {
            byte[] buf = new byte[64 * 1024];
            int n;
            while ((n = in.read(buf)) != -1) {
                got += n;
                if (got > 220L * 1024 * 1024) throw new Exception("视频超过 220MB");
                fos.write(buf, 0, n);
            }
        }
        if (out.length() < 1024) { out.delete(); throw new Exception("视频文件为空"); }
        return out;
    }

    private static boolean looksJson(byte[] raw) {
        for (byte b : raw) {
            if (b == ' ' || b == '\n' || b == '\r' || b == '\t') continue;
            return b == '{' || b == '[';
        }
        return false;
    }

    private static JsonObject parse(String text) {
        try {
            JsonElement e = JsonParser.parseString(text);
            return e != null && e.isJsonObject() ? e.getAsJsonObject() : null;
        } catch (Throwable ignored) { return null; }
    }

    private static String findTaskId(JsonObject o) {
        if (o == null) return "";
        for (String k : new String[]{"id", "task_id", "taskId", "request_id", "requestId", "job_id", "jobId"}) {
            String v = str(o, k);
            if (!v.isEmpty()) return v;
        }
        JsonObject data = obj(o, "data");
        if (data != null) return findTaskId(data);
        return "";
    }

    private static String findUrl(JsonObject o) {
        if (o == null) return "";
        for (String k : new String[]{"url", "video_url", "videoUrl", "video", "output_url", "outputUrl", "download_url", "downloadUrl"}) {
            String v = str(o, k);
            if (v.startsWith("http://") || v.startsWith("https://")) return v;
        }
        for (String k : new String[]{"data", "output", "result", "video", "response"}) {
            JsonElement e = o.get(k);
            if (e == null || e.isJsonNull()) continue;
            if (e.isJsonObject()) {
                String v = findUrl(e.getAsJsonObject());
                if (!v.isEmpty()) return v;
            } else if (e.isJsonArray()) {
                for (JsonElement x : (JsonArray) e) {
                    if (x.isJsonObject()) {
                        String v = findUrl(x.getAsJsonObject());
                        if (!v.isEmpty()) return v;
                    }
                }
            }
        }
        return "";
    }

    private static String findB64(JsonObject o) {
        if (o == null) return "";
        for (String k : new String[]{"b64_json", "video_base64", "base64", "videoBase64"}) {
            String v = str(o, k);
            if (!v.isEmpty()) return v;
        }
        for (String k : new String[]{"data", "output", "result"}) {
            JsonElement e = o.get(k);
            if (e != null && e.isJsonObject()) {
                String v = findB64(e.getAsJsonObject());
                if (!v.isEmpty()) return v;
            } else if (e != null && e.isJsonArray()) {
                for (JsonElement x : (JsonArray) e) {
                    if (x.isJsonObject()) {
                        String v = findB64(x.getAsJsonObject());
                        if (!v.isEmpty()) return v;
                    }
                }
            }
        }
        return "";
    }

    private static String str(JsonObject o, String k) {
        try {
            return o != null && o.has(k) && !o.get(k).isJsonNull() ? o.get(k).getAsString() : "";
        } catch (Throwable ignored) { return ""; }
    }

    private static JsonObject obj(JsonObject o, String k) {
        try {
            return o != null && o.has(k) && o.get(k).isJsonObject() ? o.getAsJsonObject(k) : null;
        } catch (Throwable ignored) { return null; }
    }
}
