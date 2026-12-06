package com.shuochen.local;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.util.Base64;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.shuochen.util.AppLog;
import com.shuochen.util.Config;
import com.shuochen.util.StoragePaths;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URLEncoder;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;

/**
 * 真实图片生成：优先用户配置的 OpenAI 兼容 images/generations 接口；
 * 未配置接口时使用免密钥的真实生图服务（Flux），不再用 SVG 冒充 AI 图片。
 * 输出按用户要求裁切比例，并在内存允许时放大到 8K 级长边（7680）。
 */
final class ImageGenUtil {

    interface Progress {
        void on(int percent, String stage);
    }

    static final class Out {
        File file;
        String engine;
        String model;
        String ratio;
        int width;
        int height;
        boolean eightK;
        String note;
    }

    private static final OkHttpClient HTTP = new OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(240, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build();

    /** 用户自己的图片接口：最多等 75 秒，失败/超时立刻切免费通道，不让用户干等 3 分钟 */
    private static final OkHttpClient CLOUD_HTTP = HTTP.newBuilder()
            .readTimeout(75, TimeUnit.SECONDS)
            .callTimeout(85, TimeUnit.SECONDS)
            .build();

    /** 8K 级像素上限：7680×4320；正方形按同等像素数取 5760×5760 */
    private static final long MAX_EIGHT_K_PIXELS = 7680L * 4320L;
    private static final int MAX_LONG_EDGE = 7680;
    private static final class ImageHttpException extends Exception {
        final int code;
        final int retryAfter;
        final String body;
        ImageHttpException(int code, int retryAfter, String body) {
            super("HTTP " + code + " " + body);
            this.code = code;
            this.retryAfter = retryAfter;
            this.body = body;
        }
    }

    private static final Pattern RATIO_RE = Pattern.compile("(\\d{1,2})\\s*[:：比xX×]\\s*(\\d{1,2})");

    private ImageGenUtil() {}

    // ==================== 比例 / 尺寸 ====================

    /** 去掉“帮我生成一张…图片”这类指令壳，避免生图模型把中文指令画进图里 */
    static String cleanPrompt(String prompt) {
        if (prompt == null) return "";
        String p = prompt.trim();
        p = p.replaceAll("(?i)^(请|麻烦)?(帮我|给我)?(生成|画|做|来|出)(一张|一幅|一个|张|幅|个)?", "");
        p = p.replaceAll("(?i)(的)?(图片|图像|照片|插画|海报|壁纸|头像)$", "");
        p = p.replaceAll("\\b\\d{1,2}\\s*[:：比]\\s*\\d{1,2}\\b", "");
        p = p.replaceAll("(横图|竖图|横版|竖版|方图)$", "");
        // “生成张小鸟图”结尾的“图”也去掉；但“地图”不能变成“地”
        if (p.endsWith("图") && !p.endsWith("地图") && p.length() > 1) {
            p = p.substring(0, p.length() - 1);
        }
        p = p.replaceAll("^[的\\s]+|[的\\s]+$", "");
        p = p.trim();
        // 只剩“生成张图”这种没有主题的指令时，给一个通用但真实的画面描述
        if (p.isEmpty() || p.equals("图") || p.equals("图片")) return "一幅精美的插画";
        return p;
    }

    static String normalizeRatio(String raw) {
        if (raw == null) return null;
        Matcher m = RATIO_RE.matcher(raw.trim());
        if (!m.find()) return null;
        try {
            int w = Integer.parseInt(m.group(1));
            int h = Integer.parseInt(m.group(2));
            if (w <= 0 || h <= 0 || w > 32 || h > 32) return null;
            int g = gcd(w, h);
            return (w / g) + ":" + (h / g);
        } catch (Throwable ignored) {
            return null;
        }
    }


    /** 聊天框里的生图意图（纯逻辑，供 LocalEngine 和单测共用） */
    static boolean isImageRequest(String text) {
        if (text == null) return false;
        String t = text.trim().toLowerCase(Locale.ROOT);
        if (t.isEmpty() || t.length() > 2000) return false;
        // “怎么生成图片/图片接口怎么写”是知识问答，不是让我立刻画图
        if (t.contains("怎么") || t.contains("如何") || t.contains("为什么") || t.contains("教程")
                || t.contains("方法") || t.contains("步骤") || t.contains("接口") || t.contains("代码")
                || t.contains("识别") || t.contains("看图") || t.contains("描述这") || t.contains("分析这")
                || t.contains("什么") || t.contains("哪款") || t.contains("推荐") || t.contains("介绍")) {
            return false;
        }
        if (t.contains("画一张") || t.contains("画一幅") || t.contains("画个") || t.contains("画一个")
                || t.contains("帮我画") || t.contains("给我画") || t.contains("请画")
                || t.contains("绘制") || t.contains("生图") || t.contains("生成图片")
                || t.contains("生成一张图") || t.contains("生成一幅图") || t.contains("出一张图")
                || t.contains("做一张图") || t.contains("来一张图") || t.contains("画图")) {
            return true;
        }
        // “生成一张小鸟图片”“做张头像”“来张壁纸”，以及“生成张图/画张图”都要命中
        if ((t.contains("头像") || t.contains("壁纸") || t.contains("海报") || t.contains("插画")
                || t.contains("图"))
                && (t.contains("生成") || t.contains("做") || t.contains("画") || t.contains("来")
                || t.contains("搞") || t.contains("整"))) {
            return true;
        }
        return t.contains("draw ") || t.contains("generate an image") || t.contains("generate image");
    }

    /** 从用户原话里猜比例，支持中文“16比9”“横图/竖图/方图”等说法 */
    static String guessRatio(String text) {
        if (text == null) return "1:1";
        String t = text.toLowerCase(Locale.ROOT);
        String r = normalizeRatio(t);
        if (r != null) return r;
        if (t.contains("21:9") || t.contains("21比9") || t.contains("带鱼屏")) return "21:9";
        if (t.contains("16:9") || t.contains("16比9") || t.contains("横图") || t.contains("横版")
                || t.contains("宽屏") || t.contains("横屏")) return "16:9";
        if (t.contains("9:16") || t.contains("9比16") || t.contains("竖图") || t.contains("竖版")
                || t.contains("手机壁纸") || t.contains("竖屏")) return "9:16";
        if (t.contains("4:3") || t.contains("4比3")) return "4:3";
        if (t.contains("3:4") || t.contains("3比4")) return "3:4";
        if (t.contains("3:2") || t.contains("3比2")) return "3:2";
        if (t.contains("2:3") || t.contains("2比3")) return "2:3";
        if (t.contains("2:1") || t.contains("2比1")) return "2:1";
        if (t.contains("方图") || t.contains("正方形") || t.contains("头像")) return "1:1";
        return "1:1";
    }

    /** 从工具参数里取比例：ratio 优先，其次 size（1024x768），最后 prompt 文本 */
    static String ratioOf(JsonObject a, String prompt) {
        if (a != null) {
            for (String k : new String[]{"ratio", "aspect_ratio", "aspect"}) {
                if (a.has(k)) {
                    String r = normalizeRatio(a.get(k).getAsString());
                    if (r != null) return r;
                }
            }
            if (a.has("size")) {
                String s = a.get("size").getAsString().toLowerCase(Locale.ROOT).replace('×', 'x');
                Matcher m = Pattern.compile("(\\d{2,5})\\s*x\\s*(\\d{2,5})").matcher(s);
                if (m.find()) {
                    String r = normalizeRatio(m.group(1) + ":" + m.group(2));
                    if (r != null) return r;
                }
            }
        }
        return guessRatio(prompt);
    }

    static String apiSize(String ratio) {
        if (ratio == null) return "1024x1024";
        switch (ratio) {
            case "16:9": return "1280x720";
            case "9:16": return "720x1280";
            case "4:3":  return "1024x768";
            case "3:4":  return "768x1024";
            case "3:2":  return "1280x854";
            case "2:3":  return "854x1280";
            case "21:9": return "1280x548";
            case "2:1":  return "1280x640";
            default:     return "1024x1024";
        }
    }

    // ==================== 云端接口（用户配置） ====================

    /** 常见误配检查：聊天模型/聊天接口不能当图片接口用，返回 null 表示没问题 */
    static String cloudConfigProblem(String base, String model) {
        String lowerBase = base == null ? "" : base.toLowerCase(Locale.ROOT);
        String lowerModel = model == null ? "" : model.toLowerCase(Locale.ROOT);
        if (lowerBase.contains("api.deepseek.com") || lowerBase.contains("/chat/completions")
                || lowerModel.startsWith("deepseek-") || lowerModel.startsWith("deepseek_")) {
            return "当前填的是聊天模型/聊天接口，不是图片生成接口。请换成真正的图片模型（如 counterfeit-v3 / gpt-image-1）";
        }
        return null;
    }

    /** 从用户图片接口的 /v1/models 里挑一个可用模型（优先 downloaded=true） */
    private static String pickModelFromEndpoint(String base, String key) {
        try {
            String u = base == null ? "" : base.trim();
            if (u.isEmpty()) return null;
            while (u.endsWith("/")) u = u.substring(0, u.length() - 1);
            if (u.endsWith("/v1")) u += "/models";
            else if (u.endsWith("/v1/images/generations")) u = u.substring(0, u.length() - "/images/generations".length()) + "/models";
            else u += "/v1/models";
            Request.Builder b = new Request.Builder().url(u).get();
            if (key != null && !key.trim().isEmpty()) b.header("Authorization", "Bearer " + key.trim());
            try (Response resp = CLOUD_HTTP.newCall(b.build()).execute()) {
                if (!resp.isSuccessful() || resp.body() == null) return null;
                JsonObject root = JsonParser.parseString(resp.body().string()).getAsJsonObject();
                JsonArray arr = root.has("data") && root.get("data").isJsonArray()
                        ? root.getAsJsonArray("data") : null;
                if (arr == null) return null;
                String first = null;
                for (JsonElement e : arr) {
                    if (!e.isJsonObject()) continue;
                    JsonObject o = e.getAsJsonObject();
                    String id = optStr(o, "id");
                    if (id.isEmpty()) continue;
                    if (first == null) first = id;
                    if (o.has("downloaded") && o.get("downloaded").isJsonPrimitive()
                            && o.get("downloaded").getAsBoolean()) return id;
                }
                return first;
            }
        } catch (Throwable t) {
            return null;
        }
    }

    private static String optStr(JsonObject o, String k) {
        try {
            return o != null && o.has(k) && !o.get(k).isJsonNull() ? o.get(k).getAsString() : "";
        } catch (Throwable t) {
            return "";
        }
    }

    static Out generateCloud(Context c, String prompt, String ratio, Progress p) throws Exception {
        String base = Config.getImageBase(c);
        String key = Config.getImageKey(c);
        String model = Config.getImageModel(c);
        if (base == null || base.trim().isEmpty()) throw new Exception("图片接口地址为空");
        // Key 允许留空：token 可能已经写在 Base URL 路径里（如 /sk-xxx/v1）
        if (model == null || model.trim().isEmpty()) model = "flux";
        // 自定义中转站常把默认模型留空，设置页会写成 flux；但对方的 /v1/models 里
        // 往往有真实模型（如 counterfeit-v3 / sd-turbo）。自动选第一个已下载模型，
        // 避免拿 "flux" 去请求一个根本不认识 flux 的接口。
        if ("flux".equalsIgnoreCase(model)) {
            String picked = pickModelFromEndpoint(base, key);
            if (picked != null && !picked.isEmpty()) model = picked;
        }
        // 常见误配：把聊天模型/聊天接口填到了生图接口。直接判失败并切免费 Flux，
        // 避免出现 “422 input rejected by content safety screening” 或漫长 timeout。
        String problem = cloudConfigProblem(base, model);
        if (problem != null) throw new Exception(problem);

        String url = base.trim();
        if (!url.endsWith("/")) url += "/";
        if (!url.contains("images/generations")) {
            if (url.endsWith("/v1/")) url += "images/generations";
            else if (url.endsWith("/v4/") || url.endsWith("/api/paas/v4/")) url += "images/generations";
            else url += "v1/images/generations";
        }

        JsonObject body = new JsonObject();
        body.addProperty("model", model);
        body.addProperty("prompt", prompt);
        body.addProperty("n", 1);
        body.addProperty("size", apiSize(ratio));
        Config.applyAdvanced(c, body, "image");

        if (p != null) p.on(18, "正在请求图片模型");
        String respStr;
        try {
            respStr = postJson(url, key, body.toString());
        } catch (Exception first) {
            // 兼容常见中转站的另外两种生图路径：/sdapi/v1/txt2img、/generate。
            // 用户接口不是标准 OpenAI 格式时，不再直接判失败切免费通道。
            respStr = null;
            String root = base.trim();
            while (root.endsWith("/")) root = root.substring(0, root.length() - 1);
            String[] alts;
            if (root.endsWith("/v1")) {
                alts = new String[]{root + "/images/generations", root.substring(0, root.length() - 3) + "/sdapi/v1/txt2img"};
            } else {
                alts = new String[]{root + "/sdapi/v1/txt2img", root + "/generate"};
            }
            for (String alt : alts) {
                if (alt.equals(url)) continue;
                try {
                    JsonObject b2 = new JsonObject();
                    b2.addProperty("prompt", prompt);
                    b2.addProperty("model", model);
                    b2.addProperty("n", 1);
                    b2.addProperty("size", apiSize(ratio));
                    b2.addProperty("width", Integer.parseInt(apiSize(ratio).split("x")[0]));
                    b2.addProperty("height", Integer.parseInt(apiSize(ratio).split("x")[1]));
                    b2.addProperty("steps", 24);
                    Config.applyAdvanced(c, b2, "image");
                    respStr = postJson(alt, key, b2.toString());
                    url = alt;
                    break;
                } catch (Throwable ignored) { }
            }
            if (respStr == null) throw first;
        }
        File raw = extractAndSave(c, respStr, p, 58);
        if (p != null) p.on(72, "图片已返回，正在处理画质");
        return finalizeImage(c, raw, ratio, p, "cloud", model, false);
    }

    private static String postJson(String url, String key, String json) throws Exception {
        Request.Builder b = new Request.Builder().url(url)
                .header("Content-Type", "application/json")
                .header("Accept", "application/json")
                .post(RequestBody.create(MediaType.parse("application/json; charset=utf-8"), json));
        if (key != null && !key.trim().isEmpty()) b.header("Authorization", "Bearer " + key.trim());
        try (Response resp = CLOUD_HTTP.newCall(b.build()).execute()) {
            String s = resp.body() == null ? "" : resp.body().string();
            if (!resp.isSuccessful()) {
                // 部分中转接口不认 1280x720 等尺寸：去掉 size 再试一次
                if ((resp.code() == 400 || resp.code() == 422) && json.contains("\"size\"")) {
                    try {
                        JsonObject o = JsonParser.parseString(json).getAsJsonObject();
                        o.remove("size");
                        return postJson(url, key, o.toString());
                    } catch (Throwable ignored) {
                    }
                }
                throw new Exception("图片接口 HTTP " + resp.code() + "：" + brief(s));
            }
            if (s.isEmpty()) throw new Exception("图片接口返回空内容");
            return s;
        }
    }

    private static File extractAndSave(Context c, String json, Progress p, int start) throws Exception {
        String img = null;
        try {
            JsonObject o = JsonParser.parseString(json).getAsJsonObject();
            if (o.has("data") && o.get("data").isJsonArray()) {
                JsonArray arr = o.getAsJsonArray("data");
                if (arr.size() > 0 && arr.get(0).isJsonObject()) {
                    JsonObject d0 = arr.get(0).getAsJsonObject();
                    if (d0.has("b64_json")) img = d0.get("b64_json").getAsString();
                    else if (d0.has("url")) img = d0.get("url").getAsString();
                    else if (d0.has("image_url")) img = d0.get("image_url").getAsString();
                }
            }
            if (img == null && o.has("images") && o.get("images").isJsonArray()) {
                JsonArray arr = o.getAsJsonArray("images");
                if (arr.size() > 0) {
                    JsonElement e0 = arr.get(0);
                    img = e0.isJsonObject() ? (e0.getAsJsonObject().has("url")
                            ? e0.getAsJsonObject().get("url").getAsString()
                            : e0.getAsJsonObject().toString()) : e0.getAsString();
                }
            }
            if (img == null && o.has("url")) img = o.get("url").getAsString();
            if (img == null && o.has("b64_json")) img = o.get("b64_json").getAsString();
        } catch (Throwable ignored) {
        }
        if (img == null) throw new Exception("图片接口未返回图片：" + brief(json));
        File dir = StoragePaths.pngDir();
        if (!dir.exists()) dir.mkdirs();
        File f = new File(dir, "raw_" + System.currentTimeMillis() + ".img");
        if (img.startsWith("http")) {
            if (p != null) p.on(start, "正在下载图片");
            download(img, f);
        } else {
            String b64 = img;
            int comma = b64.indexOf("base64,");
            if (comma >= 0) b64 = b64.substring(comma + 7);
            else if (b64.startsWith("data:")) b64 = b64.substring(b64.indexOf(',') + 1);
            com.shuochen.util.FileIo.write(f, Base64.decode(b64, Base64.DEFAULT));
        }
        if (!f.exists() || f.length() < 512) throw new Exception("图片下载失败或文件为空");
        return f;
    }

    private static void download(String url, File out) throws Exception {
        Request req = new Request.Builder().url(url)
                .header("User-Agent", "Mozilla/5.0 (Linux; Android 10)")
                .header("Accept", "image/*,*/*")
                .header("Referer", "https://deepseek-feiwu.local/")
                .build();
        try (Response resp = HTTP.newCall(req).execute()) {
            if (!resp.isSuccessful() || resp.body() == null) {
                String body = "";
                try { body = resp.body() == null ? "" : resp.body().string(); } catch (Throwable ignored) {}
                int wait = 0;
                try {
                    String ra = resp.header("Retry-After");
                    if (ra != null) wait = Integer.parseInt(ra.trim());
                } catch (Throwable ignored) {}
                if (wait <= 0) {
                    Matcher m = Pattern.compile("(?i)retry after\\s*(\\d+)").matcher(body);
                    if (m.find()) {
                        try { wait = Integer.parseInt(m.group(1)); } catch (Throwable ignored) {}
                    }
                }
                throw new ImageHttpException(resp.code(), wait, brief(body));
            }
            try (InputStream in = resp.body().byteStream(); OutputStream os = new FileOutputStream(out)) {
                byte[] buf = new byte[16384];
                int n;
                while ((n = in.read(buf)) > 0) os.write(buf, 0, n);
            }
        }
    }

    // ==================== 免密钥真实生图（Flux） ====================

    static Out generateFree(Context c, String prompt, String ratio, Progress p) throws Exception {
        String[] req = freeRequestSize(ratio);
        String enc = URLEncoder.encode(prompt, "UTF-8").replace("+", "%20");
        String url = "https://image.pollinations.ai/prompt/" + enc
                + "?width=" + req[0] + "&height=" + req[1]
                + "&model=flux&nologo=true&enhance=true&safe=false&seed=" + (System.currentTimeMillis() % 1000000);
        File dir = StoragePaths.pngDir();
        if (!dir.exists()) dir.mkdirs();
        File raw = new File(dir, "raw_" + System.currentTimeMillis() + ".img");
        if (p != null) p.on(18, "正在请求免费生图引擎");
        Exception last = null;
        int maxAttempt = 3;
        for (int attempt = 0; attempt < maxAttempt; attempt++) {
            try {
                download(url, raw);
                if (raw.exists() && raw.length() > 1024 && isImage(raw)) break;
                throw new Exception("返回内容不是图片");
            } catch (Exception e) {
                last = e;
                raw.delete();
                boolean retryable = e instanceof ImageHttpException
                        && (((ImageHttpException) e).code == 402
                        || ((ImageHttpException) e).code == 429
                        || ((ImageHttpException) e).code >= 500);
                if (retryable && attempt < maxAttempt - 1) {
                    int code = e instanceof ImageHttpException ? ((ImageHttpException) e).code : 0;
                    int wait = e instanceof ImageHttpException ? ((ImageHttpException) e).retryAfter : 0;
                    if (code == 402 || code == 429) {
                        // 免费通道按 IP 限流：每 45 秒 1 张，等满 45 秒再试，避免无效重试
                        wait = Math.max(wait, 45);
                    } else {
                        wait = Math.max(wait, 8 * (attempt + 1));
                    }
                    wait = Math.min(wait, 60);
                    if (p != null) p.on(20 + attempt * 8, "免费通道繁忙，等待 " + wait + " 秒后重试");
                    try { Thread.sleep(wait * 1000L); } catch (InterruptedException ie) {
                        Thread.currentThread().interrupt();
                        break;
                    }
                    if (attempt == 0) url = url.replace("model=flux", "model=turbo");
                    continue;
                }
                break;
            }
        }
        if (!raw.exists() || raw.length() <= 1024 || !isImage(raw)) {
            String hint = "";
            if (last instanceof ImageHttpException) {
                int code = ((ImageHttpException) last).code;
                if (code == 402 || code == 429) {
                    hint = "（免费通道每 45 秒限 1 张；请稍后重试，或在「设置 → 生图接口」填自己的接口）";
                } else if (code >= 500) {
                    hint = "（免费通道当前繁忙；请稍后重试，或填自己的接口）";
                }
            }
            throw new Exception("免费生图服务不可用" + hint
                    + (last == null ? "" : "：" + last.getMessage()));
        }
        if (p != null) p.on(66, "图片已返回，正在处理画质");
        Out out = finalizeImage(c, raw, ratio, p, "free-flux", "flux", true);
        out.note = "免密钥 Flux 真实生图";
        return out;
    }

    private static String[] freeRequestSize(String ratio) {
        switch (ratio == null ? "1:1" : ratio) {
            case "16:9": return new String[]{"1280", "720"};
            case "9:16": return new String[]{"720", "1280"};
            case "4:3":  return new String[]{"1024", "768"};
            case "3:4":  return new String[]{"768", "1024"};
            case "3:2":  return new String[]{"1280", "854"};
            case "2:3":  return new String[]{"854", "1280"};
            case "21:9": return new String[]{"1280", "548"};
            case "2:1":  return new String[]{"1280", "640"};
            default:     return new String[]{"1024", "1024"};
        }
    }

    private static boolean isImage(File f) {
        try (InputStream in = new java.io.FileInputStream(f)) {
            byte[] h = new byte[12];
            int n = in.read(h);
            if (n < 4) return false;
            boolean jpg = (h[0] & 0xFF) == 0xFF && (h[1] & 0xFF) == 0xD8;
            boolean png = (h[0] & 0xFF) == 0x89 && h[1] == 'P' && h[2] == 'N' && h[3] == 'G';
            boolean webp = n >= 12 && h[0] == 'R' && h[1] == 'I' && h[2] == 'F' && h[3] == 'F'
                    && h[8] == 'W' && h[9] == 'E' && h[10] == 'B' && h[11] == 'P';
            return jpg || png || webp;
        } catch (Throwable e) {
            return false;
        }
    }

    // ==================== 裁比例 + 8K 输出 ====================

    private static Out finalizeImage(Context c, File raw, String ratio, Progress p,
                                     String engine, String model, boolean cropWatermark) throws Exception {
        if (p != null) p.on(78, "正在解码图片");
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(raw.getAbsolutePath(), bounds);
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) throw new Exception("图片解码失败");
        int sw = bounds.outWidth, sh = bounds.outHeight;

        BitmapFactory.Options opt = new BitmapFactory.Options();
        int sample = 1;
        while (sw / (sample * 2) > 2560 && sh / (sample * 2) > 2560) sample *= 2;
        opt.inSampleSize = sample;
        opt.inPreferredConfig = Bitmap.Config.ARGB_8888;
        Bitmap src = BitmapFactory.decodeFile(raw.getAbsolutePath(), opt);
        if (src == null) throw new Exception("图片解码失败");
        sw = src.getWidth();
        sh = src.getHeight();

        // 免密钥 Flux 会在右下角加 pollinations.ai 水印；裁掉底部 7% 再按目标比例构图。
        // 用户自己的云端接口不走这里，不裁切。
        if (cropWatermark && sh > 200) {
            int nh = sh - Math.max(12, Math.round(sh * 0.07f));
            Bitmap cut = Bitmap.createBitmap(src, 0, 0, sw, nh);
            src.recycle();
            src = cut;
            sw = src.getWidth();
            sh = src.getHeight();
        }

        int[] rp = ratioParts(ratio);
        int rw = rp[0], rh = rp[1];

        // 先按目标比例居中裁切，避免 1:1 图被硬拉成 16:9
        Bitmap cropped = centerCrop(src, rw, rh);
        if (cropped != src) src.recycle();
        sw = cropped.getWidth();
        sh = cropped.getHeight();

        // 免费源图通常只有 768/1024，直接双线性放大到 8K 会发糊。
        // 先在原尺寸做一次轻量 USM 锐化，再放大，能明显改善边缘和文字清晰度。
        cropped = unsharp(cropped);
        sw = cropped.getWidth();
        sh = cropped.getHeight();

        int[] target = target8K(rw, rh);
        int tw = target[0], th = target[1];
        if (p != null) p.on(88, "正在放大到 " + Math.max(tw, th) + " 长边");

        Bitmap outBmp = scaleSafely(cropped, tw, th);
        if (outBmp != cropped) cropped.recycle();

        if (p != null) p.on(96, "正在保存 8K 图片");
        File dir = StoragePaths.pngDir();
        if (!dir.exists()) dir.mkdirs();
        File out = new File(dir, "img_" + System.currentTimeMillis() + ".jpg");
        try (FileOutputStream fos = new FileOutputStream(out)) {
            outBmp.compress(Bitmap.CompressFormat.JPEG, 96, fos);
        }
        int ow = outBmp.getWidth(), oh = outBmp.getHeight();
        outBmp.recycle();
        raw.delete();
        if (!out.exists() || out.length() < 1024) throw new Exception("图片保存失败");

        Out o = new Out();
        o.file = out;
        o.engine = engine;
        o.model = model;
        o.ratio = rw + ":" + rh;
        o.width = ow;
        o.height = oh;
        // 8K 级按总像素判定：16:9 为 7680×4320，4:3/方形为同像素量的最大画幅
        o.eightK = (long) ow * oh >= 30_000_000L;
        if (p != null) p.on(100, "生成完成");
        AppLog.i("ImageGen", "done engine=" + engine + " " + ow + "x" + oh + " ratio=" + o.ratio);
        return o;
    }

