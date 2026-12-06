package com.shuochen.util;

import android.os.Handler;
import android.os.Looper;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

import okhttp3.Call;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.ResponseBody;

/**
 * 从 OpenAI 兼容接口拉取模型列表：GET <base>/models，兼容 {data:[{id}]}、{models:[]} 与字符串数组。
 * 只做网络与解析，UI 由调用方负责。
 */
public final class ModelListFetcher {

    public interface Callback {
        void onResult(List<String> models, String error);
    }

    private ModelListFetcher() {}

    public static void fetch(String base, String key, Callback cb) {
        final Handler main = new Handler(Looper.getMainLooper());
        String url = modelsUrl(base);
        if (url == null) {
            main.post(() -> cb.onResult(null, "请先填写接口地址"));
            return;
        }
        OkHttpClient client = new OkHttpClient.Builder()
                .connectTimeout(15, TimeUnit.SECONDS)
                .readTimeout(25, TimeUnit.SECONDS)
                .build();
        Request.Builder rb = new Request.Builder().url(url).get()
                .header("Accept", "application/json");
        if (key != null && !key.trim().isEmpty()) {
            rb.header("Authorization", "Bearer " + key.trim());
        }
        client.newCall(rb.build()).enqueue(new okhttp3.Callback() {
            @Override public void onFailure(Call call, IOException e) {
                main.post(() -> cb.onResult(null, "请求失败：" + e.getMessage()));
            }

            @Override public void onResponse(Call call, Response response) {
                try {
                    ResponseBody body = response.body();
                    String text = body == null ? "" : body.string();
                    if (!response.isSuccessful()) {
                        main.post(() -> cb.onResult(null, "接口返回 " + response.code()
                                + (text.isEmpty() ? "" : "：" + brief(text))));
                        return;
                    }
                    List<String> list = parse(text);
                    if (list.isEmpty()) {
                        main.post(() -> cb.onResult(null, "接口没有返回模型（可能不支持 /models）"));
                    } else {
                        main.post(() -> cb.onResult(list, null));
                    }
                } catch (Exception e) {
                    main.post(() -> cb.onResult(null, "解析失败：" + e.getMessage()));
                }
            }
        });
    }

    /** 把用户填的 base 规范成 /models 地址，兼容带 /v1、/chat/completions 或完整 URL 的写法。 */
    public static String modelsUrl(String base) {
        if (base == null) return null;
        String b = base.trim();
        if (b.isEmpty()) return null;
        if (!b.startsWith("http://") && !b.startsWith("https://")) b = "https://" + b;
        while (b.endsWith("/")) b = b.substring(0, b.length() - 1);
        if (b.endsWith("/chat/completions")) b = b.substring(0, b.length() - "/chat/completions".length());
        if (b.endsWith("/completions")) b = b.substring(0, b.length() - "/completions".length());
        if (b.endsWith("/models")) return b;
        if (b.endsWith("/images/generations")) b = b.substring(0, b.length() - "/images/generations".length());
        return b + "/models";
    }

    public static List<String> parse(String text) {
        List<String> out = new ArrayList<>();
        if (text == null || text.trim().isEmpty()) return out;
        try {
            com.google.gson.JsonElement root = com.google.gson.JsonParser.parseString(text);
            collect(root, out, 0);
        } catch (Throwable ignored) { }
        // 去重并保持顺序
        List<String> uniq = new ArrayList<>();
        for (String s : out) {
            if (s == null) continue;
            String v = s.trim();
            if (v.isEmpty() || uniq.contains(v)) continue;
            uniq.add(v);
            if (uniq.size() >= 300) break;
        }
        return uniq;
    }

    private static void collect(com.google.gson.JsonElement e, List<String> out, int depth) {
        if (e == null || depth > 4) return;
        if (e.isJsonArray()) {
            for (com.google.gson.JsonElement x : e.getAsJsonArray()) collect(x, out, depth + 1);
        } else if (e.isJsonObject()) {
            com.google.gson.JsonObject o = e.getAsJsonObject();
            if (o.has("data") && o.get("data").isJsonArray()) collect(o.get("data"), out, depth + 1);
            if (o.has("models") && o.get("models").isJsonArray()) collect(o.get("models"), out, depth + 1);
            if (o.has("id") && o.get("id").isJsonPrimitive()) out.add(o.get("id").getAsString());
            else if (o.has("name") && o.get("name").isJsonPrimitive()) out.add(o.get("name").getAsString());
            else if (o.has("model") && o.get("model").isJsonPrimitive()) out.add(o.get("model").getAsString());
        } else if (e.isJsonPrimitive() && e.getAsJsonPrimitive().isString()) {
            out.add(e.getAsString());
        }
    }

    private static String brief(String s) {
        String t = s.replace('\n', ' ').trim();
        return t.length() > 120 ? t.substring(0, 120) + "…" : t;
    }
}