    /** 轻量 USM 锐化：3x3 卷积后按 35% 混合，避免 8K 放大后发糊。 */
    private static Bitmap unsharp(Bitmap src) {
        try {
            int w = src.getWidth(), h = src.getHeight();
            if (w < 3 || h < 3 || (long) w * h > 4_000_000L) return src;
            int[] in = new int[w * h];
            int[] out = new int[w * h];
            src.getPixels(in, 0, w, 0, 0, w, h);
            for (int y = 0; y < h; y++) {
                int row = y * w;
                for (int x = 0; x < w; x++) {
                    int i = row + x;
                    if (x == 0 || y == 0 || x == w - 1 || y == h - 1) {
                        out[i] = in[i];
                        continue;
                    }
                    int p0 = in[i - w], p1 = in[i - 1], p2 = in[i + 1], p3 = in[i + w];
                    int c = in[i];
                    int r = sharpChannel(c, p0, p1, p2, p3, 16);
                    int g = sharpChannel(c, p0, p1, p2, p3, 8);
                    int b = sharpChannel(c, p0, p1, p2, p3, 0);
                    out[i] = (c & 0xFF000000) | (r << 16) | (g << 8) | b;
                }
            }
            Bitmap res = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            res.setPixels(out, 0, w, 0, 0, w, h);
            if (res != src) src.recycle();
            return res;
        } catch (Throwable t) {
            return src;
        }
    }

    private static int sharpChannel(int center, int up, int left, int right, int down, int shift) {
        int c = (center >> shift) & 0xFF;
        int blur = (((up >> shift) & 0xFF) + ((left >> shift) & 0xFF)
                + ((right >> shift) & 0xFF) + ((down >> shift) & 0xFF)) / 4;
        int v = c + Math.round((c - blur) * 0.55f);
        return Math.max(0, Math.min(255, v));
    }

    private static Bitmap centerCrop(Bitmap src, int rw, int rh) {
        int w = src.getWidth(), h = src.getHeight();
        double target = (double) rw / rh;
        double cur = (double) w / h;
        if (Math.abs(target - cur) < 0.015) return src;
        int nw, nh;
        if (cur > target) { nh = h; nw = Math.max(1, (int) Math.round(h * target)); }
        else { nw = w; nh = Math.max(1, (int) Math.round(w / target)); }
        int x = (w - nw) / 2, y = (h - nh) / 2;
        return Bitmap.createBitmap(src, x, y, nw, nh);
    }

    /** 8K 级目标尺寸：长边 7680，总像素不超过 7680×4320 */
    private static int[] target8K(int rw, int rh) {
        double ratio = (double) rw / rh;
        int w, h;
        if (rw == rh) {
            int side = (int) Math.floor(Math.sqrt(MAX_EIGHT_K_PIXELS));
            w = h = even(side);
        } else if (rw > rh) {
            w = MAX_LONG_EDGE;
            h = even((int) Math.round(w / ratio));
            if ((long) w * h > MAX_EIGHT_K_PIXELS) {
                double k = Math.sqrt(MAX_EIGHT_K_PIXELS / ((double) w * h));
                w = even((int) Math.floor(w * k));
                h = even((int) Math.floor(h * k));
            }
        } else {
            h = MAX_LONG_EDGE;
            w = even((int) Math.round(h * ratio));
            if ((long) w * h > MAX_EIGHT_K_PIXELS) {
                double k = Math.sqrt(MAX_EIGHT_K_PIXELS / ((double) w * h));
                w = even((int) Math.floor(w * k));
                h = even((int) Math.floor(h * k));
            }
        }
        return new int[]{Math.max(64, w), Math.max(64, h)};
    }

    /** 内存不足时自动降到 4K/2K，绝不让大图直接闪退 */
    private static Bitmap scaleSafely(Bitmap src, int tw, int th) {
        try {
            return Bitmap.createScaledBitmap(src, tw, th, true);
        } catch (OutOfMemoryError e1) {
            System.gc();
            int w2 = even(tw / 2), h2 = even(th / 2);
            try {
                return Bitmap.createScaledBitmap(src, w2, h2, true);
            } catch (OutOfMemoryError e2) {
                System.gc();
                int w3 = even(tw / 4), h3 = even(th / 4);
                try {
                    return Bitmap.createScaledBitmap(src, w3, h3, true);
                } catch (OutOfMemoryError e3) {
                    throw new RuntimeException("手机内存不足，无法输出大图，请关闭其他应用后重试");
                }
            }
        }
    }

    private static int[] ratioParts(String ratio) {
        String r = normalizeRatio(ratio);
        if (r == null) return new int[]{1, 1};
        String[] p = r.split(":");
        try {
            return new int[]{Integer.parseInt(p[0]), Integer.parseInt(p[1])};
        } catch (Throwable e) {
            return new int[]{1, 1};
        }
    }

    private static int even(int v) { return v % 2 == 0 ? v : v - 1; }

    private static int gcd(int a, int b) { return b == 0 ? a : gcd(b, a % b); }

    private static String brief(String s) {
        if (s == null) return "";
        s = s.replace('\n', ' ').replace('\r', ' ').trim();
        return s.length() > 240 ? s.substring(0, 240) + "…" : s;
    }
}
