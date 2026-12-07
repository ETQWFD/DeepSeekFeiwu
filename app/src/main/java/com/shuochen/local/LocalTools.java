package com.shuochen.local;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.util.Base64;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.shuochen.api.Models;
import com.shuochen.util.AppLog;
import com.shuochen.util.Config;
import com.shuochen.util.TerminalManager;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.math.BigInteger;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.URL;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;

/**
 * 本地工具执行引擎：实现 tools.json 中除 generate_image（走用户配置的图片 API）外全部工具。
 * 所有调用均在本机完成，不依赖任何服务端；网络类工具由本机直接访问目标站点。
 */
public final class LocalTools {

    public static final class Result {
        public boolean ok;
        public String summary;
        public String path;      // 产物路径/图片本地路径
        public String action;    // create / update
        public String error;
        public Map<String, Object> data = new LinkedHashMap<>();
    }

    /** 生图进度回调：由引擎在当前线程注入，UI 才能看到真实的百分比变化 */
    public interface ImageProgress { void on(int percent, String stage); }
    private static final ThreadLocal<ImageProgress> IMAGE_PROGRESS = new ThreadLocal<>();
    public static void setImageProgressListener(ImageProgress p) { IMAGE_PROGRESS.set(p); }
    public static void clearImageProgressListener() { IMAGE_PROGRESS.remove(); }
    private static void imageProgress(int p, String stage) {
        ImageProgress l = IMAGE_PROGRESS.get();
        if (l != null) {
            try { l.on(p, stage); } catch (Throwable ignored) {}
        }
    }

    private static final Gson GSON = new Gson();
    private static final OkHttpClient HTTP = new OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS).build();

    private LocalTools() {}

    /** 工具名 → 是否有本地实现（除 generate_image 走配置的图片 API 外全部本地） */
    public static boolean isLocal(String name) {
        return true;
    }

    public static Result execute(Context c, long convId, String name, JsonObject args) {
        // 文件类工具默认落在「当前对话工作区」Workspace/conv_<对话ID>/
        CUR_CONV.set(convId);
        ACTIVE_TOOL = Thread.currentThread();
        long t0 = System.currentTimeMillis();
        java.util.Set<String> keys = args == null ? java.util.Collections.emptySet() : args.keySet();
        com.shuochen.util.AppLog.i("Tool", "start " + name + " keys=" + keys);
        try {
            Result r = dispatch(c, name, args == null ? new JsonObject() : args);
            if (r == null) r = fail("未找到工具: " + name);
            long ms = System.currentTimeMillis() - t0;
            String sum = r.summary == null ? "" : r.summary.replace('\n', ' ');
            if (sum.length() > 160) sum = sum.substring(0, 160) + "…";
            com.shuochen.util.AppLog.i("Tool", (r.ok ? "ok " : "fail ") + name + " " + ms + "ms " + sum);
            return r;
        } catch (Exception e) {
            com.shuochen.util.AppLog.e("Tool", "exception " + name + " " + (System.currentTimeMillis() - t0) + "ms", e);
            return fail("工具执行异常: " + e.getMessage());
        } finally {
            if (ACTIVE_TOOL == Thread.currentThread()) ACTIVE_TOOL = null;
            CUR_CONV.remove();
        }
    }

    /** 用户暂停：中断正在跑的工具，避免“界面停了、后台还在下载/执行”。 */
    public static void cancelCurrentTool() {
        Thread t = ACTIVE_TOOL;
        if (t != null) {
            try { t.interrupt(); } catch (Throwable ignored) { }
        }
    }

    /** 当前执行的对话 ID（execute 时写入，文件工具按对话分目录）；非工具上下文取 null */
    private static final ThreadLocal<Long> CUR_CONV = new ThreadLocal<>();
    /** 当前正在执行的本地工具线程：用户暂停时中断它（下载/睡眠/进程等待会立即退出）。 */
    private static volatile Thread ACTIVE_TOOL;

    // =================================================================
    private static Result dispatch(Context c, String name, JsonObject a) throws Exception {
        switch (name) {
            // ---- 文件（工作区根目录） ----
            case "write_file":              return file_write(c, a, false);
            case "workspace_write_file":    return file_write(c, a, false);
            case "workspace_mkdir":         return file_mkdir(c, a);
            case "read_file":               return file_read(c, a);
            case "workspace_read_file":     return file_read(c, a);
            case "list_files":              return file_list(c, a, false);
            case "workspace_list":          return file_list(c, a, false);
            case "edit_file":               return file_edit(c, a);
            case "workspace_edit_file":     return file_edit(c, a);
            // ---- 终端 ----
            case "workspace_shell":         return shell(c, a);
            case "termux_shell": case "termux": case "terminal":
                                            return shell(c, a);
            case "workspace_shell_status":  return shell_status(c, a);
            case "workspace_shell_close":   return shell_close(c);
            case "run_tests":               return run_tests(c, a);
            case "verify":                  return verify_checks(c, a);
            case "design_arch":             return design_arch(c, a);
            case "semantic_search_code":    return code_search(c, a);
            // ---- 网络（本机直连） ----
            case "fetch_url_text":          return net_fetchText(c, a);
            case "web_search":              return net_webSearch(c, a);
            case "weather":                 return weather(c, a);
            case "github_api":              return github_api(c, a);
            case "pet_control":             return pet_control(c, a);
            case "http_get":                return net_httpGet(c, a);
            case "check_url":               return net_checkUrl(c, a);
            case "get_http_headers":        return net_headers(c, a);
            case "download_url":            return net_download(c, a);
            // ---- 文档生成 ----
            // ---- 时间 / 计算 ----
            case "get_time":                return time_now(c, a);
            case "calculate":               return calc(c, a);
            case "unit_convert":            return calc_unit(c, a);
            // ---- 随机 / UUID ----
            // ---- 文本 / 编码 / 哈希 ----
            case "json_to_csv":             return txt_json2csv(c, a);
            case "csv_to_json":             return txt_csv2json(c, a);
            case "crc32":                   return fail("该工具已移除: crc32");
            case "generate_image":          return img_generate(c, a);
            case "local_image": case "draw_image": case "本地生图":
                                                return local_image(c, a);
            // ---- 分步绘图：模型每次只提交少量参数/一小段 SVG，避免一次性超长输出触发平台限制 ----
            case "image_canvas":            return image_canvas(c, a);
            case "image_draw":              return image_draw(c, a);
            case "image_done":              return image_done(c, a);
            case "ask_user":                return tool_askUser(c, a);
            case "read_screen":             return screen_read(c, a);
            case "phone_control":           return phone_control(c, a);
            case "get_location":            return tool_location(c, a);
            case "nearby_food":             return nearby_food(c, a);
            case "recipe_search":           return recipe_search(c, a);
            case "food_nutrition":          return food_nutrition(c, a);
            case "search_place":            return search_place(c, a);
            case "route_plan":              return route_plan(c, a);
            case "map_image":               return map_image(c, a);
            case "navigate_to":             return navigate_to(c, a);
            case "svg_create":              return svg_create(c, a);
            case "html_preview":            return html_preview(c, a);
            case "python_run":              return python_run(c, a);
            case "code_preview":            return code_preview(c, a);
            case "get_tools":               return tool_list(c, a);
            // ---- 记忆库 / 知识库（含常见别名，兼容 AI 用词差异） ----
            case "memory_add": case "add_memory": case "save_memory": case "remember": case "memorize":
                                                return memory_add(c, a);
            case "memory_search": case "search_memory": case "get_memories": case "list_memories": case "recall":
                                                return memory_search(c, a);
            case "memory_delete": case "delete_memory": case "remove_memory":
                                                return memory_delete(c, a);
            case "memory_get": case "get_memory": case "memory_detail":
                                                return memory_get(c, a);
            case "memory_update": case "update_memory": case "edit_memory":
                                                return memory_update(c, a);
            case "knowledge_add": case "add_knowledge": case "save_knowledge":
                                                return knowledge_add(c, a);
            case "knowledge_search": case "search_knowledge": case "list_knowledge":
                                                return knowledge_search(c, a);
            case "knowledge_delete": case "delete_knowledge": case "remove_knowledge":
                                                return knowledge_delete(c, a);
            case "knowledge_get": case "get_knowledge_detail": case "knowledge_detail":
                                                return knowledge_get(c, a);
            case "knowledge_update": case "update_knowledge": case "edit_knowledge":
                                                return knowledge_update(c, a);
            default:
                return fail("本地未实现该工具: " + name);
        }
    }

    // ===================== 定位 / 美食 / 手机自动化 =====================

    private static Result tool_location(Context c, JsonObject a) {
        try {
            JsonObject loc = com.shuochen.util.LocationUtil.current(c);
            Result r = new Result();
            r.ok = true;
            String addr = loc.has("address") ? loc.get("address").getAsString() : "";
            String source = loc.has("source") ? loc.get("source").getAsString() : "";
            boolean stale = loc.has("stale") && loc.get("stale").getAsBoolean();
            r.summary = "当前位置：" + (addr.isEmpty() ? "已获取坐标" : addr)
                    + "\n纬度 " + loc.get("latitude").getAsDouble()
                    + "，经度 " + loc.get("longitude").getAsDouble()
                    + "，精度约 " + loc.get("accuracy_m").getAsDouble() + " 米"
                    + (source.isEmpty() ? "" : "，来源 " + source)
                    + (stale ? "（非实时/上次位置）" : "");
            r.data.put("location", loc);
            return r;
        } catch (Throwable e) {
            String msg = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            Result r = fail("定位失败：" + msg);
            if (e instanceof SecurityException || msg.contains("定位权限") || msg.contains("没有定位")) {
                r.action = "request_location";
                r.data.put("needs_permission", "location");
            }
            return r;
        }
    }

    private static Result nearby_food(Context c, JsonObject a) {
        try {
            String cityArg = a.has("city") ? a.get("city").getAsString().trim() : "";
            String fallbackCity = com.shuochen.util.Config.getDefaultCity(c);
            JsonObject loc;
            if (!cityArg.isEmpty()) {
                // 用户明确说了城市/商圈，优先按地名定位，绝不拿设备旧位置硬套
                loc = com.shuochen.util.LocationUtil.currentOrGeocode(c, cityArg);
            } else {
                try {
                    loc = com.shuochen.util.LocationUtil.current(c);
                } catch (Throwable noLoc) {
                    // 没权限/没打开定位：有默认城市就按城市中心查，没有才把原始错误抛给用户
                    if (!fallbackCity.isEmpty()) {
                        loc = com.shuochen.util.LocationUtil.geocode(c, fallbackCity);
                    } else {
                        throw noLoc;
                    }
                }
                String ipCity = loc.has("city") ? loc.get("city").getAsString().trim() : "";
                boolean ip = "ip".equals(loc.has("source") ? loc.get("source").getAsString() : "");
                // IP 定位只有城市级且可能是运营商出口：优先用用户设置的默认城市中心
                if (ip && !fallbackCity.isEmpty()) {
                    try {
                        JsonObject center = com.shuochen.util.LocationUtil.geocode(c, fallbackCity);
                        center.addProperty("source", "default_city");
                        center.addProperty("stale", true);
                        center.addProperty("accuracy_m", 5000);
                        loc = center;
                    } catch (Throwable ignored) { }
                } else if (ip && !ipCity.isEmpty()) {
                    try {
                        JsonObject center = com.shuochen.util.LocationUtil.geocode(c, ipCity);
                        center.addProperty("source", "ip_city");
                        center.addProperty("stale", true);
                        center.addProperty("accuracy_m", 5000);
                        loc = center;
                    } catch (Throwable ignored) { }
                }
            }
            double lat = loc.get("latitude").getAsDouble();
            double lon = loc.get("longitude").getAsDouble();
            int radius = a.has("radius_m") ? a.get("radius_m").getAsInt() : 5000;
            radius = Math.max(300, Math.min(30000, radius));
            int limit = a.has("limit") ? a.get("limit").getAsInt() : 50;
            limit = Math.max(1, Math.min(50, limit));
            String keyword = a.has("keyword") ? a.get("keyword").getAsString() : "";
            JsonObject data = com.shuochen.util.FoodApi.nearby(lat, lon, radius, keyword, limit, com.shuochen.util.Config.getAmapKey(c));
            int n = data.get("count").getAsInt();
            // 关键词太窄导致 0 条时，去掉关键词再查一次；不擅自把 5 公里扩大到 30 公里
            if (n == 0 && keyword != null && !keyword.trim().isEmpty()) {
                JsonObject noKw = com.shuochen.util.FoodApi.nearby(lat, lon, radius, "", limit, com.shuochen.util.Config.getAmapKey(c));
                if (noKw.get("count").getAsInt() > 0) {
                    data = noKw; n = data.get("count").getAsInt();
                }
            }
            Result r = new Result();
            String source = data.has("source") ? data.get("source").getAsString() : "360map";
            String sourceLabel = "360map".equals(source) ? "360地图"
                    : ("overpass".equals(source) || "photon".equals(source) || "nominatim".equals(source))
                    ? "OpenStreetMap" : source;
            if (n == 0) {
                String msg = "附近 " + radius + " 米内没有查到餐饮（定位点 "
                        + String.format(java.util.Locale.US, "%.5f,%.5f", lat, lon)
                        + (loc.has("address") ? "，" + loc.get("address").getAsString() : "")
                        + "，来源 " + sourceLabel + "）。"
                        + "可以直接说“梅州市梅江区附近美食”，我会按城市中心重新查。";
                Result empty = fail(msg);
                empty.data.put("center", loc);
                empty.data.put("source", source);
                empty.data.put("count", 0);
                return empty;
            }
            r.ok = true;
            StringBuilder sb = new StringBuilder("附近找到 " + n + " 家餐饮（半径 " + radius + " 米，来源 " + sourceLabel + "）");
            sb.append("\n定位：").append(String.format(java.util.Locale.US, "%.5f,%.5f", lat, lon));
            if (loc.has("accuracy_m")) sb.append("，精度约 ").append(loc.get("accuracy_m").getAsDouble()).append(" 米");
            if (loc.has("address") && !loc.get("address").getAsString().isEmpty()) sb.append("，").append(loc.get("address").getAsString());
            String locSrc = loc.has("source") ? loc.get("source").getAsString() : "";
            boolean staleLoc = loc.has("stale") && loc.get("stale").getAsBoolean();
            if ("ip".equals(locSrc) || "ip_city".equals(locSrc) || "default_city".equals(locSrc)
                    || "cache".equals(locSrc)) {
                sb.append("\n注意：本次用的是城市中心/城市级定位，不是 GPS 精确定位；距离按城市中心计算。");
            } else if (staleLoc) {
                sb.append("\n注意：本次用的是上次定位（不是刚拿到的实时位置），距离可能与实际有偏差。");
            }
            JsonArray items = data.has("items") ? data.getAsJsonArray("items") : new JsonArray();
            for (int i = 0; i < items.size(); i++) {
                JsonObject o = items.get(i).getAsJsonObject();
                sb.append("\n").append(i + 1).append(". ").append(o.get("name").getAsString());
                String cuisine = o.has("cuisine") ? o.get("cuisine").getAsString() : "";
                if (!cuisine.isEmpty()) sb.append("（").append(cuisine).append("）");
                sb.append(" · ").append(o.get("distance_m").getAsInt()).append("m");
                String addr = o.has("address") ? o.get("address").getAsString() : "";
                if (!addr.isEmpty()) sb.append(" · ").append(addr);
                String tel = o.has("phone") ? o.get("phone").getAsString() : "";
                if (!tel.isEmpty()) sb.append(" · ").append(tel);
                String hours = o.has("opening_hours") ? o.get("opening_hours").getAsString() : "";
                if (!hours.isEmpty()) sb.append(" · ").append(hours);
            }
            r.summary = sb.toString();
            r.action = "food_list";
            r.data.put("center", loc);
            r.data.put("result", data);
            r.data.put("items", items.toString());
            r.data.put("count", n);
            r.data.put("radius_m", radius);
            return r;
        } catch (Throwable e) {
            String msg = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            Result r = fail("附近美食查询失败：" + msg);
            if (e instanceof SecurityException || msg.contains("定位权限") || msg.contains("没有定位")) {
                r.action = "request_location";
                r.data.put("needs_permission", "location");
            }
            return r;
        }
    }

    private static Result recipe_search(Context c, JsonObject a) {
        try {
            String q = a.has("query") ? a.get("query").getAsString() : "";
            if (q.trim().isEmpty()) return fail("请提供菜名或食材，例如：番茄 鸡蛋");
            JsonObject data = com.shuochen.util.FoodApi.recipes(q);
            Result r = new Result();
            r.ok = true;
            int n = data.get("count").getAsInt();
            if (n == 0) {
                JsonObject qa = new JsonObject();
                qa.addProperty("query", q + " 做法 食材 步骤");
                Result web = net_webSearch(c, qa);
                if (web.ok) {
                    Result wr = ok("TheMealDB 没收录「" + q + "」，已改为网页搜索。下面结果需要用 fetch_url_text 打开链接核对用量：\n" + web.summary, null);
                    wr.data.put("fallback", "web_search");
                    wr.data.put("results", web.data.get("results"));
                    return wr;
                }
            }
            StringBuilder sb = new StringBuilder("找到 " + n + " 个菜谱");
            if (data.has("recipes")) {
                com.google.gson.JsonArray arr = data.getAsJsonArray("recipes");
                for (int i = 0; i < arr.size(); i++) {
                    JsonObject o = arr.get(i).getAsJsonObject();
                    sb.append("\n\n【").append(o.get("name").getAsString()).append("】")
                      .append(" ").append(o.get("category").getAsString())
                      .append(" · ").append(o.get("area").getAsString());
                    if (o.has("ingredients")) sb.append("\n食材：").append(o.get("ingredients").toString());
                    sb.append("\n做法：").append(o.get("instructions").getAsString());
                }
            }
            r.summary = sb.toString();
            r.data.put("result", data);
            return r;
        } catch (Throwable e) {
            return fail("菜谱查询失败：" + (e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage()));
        }
    }

    private static Result food_nutrition(Context c, JsonObject a) {
        try {
            String barcode = a.has("barcode") ? a.get("barcode").getAsString() : "";
            String query = a.has("query") ? a.get("query").getAsString() : "";
            if (barcode.trim().isEmpty() && query.trim().isEmpty()) return fail("请提供条码 barcode 或商品名 query");
            JsonObject data = com.shuochen.util.FoodApi.nutrition(barcode, query);
            Result r = new Result();
            r.ok = true;
            if (data.has("product")) {
                JsonObject p = data.getAsJsonObject("product");
                r.summary = "商品：" + p.get("name").getAsString()
                        + "\n品牌：" + p.get("brand").getAsString()
                        + "\n每100g营养：" + (p.has("per_100g") ? p.get("per_100g").toString() : "暂无")
                        + "\n配料：" + p.get("ingredients").getAsString();
            } else if (data.has("products")) {
                r.summary = "找到 " + data.get("count").getAsInt() + " 个商品：" + data.getAsJsonArray("products").toString();
            } else {
                String msg = data.has("message") ? data.get("message").getAsString() : "没有找到营养信息";
                JsonObject qa = new JsonObject();
                qa.addProperty("query", (query.isEmpty() ? barcode : query) + " 营养成分表 每100克");
                Result web = net_webSearch(c, qa);
                r.summary = msg + (web.ok ? "\n已改为网页搜索，打开链接核对：\n" + web.summary : "；网页搜索也没有结果。");
                r.data.put("fallback", "web_search");
            }
            r.data.put("result", data);
            return r;
        } catch (Throwable e) {
            return fail("营养查询失败：" + (e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage()));
        }
    }

    private static Result phone_control(Context c, JsonObject a) {
        try {
            String msg = com.shuochen.service.ScreenReaderService.control(c, a);
            Result r = new Result();
            boolean bad = msg.startsWith("已拦截") || msg.startsWith("无障碍服务未开启")
                    || msg.startsWith("没有找到") || msg.startsWith("缺少")
                    || msg.startsWith("操作失败") || msg.contains("失败")
                    || msg.startsWith("未能确认") || msg.contains("无法确认")
                    || msg.startsWith("不支持") || msg.startsWith("当前没有");
            r.ok = !bad;
            r.summary = msg;
            if (!bad) r.data.put("action", a.has("action") ? a.get("action").getAsString() : "");
            return r;
        } catch (Throwable e) {
            return fail("手机操作失败：" + (e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage()));
        }
    }


    // ===================== 开源地图 / 导航 =====================

    private static double[] resolveLatLon(Context c, JsonObject a, String prefix) throws Exception {
        if (a.has(prefix + "_lat") && a.has(prefix + "_lon")) {
            return new double[]{a.get(prefix + "_lat").getAsDouble(), a.get(prefix + "_lon").getAsDouble()};
        }
        String name = a.has(prefix) ? a.get(prefix).getAsString().trim() : "";
        if (!name.isEmpty()) {
            JsonObject p = com.shuochen.util.MapApi.searchOne(name, null, null);
            return new double[]{p.get("latitude").getAsDouble(), p.get("longitude").getAsDouble()};
        }
        JsonObject loc = com.shuochen.util.LocationUtil.current(c);
        return new double[]{loc.get("latitude").getAsDouble(), loc.get("longitude").getAsDouble()};
    }

    private static Result search_place(Context c, JsonObject a) {
        try {
            String query = a.has("query") ? a.get("query").getAsString().trim() : "";
            if (query.isEmpty()) return fail("请提供要搜索的地点，例如：天安门、最近医院、充电桩");
            double lat, lon;
            boolean hasCenter = false;
            if (a.has("lat") && a.has("lon")) {
                lat = a.get("lat").getAsDouble(); lon = a.get("lon").getAsDouble(); hasCenter = true;
            } else if (a.has("near") && !a.get("near").getAsString().trim().isEmpty()) {
                JsonObject p = com.shuochen.util.MapApi.searchOne(a.get("near").getAsString(), null, null);
                lat = p.get("latitude").getAsDouble(); lon = p.get("longitude").getAsDouble(); hasCenter = true;
            } else {
                try {
                    JsonObject loc = com.shuochen.util.LocationUtil.current(c);
                    lat = loc.get("latitude").getAsDouble(); lon = loc.get("longitude").getAsDouble(); hasCenter = true;
                } catch (Throwable noLoc) {
                    // 没有定位权限也能按地名全局搜索，只是不算“离你多远”
                    lat = 0; lon = 0; hasCenter = false;
                }
            }
            int radius = a.has("radius_m") ? a.get("radius_m").getAsInt() : 5000;
            int limit = a.has("limit") ? a.get("limit").getAsInt() : 8;
            JsonObject data = com.shuochen.util.MapApi.search(query, hasCenter ? lat : null, hasCenter ? lon : null, radius, limit);
            Result r = new Result(); r.ok = true;
            int n = data.get("count").getAsInt();
            StringBuilder sb = new StringBuilder("找到 " + n + " 个地点");
            com.google.gson.JsonArray markers = new com.google.gson.JsonArray();
            if (data.has("items")) {
                com.google.gson.JsonArray arr = data.getAsJsonArray("items");
                for (int i = 0; i < arr.size(); i++) {
                    JsonObject o = arr.get(i).getAsJsonObject();
                    sb.append("\n").append(i + 1).append(". ").append(o.get("name").getAsString());
                    if (o.has("address") && !o.get("address").getAsString().isEmpty()) sb.append(" · ").append(o.get("address").getAsString());
                    if (o.has("distance_m")) sb.append(" · 距你约 ").append(com.shuochen.util.MapApi.formatDistance(o.get("distance_m").getAsDouble()));
                    com.google.gson.JsonObject m = new com.google.gson.JsonObject();
                    m.addProperty("name", o.get("name").getAsString());
                    m.addProperty("lat", o.get("latitude").getAsDouble());
                    m.addProperty("lon", o.get("longitude").getAsDouble());
                    markers.add(m);
                }
            }
            if (hasCenter && n > 0) {
                try {
                    File f = com.shuochen.util.MapApi.render(c, null, markers, "“" + query + "”搜索结果");
                    r.path = f.getAbsolutePath(); r.action = "create";
                    r.data.put("map_path", r.path);
                    sb.append("\n已生成地图，点击图片查看。");
                } catch (Throwable e) {
                    sb.append("\n地图渲染失败：").append(e.getMessage());
                }
            }
            r.summary = sb.toString();
            r.data.put("result", data);
            r.data.put("visual", "map");
            return r;
        } catch (Throwable e) {
            return fail("地点搜索失败：" + (e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage()));
        }
    }

    private static Result route_plan(Context c, JsonObject a) {
        try {
            double[] from = resolveLatLon(c, a, "origin");
            double toLat, toLon; String toName = "";
            if (a.has("dest_lat") && a.has("dest_lon")) {
                toLat = a.get("dest_lat").getAsDouble(); toLon = a.get("dest_lon").getAsDouble();
                toName = a.has("destination") ? a.get("destination").getAsString() : "目的地";
            } else {
                String dest = a.has("destination") ? a.get("destination").getAsString().trim() : "";
                if (dest.isEmpty()) return fail("请提供 destination 地点名，或 dest_lat/dest_lon 坐标");
                JsonObject p = com.shuochen.util.MapApi.searchOne(dest, from[0], from[1]);
                toLat = p.get("latitude").getAsDouble(); toLon = p.get("longitude").getAsDouble();
                toName = p.get("name").getAsString();
            }
            String mode = a.has("mode") ? a.get("mode").getAsString() : "driving";
            if ("transit".equalsIgnoreCase(mode) || "公交".equals(mode)) mode = "driving";
            String originName = a.has("origin") ? a.get("origin").getAsString() : "当前位置";
            JsonObject route = com.shuochen.util.MapApi.route(from[0], from[1], toLat, toLon, mode, originName, toName);
            Result r = new Result(); r.ok = true;
            double dist = route.get("distance_m").getAsDouble();
            double dur = route.get("duration_s").getAsDouble();
            String modeCn = "walking".equalsIgnoreCase(mode) || "foot".equalsIgnoreCase(mode) ? "步行"
                    : "cycling".equalsIgnoreCase(mode) || "bike".equalsIgnoreCase(mode) ? "骑行" : "驾车";
            StringBuilder sb = new StringBuilder();
            sb.append("全程约 ").append(com.shuochen.util.MapApi.formatDistance(dist))
              .append("，").append(modeCn).append("约 ").append(Math.max(1, Math.round(dur / 60.0))).append(" 分钟")
              .append("\n起点：").append(originName).append("\n终点：").append(toName);
            if (route.has("steps")) {
                com.google.gson.JsonArray steps = route.getAsJsonArray("steps");
                int shown = 0;
                for (int i = 0; i < steps.size() && shown < 8; i++) {
                    JsonObject st = steps.get(i).getAsJsonObject();
                    String ins = st.get("instruction").getAsString();
                    if (ins.isEmpty()) continue;
                    sb.append("\n· ").append(ins);
                    if (st.has("distance_m") && st.get("distance_m").getAsInt() > 0)
                        sb.append("（").append(com.shuochen.util.MapApi.formatDistance(st.get("distance_m").getAsDouble())).append("）");
                    shown++;
                }
            }
            if (a.has("include_map") && !a.get("include_map").getAsBoolean()) {
                sb.append("\n（已关闭地图）");
            } else {
                try {
                    com.google.gson.JsonArray markers = new com.google.gson.JsonArray();
                    com.google.gson.JsonObject m1 = new com.google.gson.JsonObject();
                    m1.addProperty("name", originName); m1.addProperty("lat", from[0]); m1.addProperty("lon", from[1]);
                    com.google.gson.JsonObject m2 = new com.google.gson.JsonObject();
                    m2.addProperty("name", toName); m2.addProperty("lat", toLat); m2.addProperty("lon", toLon);
                    markers.add(m1); markers.add(m2);
                    File f = com.shuochen.util.MapApi.render(c, route, markers, modeCn + " · " + toName);
                    r.path = f.getAbsolutePath(); r.action = "create";
                    r.data.put("map_path", r.path);
                    sb.append("\n已生成路线图，点击图片查看。需要开始导航可调用 navigate_to。");
                } catch (Throwable e) {
                    sb.append("\n路线图渲染失败：").append(e.getMessage());
                }
            }
            route.remove("geometry");
            r.summary = sb.toString();
            r.data.put("route", route);
            r.data.put("visual", "map");
            return r;
        } catch (Throwable e) {
            return fail("路线规划失败：" + (e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage()));
        }
    }

    private static Result map_image(Context c, JsonObject a) {
        try {
            com.google.gson.JsonArray markers = a.has("markers") && a.get("markers").isJsonArray()
                    ? a.getAsJsonArray("markers") : new com.google.gson.JsonArray();
            if (markers.size() == 0 && a.has("lat") && a.has("lon")) {
                com.google.gson.JsonObject m = new com.google.gson.JsonObject();
                m.addProperty("name", a.has("title") ? a.get("title").getAsString() : "位置");
                m.addProperty("lat", a.get("lat").getAsDouble());
                m.addProperty("lon", a.get("lon").getAsDouble());
                markers.add(m);
            }
            if (markers.size() == 0) return fail("请提供 markers 数组，或 lat/lon");
            String title = a.has("title") ? a.get("title").getAsString() : "地图";
            File f = com.shuochen.util.MapApi.render(c, null, markers, title);
            Result r = new Result(); r.ok = true;
            r.summary = "已生成地图：" + title + "（" + markers.size() + " 个标记）";
            r.path = f.getAbsolutePath(); r.action = "create";
            r.data.put("map_path", r.path);
            r.data.put("visual", "map");
            return r;
        } catch (Throwable e) {
            return fail("地图生成失败：" + (e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage()));
        }
    }

    private static Result navigate_to(Context c, JsonObject a) {
        try {
            double lat, lon; String name = a.has("name") ? a.get("name").getAsString() : "目的地";
            if (a.has("lat") && a.has("lon")) {
                lat = a.get("lat").getAsDouble(); lon = a.get("lon").getAsDouble();
            } else {
                String dest = a.has("name") ? a.get("name").getAsString().trim() : "";
                if (dest.isEmpty()) return fail("请提供 name 地点名，或 lat/lon 坐标");
                JsonObject p = com.shuochen.util.MapApi.searchOne(dest, null, null);
                lat = p.get("latitude").getAsDouble(); lon = p.get("longitude").getAsDouble();
                name = p.get("name").getAsString();
            }
            String q = Uri.encode(name);
            Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse("geo:" + lat + "," + lon + "?q=" + lat + "," + lon + "(" + q + ")"));
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            try {
                c.startActivity(i);
            } catch (Throwable noMap) {
                Intent web = new Intent(Intent.ACTION_VIEW, Uri.parse("https://www.openstreetmap.org/?mlat=" + lat
                        + "&mlon=" + lon + "#map=16/" + lat + "/" + lon));
                web.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                c.startActivity(web);
            }
            Result r = new Result(); r.ok = true;
            r.summary = "已打开系统地图导航到：" + name + "（" + lat + ", " + lon + "）。如果没有弹出地图，请在系统里选择高德/百度/Google 地图。";
            return r;
        } catch (Throwable e) {
            return fail("打开导航失败：" + (e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage()));
        }
    }

    // ===================== 代码 / SVG / 网页 / Python =====================

    /** 真实生成 .pptx（封面 + 标题/要点页），不依赖云端，不返回 HTML 冒充。 */
    private static Result ppt_create(Context c, JsonObject a) {
        try {
            String title = a.has("title") ? a.get("title").getAsString().trim() : "未命名演示";
            String subtitle = a.has("subtitle") ? a.get("subtitle").getAsString().trim() : "";
            com.google.gson.JsonArray slides = a.has("slides") && a.get("slides").isJsonArray()
                    ? a.getAsJsonArray("slides") : new com.google.gson.JsonArray();
            if (slides.size() == 0) return fail("缺少 slides：请提供每页 {title, bullets[]}，至少 1 页");
            String name = a.has("filename") ? a.get("filename").getAsString().trim() : title;
            name = name.replaceAll("[\\\\/:*?\"<>|]", "_");
            if (!name.endsWith(".pptx")) name += ".pptx";
            File dir = new File(com.shuochen.util.StoragePaths.workspaceRoot(), "PPT");
            File out = a.has("path") && !a.get("path").getAsString().trim().isEmpty()
                    ? new File(a.get("path").getAsString().trim()) : new File(dir, name);
            com.google.gson.JsonObject deck = new com.google.gson.JsonObject();
            deck.addProperty("title", title);
            deck.addProperty("subtitle", subtitle);
            deck.add("slides", slides);
            com.shuochen.util.PptxWriter.write(out, deck);
            Result r = ok("PPT 已生成：" + out.getAbsolutePath(), null);
            r.data.put("path", out.getAbsolutePath());
            r.data.put("slides", slides.size() + 1);
            r.data.put("size", out.length());
            return r;
        } catch (Throwable e) {
            return fail("PPT 生成失败：" + (e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage()));
        }
    }

    private static Result svg_create(Context c, JsonObject a) {
        try {
            String svg = a.has("svg") ? a.get("svg").getAsString() : "";
            if (svg.trim().isEmpty()) return fail("请提供 svg 代码，从 <svg ...> 到 </svg>");
            int w = a.has("width") ? Math.max(128, Math.min(2048, a.get("width").getAsInt())) : 1024;
            int h = a.has("height") ? Math.max(128, Math.min(2048, a.get("height").getAsInt())) : 1024;
            LocalImageGenerator.Options o = new LocalImageGenerator.Options();
            o.width = w; o.height = h; o.quality = Math.max(w, h);
            o.background = a.has("background") ? a.get("background").getAsString() : "#ffffff";
            o.filename = "svg_" + System.currentTimeMillis() + ".png";
            LocalImageGenerator.Result g = LocalImageGenerator.renderDraft(c, o, svg);
            File dir = new File(ws(c), "code"); dir.mkdirs();
            File svgFile = new File(dir, "svg_" + System.currentTimeMillis() + ".svg");
            com.shuochen.util.FileIo.write(svgFile, svg.getBytes(StandardCharsets.UTF_8));
            Result r = new Result(); r.ok = true;
            r.summary = "SVG 已渲染为图片：" + g.file.getName() + "\n源码：" + rel(c, svgFile);
            r.path = g.file.getAbsolutePath(); r.action = "create";
            r.data.put("svg_path", svgFile.getAbsolutePath());
            r.data.put("visual", "svg");
            return r;
        } catch (Throwable e) {
            return fail("SVG 渲染失败：" + (e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage()));
        }
    }

    private static Result html_preview(Context c, JsonObject a) {
        try {
            String html = a.has("html") ? a.get("html").getAsString() : "";
            String path = a.has("path") ? a.get("path").getAsString() : "";
            if (html.isEmpty() && !path.isEmpty()) {
                File f = resolve(c, path);
                if (!f.isFile()) return fail("HTML 文件不存在：" + path);
                html = new String(com.shuochen.util.FileIo.readAllBytes(f), StandardCharsets.UTF_8);
            }
            if (html.trim().isEmpty()) return fail("请提供 html 代码或已有文件 path");
            File dir = new File(ws(c), "preview"); dir.mkdirs();
            File f = new File(dir, "web_" + System.currentTimeMillis() + ".html");
            com.shuochen.util.FileIo.write(f, html.getBytes(StandardCharsets.UTF_8));
            boolean open = !a.has("open") || a.get("open").getAsBoolean();
            if (open) com.shuochen.ui.CodePreviewActivity.open(c, f.getAbsolutePath(), "html",
                    a.has("title") ? a.get("title").getAsString() : "网页预览", null);
            Result r = new Result(); r.ok = true;
            r.summary = "网页已保存：" + rel(c, f) + (open ? "，已在应用内打开预览。" : "");
            r.path = f.getAbsolutePath(); r.action = "create";
            r.data.put("html_path", f.getAbsolutePath());
            return r;
        } catch (Throwable e) {
            return fail("网页预览失败：" + (e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage()));
        }
    }

    private static Result python_run(Context c, JsonObject a) {
        try {
            String code = a.has("code") ? a.get("code").getAsString() : "";
            String path = a.has("path") ? a.get("path").getAsString() : "";
            if (code.isEmpty() && !path.isEmpty()) {
                File f = resolve(c, path);
                if (!f.isFile()) return fail("Python 文件不存在：" + path);
                code = new String(com.shuochen.util.FileIo.readAllBytes(f), StandardCharsets.UTF_8);
            }
            if (code.trim().isEmpty()) return fail("请提供 code 或 path");
            File dir = new File(ws(c), "code"); dir.mkdirs();
            File f = new File(dir, "py_" + System.currentTimeMillis() + ".py");
            com.shuochen.util.FileIo.write(f, code.getBytes(StandardCharsets.UTF_8));
            MiniPython.Result out = MiniPython.run(code);
            Result r = new Result(); r.ok = out.ok;
            String text = out.output == null ? "" : out.output;
            r.summary = out.ok ? ("运行完成" + (text.isEmpty() ? "（无输出）" : "：\n" + text))
                    : ("内置 Python 沙箱无法运行：\n" + out.error + (text.isEmpty() ? "" : "\n\n已输出：\n" + text));
            r.data.put("output", text);
            r.data.put("code_path", f.getAbsolutePath());
            if (out.ok && a.has("preview") && a.get("preview").getAsBoolean()) {
                com.shuochen.ui.CodePreviewActivity.open(c, f.getAbsolutePath(), "py", "Python 小工具", text);
            }
            return r;
        } catch (Throwable e) {
            return fail("Python 运行失败：" + (e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage()));
        }
    }

    private static Result code_preview(Context c, JsonObject a) {
        try {
            String path = a.has("path") ? a.get("path").getAsString() : "";
            File f = resolve(c, path);
            if (!f.isFile()) return fail("文件不存在：" + path);
            String type = a.has("type") ? a.get("type").getAsString() : "";
            if (type.isEmpty()) {
                String n = f.getName().toLowerCase(Locale.ROOT);
                type = n.endsWith(".html") || n.endsWith(".htm") ? "html"
                        : n.endsWith(".svg") ? "svg" : n.endsWith(".py") ? "py" : "txt";
            }
            com.shuochen.ui.CodePreviewActivity.open(c, f.getAbsolutePath(), type,
                    a.has("title") ? a.get("title").getAsString() : f.getName(),
                    a.has("output") ? a.get("output").getAsString() : null);
            return ok("已在应用内打开预览：" + rel(c, f), f);
        } catch (Throwable e) {
            return fail("打开预览失败：" + (e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage()));
        }
    }

    // ===================== 文件 =====================
    private static File ws(Context c) { return Config.workspaceDir(c); }

    /** 相对工作区解析路径，防止 ../ 逃逸 */
    private static File resolve(Context c, String p) {
        File base = ws(c);
        if (p == null || p.isEmpty()) return base;
        if (p.startsWith("/")) p = p.substring(1);
        File f = new File(base, p);
        try {
            String root = base.getCanonicalPath();
            String fp = f.getCanonicalPath();
            if (fp.equals(root) || fp.startsWith(root + File.separator)) return f;
        } catch (Exception ignored) {}
        return base;
    }

    private static String rel(Context c, File f) {
        try {
            String r = ws(c).getCanonicalPath();
            String fp = f.getCanonicalPath();
            if (fp.equals(r)) return "";
            return fp.substring(r.length() + 1);
        } catch (Exception e) { return f.getName(); }
    }

    private static Result file_write(Context c, JsonObject a, boolean mkdir) throws Exception {
        String path = a.has("path") ? a.get("path").getAsString() : "";
        String content = a.has("content") ? a.get("content").getAsString() : (a.has("text") ? a.get("text").getAsString() : "");
        File f = resolve(c, path);
        if (f.getParentFile() != null) f.getParentFile().mkdirs();
        com.shuochen.util.FileIo.write(f, content.getBytes(StandardCharsets.UTF_8));
        return ok("已写入文件 " + rel(c, f), f);
    }

    private static Result file_append(Context c, JsonObject a) throws Exception {
        String path = a.has("path") ? a.get("path").getAsString() : "";
        String content = a.has("content") ? a.get("content").getAsString() : "";
        File f = resolve(c, path);
        if (f.getParentFile() != null) f.getParentFile().mkdirs();
        com.shuochen.util.FileIo.append(f, content.getBytes(StandardCharsets.UTF_8));
        return ok("已追加到 " + rel(c, f), null);
    }

    private static Result file_mkdir(Context c, JsonObject a) {
        String path = a.has("path") ? a.get("path").getAsString() : "";
        File f = resolve(c, path);
        if (!f.exists() && !f.mkdirs()) return fail("创建目录失败: " + path);
        return ok("已创建目录 " + rel(c, f), null);
    }

    private static Result file_read(Context c, JsonObject a) throws Exception {
        String path = a.has("path") ? a.get("path").getAsString() : "";
        File f = resolve(c, path);
        if (!f.exists()) return fail("文件不存在: " + path);
        String txt = new String(com.shuochen.util.FileIo.readAllBytes(f), StandardCharsets.UTF_8);
        Result r = ok("已读取 " + rel(c, f) + "（" + txt.length() + " 字符）", null);
        r.data.put("content", txt); r.data.put("path", rel(c, f));
        return r;
    }

    private static Result file_readLines(Context c, JsonObject a) throws Exception {
        String path = a.has("path") ? a.get("path").getAsString() : "";
        int start = a.has("start") ? a.get("start").getAsInt() : 1;
        int count = a.has("count") ? a.get("count").getAsInt() : 100;
        File f = resolve(c, path);
        if (!f.exists()) return fail("文件不存在: " + path);
        List<String> lines = com.shuochen.util.FileIo.readAllLines(f);
        List<String> out = new ArrayList<>();
        for (int i = Math.max(0, start - 1); i < Math.min(lines.size(), Math.max(0, start - 1) + count); i++) out.add(lines.get(i));
        Result r = ok("共 " + lines.size() + " 行，返回 " + out.size() + " 行", null);
        r.data.put("lines", out); r.data.put("total", lines.size());
        return r;
    }

    private static Result file_list(Context c, JsonObject a, boolean recursive) {
        String path = a.has("path") ? a.get("path").getAsString() : (a.has("dir") ? a.get("dir").getAsString() : "");
        File f = resolve(c, path);
        if (!f.exists() || !f.isDirectory()) return fail("目录不存在: " + path);
        List<Map<String, Object>> items = new ArrayList<>();
        collectFiles(f, items, 0, a.has("max_depth") ? a.get("max_depth").getAsInt() : 4);
        Result r = ok("目录 " + rel(c, f) + " 共 " + items.size() + " 项" + (recursive ? "（含子目录）" : ""), null);
        r.data.put("files", items); r.data.put("path", rel(c, f));
        return r;
    }

    private static void collectFiles(File dir, List<Map<String, Object>> out, int depth, int maxDepth) {
        File[] fs = dir.listFiles();
        if (fs == null || depth > maxDepth) return;
        for (File f : fs) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("name", f.getName());
            m.put("dir", f.isDirectory());
            m.put("size", f.isFile() ? f.length() : 0);
            m.put("path", f.getAbsolutePath());
            out.add(m);
            if (f.isDirectory()) collectFiles(f, out, depth + 1, maxDepth);
        }
    }

    private static Result file_types(Context c, JsonObject a) {
        String path = a.has("path") ? a.get("path").getAsString() : "";
        File f = resolve(c, path);
        if (!f.exists() || !f.isDirectory()) return fail("目录不存在: " + path);
        Map<String, Integer> m = new LinkedHashMap<>();
        for (File x : f.listFiles()) {
            String ext = x.isDirectory() ? "文件夹" : x.getName().contains(".") ? x.getName().substring(x.getName().lastIndexOf('.') + 1).toLowerCase() : "无扩展名";
            m.put(ext, m.getOrDefault(ext, 0) + 1);
        }
        Result r = ok("类型统计完成", null);
        r.data.put("counts", m);
        return r;
    }

    private static Result file_rename(Context c, JsonObject a) {
        String path = a.has("path") ? a.get("path").getAsString() : "";
        String name = a.has("new_name") ? a.get("new_name").getAsString() : (a.has("newName") ? a.get("newName").getAsString() : "");
        File f = resolve(c, path);
        File dest = new File(f.getParentFile(), name);
        if (!f.exists()) return fail("文件不存在: " + path);
        if (!f.renameTo(dest)) return fail("重命名失败");
        return ok("已重命名为 " + rel(c, dest), null);
    }

    private static Result file_delete(Context c, JsonObject a) {
        String path = a.has("path") ? a.get("path").getAsString() : "";
        File f = resolve(c, path);
        if (!f.exists()) return fail("文件不存在: " + path);
        if (!deleteR(f)) return fail("删除失败: " + path);
        return ok("已删除 " + rel(c, f), null);
    }

    private static boolean deleteR(File f) {
        if (f.isDirectory()) {
            File[] fs = f.listFiles();
            if (fs != null) for (File x : fs) deleteR(x);
        }
        return f.delete();
    }

    private static Result file_copy(Context c, JsonObject a) throws Exception {
        String path = a.has("path") ? a.get("path").getAsString() : "";
        String dest = a.has("dest") ? a.get("dest").getAsString() : "";
        File src = resolve(c, path), dst = resolve(c, dest);
        if (!src.exists()) return fail("文件不存在: " + path);
        if (dst.getParentFile() != null) dst.getParentFile().mkdirs();
        com.shuochen.util.FileIo.copy(src, dst);
        return ok("已复制到 " + rel(c, dst), null);
    }

    private static Result file_edit(Context c, JsonObject a) throws Exception {
        String path = a.has("path") ? a.get("path").getAsString() : "";
        String find = a.has("find") ? a.get("find").getAsString() : "";
        String replace = a.has("replace") ? a.get("replace").getAsString() : "";
        File f = resolve(c, path);
        if (!f.exists()) return fail("文件不存在: " + path);
        String content = new String(com.shuochen.util.FileIo.readAllBytes(f), StandardCharsets.UTF_8);
        if (!content.contains(find)) return fail("未找到待替换文本");
        content = content.replace(find, replace);
        com.shuochen.util.FileIo.write(f, content.getBytes(StandardCharsets.UTF_8));
        return ok("已编辑 " + rel(c, f) + "（替换 1 处）", f);
    }

    private static Result file_info(Context c, JsonObject a) {
        String path = a.has("path") ? a.get("path").getAsString() : "";
        File f = resolve(c, path);
        if (!f.exists()) return fail("文件不存在: " + path);
        Result r = ok("文件信息: " + rel(c, f), null);
        r.data.put("name", f.getName());
        r.data.put("dir", f.isDirectory());
        r.data.put("size", f.length());
        r.data.put("path", rel(c, f));
        r.data.put("modified", new Date(f.lastModified()).toString());
        return r;
    }

    private static Result file_touch(Context c, JsonObject a) throws Exception {
        String path = a.has("path") ? a.get("path").getAsString() : "";
        File f = resolve(c, path);
        if (f.getParentFile() != null) f.getParentFile().mkdirs();
        if (!f.exists()) f.createNewFile();
        f.setLastModified(System.currentTimeMillis());
        return ok("已更新 " + rel(c, f), null);
    }

    private static Result file_readJson(Context c, JsonObject a) throws Exception {
        String path = a.has("path") ? a.get("path").getAsString() : "";
        String key = a.has("key") ? a.get("key").getAsString() : "";
        File f = resolve(c, path);
        if (!f.exists()) return fail("文件不存在: " + path);
        JsonElement el = JsonParser.parseString(new String(com.shuochen.util.FileIo.readAllBytes(f), StandardCharsets.UTF_8));
        if (!key.isEmpty()) {
            if (el.isJsonObject() && el.getAsJsonObject().has(key)) el = el.getAsJsonObject().get(key);
            else return fail("JSON 中没有键: " + key);
        }
        Result r = ok("已读取 JSON 值", null);
        r.data.put("value", el.toString());
        return r;
    }

    private static Result file_find(Context c, JsonObject a) throws Exception {
        String dir = a.has("dir") ? a.get("dir").getAsString() : (a.has("path") ? a.get("path").getAsString() : "");
        String q = a.has("query") ? a.get("query").getAsString() : "";
        String pattern = a.has("pattern") ? a.get("pattern").getAsString() : "";
        File f = resolve(c, dir);
        List<String> hits = new ArrayList<>();
        Pattern p = pattern.isEmpty() ? null : Pattern.compile(pattern);
        collectFind(f, q, p, hits, 0, 30);
        Result r = ok("找到 " + hits.size() + " 处匹配", null);
        r.data.put("matches", hits);
        return r;
    }

    private static void collectFind(File f, String q, Pattern pat, List<String> out, int depth, int max) {
        if (depth > 3 || out.size() >= max) return;
        File[] fs = f.listFiles();
        if (fs == null) return;
        for (File x : fs) {
            if (x.isFile() && x.length() < 512 * 1024) {
                try {
                    String s = new String(com.shuochen.util.FileIo.readAllBytes(x), StandardCharsets.UTF_8);
                    if (pat != null && pat.matcher(s).find() || !q.isEmpty() && s.contains(q)) out.add(x.getAbsolutePath());
                } catch (Exception ignored) {}
            } else if (x.isDirectory()) collectFind(x, q, pat, out, depth + 1, max);
        }
    }

    private static Result file_b64To(Context c, JsonObject a) throws Exception {
        String path = a.has("path") ? a.get("path").getAsString() : "";
        File f = resolve(c, path);
        if (!f.exists()) return fail("文件不存在: " + path);
        byte[] b = com.shuochen.util.FileIo.readAllBytes(f);
        Result r = ok("已编码为 Base64（" + b.length + " 字节）", null);
        r.data.put("base64", Base64.encodeToString(b, Base64.NO_WRAP));
        return r;
    }

    private static Result file_FromToFile(Context c, JsonObject a) throws Exception {
        String base64 = a.has("base64") ? a.get("base64").getAsString() : "";
        String path = a.has("path") ? a.get("path").getAsString() : "";
        byte[] b = Base64.decode(base64, Base64.DEFAULT);
        File f = resolve(c, path);
        if (f.getParentFile() != null) f.getParentFile().mkdirs();
        com.shuochen.util.FileIo.write(f, b);
        return ok("已写入 " + rel(c, f) + "（" + b.length + " 字节）", f);
    }

    private static Result file_countLines(Context c, JsonObject a) throws Exception {
        String path = a.has("path") ? a.get("path").getAsString() : "";
        File f = resolve(c, path);
        if (!f.exists()) return fail("文件不存在: " + path);
        int n = com.shuochen.util.FileIo.readAllLines(f).size();
        Result r = ok(rel(c, f) + " 共 " + n + " 行", null);
        r.data.put("count", n);
        return r;
    }

    private static Result file_hash(Context c, JsonObject a) throws Exception {
        String path = a.has("path") ? a.get("path").getAsString() : "";
        String alg = a.has("algorithm") ? a.get("algorithm").getAsString() : "md5";
        File f = resolve(c, path);
        if (!f.exists()) return fail("文件不存在: " + path);
        byte[] b = com.shuochen.util.FileIo.readAllBytes(f);
        String h = hashBytes(b, alg);
        Result r = ok(rel(c, f) + " 的 " + alg + ": " + h, null);
        r.data.put("hash", h);
        return r;
    }

    private static Result file_zip(Context c, JsonObject a) throws Exception {
        String outPath = a.has("out") ? a.get("out").getAsString() : (a.has("path") ? a.get("path").getAsString() : "");
        JsonArray arr = a.has("paths") ? a.getAsJsonArray("paths") : a.has("files") ? a.getAsJsonArray("files") : null;
        if (arr == null) return fail("缺少 paths");
        File outFile = resolve(c, outPath);
        if (outFile.getParentFile() != null) outFile.getParentFile().mkdirs();
        try (ZipOutputStream zos = new ZipOutputStream(new FileOutputStream(outFile))) {
            for (JsonElement e : arr) {
                File f = resolve(c, e.getAsString());
                zipAdd(zos, f, f.getName());
            }
        }
        return ok("已打包到 " + rel(c, outFile), outFile);
    }

    private static void zipAdd(ZipOutputStream zos, File f, String base) throws Exception {
        if (f.isDirectory()) {
            File[] fs = f.listFiles();
            if (fs != null) for (File x : fs) zipAdd(zos, x, base + "/" + x.getName());
        } else if (f.exists()) {
            zos.putNextEntry(new ZipEntry(base));
            com.shuochen.util.FileIo.copy(f, zos);
            zos.closeEntry();
        }
    }

    private static Result file_unzip(Context c, JsonObject a) throws Exception {
        String path = a.has("path") ? a.get("path").getAsString() : "";
        String dest = a.has("dest") ? a.get("dest").getAsString() : ".unzip_" + System.currentTimeMillis();
        File f = resolve(c, path);
        File d = resolve(c, dest);
        if (!f.exists()) return fail("文件不存在: " + path);
        d.mkdirs();
        try (ZipInputStream zis = new ZipInputStream(new FileInputStream(f))) {
            ZipEntry e;
            while ((e = zis.getNextEntry()) != null) {
                File out = new File(d, e.getName());
                if (e.isDirectory()) out.mkdirs();
                else {
                    out.getParentFile().mkdirs();
                    try (OutputStream os = new FileOutputStream(out)) {
                        byte[] buf = new byte[8192]; int n;
                        while ((n = zis.read(buf)) > 0) os.write(buf, 0, n);
                    }
                }
            }
        }
        return ok("已解压到 " + rel(c, d), null);
    }

    // ================= 终端 =================
    private static Result shell(Context c, JsonObject a) {
        String command = a.has("command") ? a.get("command").getAsString() : "";
        if (command.isEmpty()) return fail("缺少 command");
        Long conv = CUR_CONV.get();
        long convId = conv == null ? 0 : conv;
        // 高危命令：执行前弹确认卡（用户点允许才跑，拒绝直接中止）
        String risk = Risky.check(command);
        if (risk != null) {
            String cmdId = "hrd_" + java.util.UUID.randomUUID().toString().substring(0, 8);
            boolean allow = LocalEngine.awaitShellConfirm(convId, cmdId, command, risk);
            if (!allow) {
                return fail("用户拒绝了高危命令，未执行：" + command);
            }
        }
        return shellBlock(c, convId, command);
    }

    private static Result shellBlock(Context c, long convId, String command) {
        final String cmdId = "log_" + java.util.UUID.randomUUID().toString().substring(0, 8);
        final Map<String, Object> holder = new HashMap<>();
        final Object lock = new Object();
        final long[] lastChunkTs = { System.currentTimeMillis() }; // 最后一次输出的时间
        // 临时命令行会话：命令开始即创建/续期 15 分钟滑动窗口，供侧边栏圆形按钮实时查看
        com.shuochen.util.CommandSessionManager.get(c).onCommandStart(cmdId, command);
        // 立即在聊天里建日志卡并回显命令：不再出现“AI 说开始，界面什么都没有”的空窗
        String echo = command.length() > 300 ? command.substring(0, 300) + "…" : command;
        LocalEngine.pushCommandLog(convId, cmdId, "$ " + echo + "\n");
        // 长时间无输出的命令也要让用户看到“还在跑”，每 5 秒写一条心跳到同一张日志卡。
        final java.util.concurrent.atomic.AtomicBoolean alive = new java.util.concurrent.atomic.AtomicBoolean(true);
        Thread heartbeat = new Thread(() -> {
            int sec = 0;
            try {
                while (alive.get()) {
                    Thread.sleep(5000);
                    if (!alive.get()) break;
                    sec += 5;
                    String tick = "[" + com.shuochen.util.T.get(c, "terminal_running") + " " + sec + "s]\n";
                    LocalEngine.pushCommandLog(convId, cmdId, tick);
                    com.shuochen.util.CommandSessionManager.get(c).onChunk(cmdId, tick);
                }
            } catch (InterruptedException ignored) { }
        }, "cmd-heartbeat");
        heartbeat.setDaemon(true);
        heartbeat.start();
        try {
            TerminalManager.execCommandStream(c, command, chunk -> {
                if (chunk != null && !chunk.isEmpty()) {
                    lastChunkTs[0] = System.currentTimeMillis();
                    LocalEngine.pushCommandLog(convId, cmdId, chunk);
                    com.shuochen.util.CommandSessionManager.get(c).onChunk(cmdId, chunk);
                }
            }, done -> {
                holder.putAll(done);
                synchronized (lock) { lock.notifyAll(); }
            });
            // 等待结束：基础 2 分钟；期间持续有输出则自动续期（上限 10 分钟），长任务不被误杀
            long deadline = System.currentTimeMillis() + 120_000L;
            long hardDeadline = System.currentTimeMillis() + 600_000L;
            synchronized (lock) {
                while (holder.isEmpty()) {
                    long now = System.currentTimeMillis();
                    if (now >= hardDeadline) break;
                    if (now >= deadline) {
                        long idle = now - lastChunkTs[0];
                        if (idle > 30_000L) break;         // 超时且 30s 无输出：判定超时
                        deadline = now + 30_000L;          // 刚有输出：续期
                    }
                    long waitMs = Math.min(deadline, hardDeadline) - now;
                    if (waitMs <= 0) break;
                    lock.wait(waitMs);
                }
            }
        } catch (Exception e) {
            alive.set(false);
            com.shuochen.util.CommandSessionManager.get(c).onCommandEnd(cmdId, false);
            return fail("执行失败: " + e.getMessage());
        }
        alive.set(false);
        boolean ok = Boolean.TRUE.equals(holder.get("ok"));
        String out = String.valueOf(holder.getOrDefault("output", ""));
        // 会话输出已由 chunk 回调逐块推送，无需在此重复写入完整 output
        com.shuochen.util.CommandSessionManager.get(c).onCommandEnd(cmdId, ok);
        LocalEngine.closeCommandLog(convId, cmdId, ok);
        Result r = ok ? okResult("命令执行完成", null) : fail(String.valueOf(holder.get("msg")));
        r.data.put("output", out.length() > 4000 ? out.substring(0, 4000) + "…" : out);
        return r;
    }

    private static Result shell_status(Context c, JsonObject a) {
        boolean installed = TerminalManager.isInstalled(c);
        Result r = ok(installed ? "终端系统已安装" : "终端系统未安装", null);
        r.data.put("installed", installed);
        r.data.put("rootfs", TerminalManager.rootfsDir(c).getAbsolutePath());
        return r;
    }

    /** AI 主动关闭临时命令行会话：清理会话状态并隐藏侧边栏按钮 */
    private static Result shell_close(Context c) {
        com.shuochen.util.CommandSessionManager mgr = com.shuochen.util.CommandSessionManager.get(c);
        boolean had = mgr.isActive();
        mgr.close();
        return ok(had ? "命令行会话已关闭" : "当前没有进行中的命令行会话", null);
    }

    // ================= 网络 =================
    private static Result net_fetchText(Context c, JsonObject a) throws Exception {
        String url = a.has("url") ? a.get("url").getAsString() : "";
        if (url.isEmpty()) return fail("缺少 URL");
        Request req = new Request.Builder().url(url).header("User-Agent", "Mozilla/5.0").build();
        try (Response resp = HTTP.newCall(req).execute()) {
            String body = resp.body() != null ? resp.body().string() : "";
            Result r = ok("已抓取 " + body.length() + " 字符", null);
            r.data.put("content", body.length() > 8000 ? body.substring(0, 8000) : body);
            r.data.put("url", url);
            return r;
        }
    }

    private static Result net_webSearch(Context c, JsonObject a) throws Exception {
        String q = a.has("query") ? a.get("query").getAsString().trim() : "";
        if (q.isEmpty()) return fail("缺少 query");
        int limit = a.has("limit") ? Math.max(1, Math.min(10, a.get("limit").getAsInt())) : 6;
        String url = "https://www.bing.com/search?format=rss&q=" + URLEncoder.encode(q, "UTF-8");
        Request req = new Request.Builder().url(url)
                .header("User-Agent", "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 Chrome/120 Mobile Safari/537.36")
                .header("Accept-Language", "zh-CN,zh;q=0.9,en;q=0.6").build();
        String body;
        try (Response resp = HTTP.newCall(req).execute()) {
            if (!resp.isSuccessful() || resp.body() == null) return fail("搜索失败: HTTP " + resp.code());
            body = resp.body().string();
        }
        Matcher m = Pattern.compile("<item>(.*?)</item>", Pattern.DOTALL).matcher(body);
        JsonArray arr = new JsonArray();
        StringBuilder out = new StringBuilder();
        int n = 0;
        while (m.find() && n < limit) {
            String item = m.group(1);
            String title = xmlTag(item, "title");
            String link = xmlTag(item, "link");
            String desc = xmlTag(item, "description");
            if (title.isEmpty() || link.isEmpty()) continue;
            JsonObject o = new JsonObject();
            o.addProperty("title", title); o.addProperty("url", link); o.addProperty("snippet", desc);
            arr.add(o);
            out.append(n + 1).append(". ").append(title).append("\n   ").append(link).append("\n   ").append(desc).append("\n");
            n++;
        }
        if (n == 0) return fail("没有搜索到结果，请换关键词或直接用 fetch_url_text 打开指定网址");
        Result r = ok("搜索到 " + n + " 条结果：\n" + out, null);
        r.data.put("results", arr);
        r.data.put("query", q);
        return r;
    }

    private static String xmlTag(String xml, String tag) {
        Matcher m = Pattern.compile("<" + tag + ">(.*?)</" + tag + ">", Pattern.DOTALL).matcher(xml);
        if (!m.find()) return "";
        String v = m.group(1).trim();
        if (v.startsWith("<![CDATA[") && v.endsWith("]]>")) v = v.substring(9, v.length() - 3);
        v = v.replaceAll("<[^>]+>", " ")
                .replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">")
                .replace("&quot;", "\"").replace("&#39;", "'").replace("&nbsp;", " ");
        return v.replaceAll("\\s+", " ").trim();
    }

    private static Result pet_control(Context c, JsonObject a) {
        String action = a.has("action") ? a.get("action").getAsString().trim() : "status";
        try {
            switch (action) {
                case "show":
                    com.shuochen.util.PetStore.setEnabled(c, true);
                    if (!com.shuochen.service.PetService.canOverlay(c)) {
                        Result r = fail("已开启宠物插件，但缺少“显示在其他应用上层”权限。请到 设置 → 桌面宠物 授权悬浮窗。");
                        r.action = "pet_overlay";
                        return r;
                    }
                    com.shuochen.service.PetService.start(c);
                    return ok("小鲸鱼已出现在屏幕上", null);
                case "hide":
                    com.shuochen.util.PetStore.setEnabled(c, false);
                    com.shuochen.service.PetService.stop(c);
                    return ok("已隐藏桌面宠物（插件仍保留，可在设置里重新开启）", null);
                case "feed":
                    com.shuochen.util.PetStore.feed(c);
                    com.shuochen.service.PetService.say(c, com.shuochen.util.T.get(c, "pet_fed"));
                    return ok("已喂食。" + com.shuochen.util.PetStore.statusText(c), null);
                case "play":
                    com.shuochen.util.PetStore.play(c);
                    com.shuochen.service.PetService.say(c, com.shuochen.util.T.get(c, "pet_played"));
                    return ok("已陪它玩了一会儿。" + com.shuochen.util.PetStore.statusText(c), null);
                case "sleep":
                    com.shuochen.util.PetStore.sleep(c);
                    com.shuochen.service.PetService.say(c, com.shuochen.util.T.get(c, "pet_sleeping"));
                    return ok("小鲸鱼去睡觉了。" + com.shuochen.util.PetStore.statusText(c), null);
                case "appearance": {
                    String skin = a.has("skin") ? a.get("skin").getAsString().trim() : "whale_blue";
                    if (!skin.matches("whale_blue|whale_pink|cat|dog|robot|custom")) {
                        return fail("不支持的宠物形象：" + skin + "；可选 whale_blue/whale_pink/cat/dog/robot");
                    }
                    com.shuochen.util.PetStore.setAppearance(c, skin);
                    com.shuochen.service.PetService.stop(c);
                    com.shuochen.service.PetService.start(c);
                    return ok("宠物形象已切换为 " + com.shuochen.util.PetStore.appearanceName(c), null);
                }
                case "say":
                    String text = a.has("text") ? a.get("text").getAsString().trim() : "";
                    if (text.isEmpty()) return fail("缺少 text");
                    com.shuochen.service.PetService.say(c, text);
                    return ok("小鲸鱼说：" + text, null);
                default:
                    Result r = ok("桌面宠物状态", null);
                    r.summary = com.shuochen.util.PetStore.name(c) + "\n" + com.shuochen.util.PetStore.statusText(c)
                            + "\n插件：" + (com.shuochen.util.PetStore.isEnabled(c) ? "已启用" : "已关闭")
                            + "；悬浮窗：" + (com.shuochen.service.PetService.canOverlay(c) ? "已授权" : "未授权")
                            + "；形象：" + com.shuochen.util.PetStore.appearanceName(c);
                    r.data.put("fullness", com.shuochen.util.PetStore.fullness(c));
                    r.data.put("energy", com.shuochen.util.PetStore.energy(c));
                    r.data.put("mood", com.shuochen.util.PetStore.mood(c));
                    r.data.put("enabled", com.shuochen.util.PetStore.isEnabled(c));
                    r.data.put("overlay", com.shuochen.service.PetService.canOverlay(c));
                    r.data.put("appearance", com.shuochen.util.PetStore.appearance(c));
                    return r;
            }
        } catch (Throwable t) {
            return fail("宠物操作失败：" + (t.getMessage() == null ? t.getClass().getSimpleName() : t.getMessage()));
        }
    }

    private static Result github_api(Context c, JsonObject a) throws Exception {
        String token = com.shuochen.util.GitHubAuth.token(c);
        if (token.isEmpty()) {
            Result r = fail("还没有授权 GitHub。请到 设置 → GitHub 账号授权 粘贴 Personal Access Token。");
            r.action = "github_auth";
            return r;
        }
        String path = a.has("path") ? a.get("path").getAsString().trim() : "";
        if (path.isEmpty()) return fail("缺少 path，例如 /user 或 /repos/owner/repo/issues");
        if (!path.startsWith("/") || path.startsWith("//") || path.contains("://")) {
            return fail("path 必须是 GitHub API 路径，例如 /user，不能是完整外链");
        }
        String method = a.has("method") ? a.get("method").getAsString().toUpperCase(Locale.ROOT) : "GET";
        if (!method.equals("GET") && !method.equals("POST") && !method.equals("PATCH")
                && !method.equals("PUT") && !method.equals("DELETE")) method = "GET";
        String body = a.has("body") ? a.get("body").getAsString() : "";
        Request.Builder rb = new Request.Builder()
                .url("https://api.github.com" + path)
                .header("Authorization", "Bearer " + token)
                .header("Accept", "application/vnd.github+json")
                .header("User-Agent", "deepseek-feiwu-v5");
        if (body != null && !body.trim().isEmpty() && !method.equals("GET") && !method.equals("DELETE")) {
            rb.method(method, RequestBody.create(MediaType.parse("application/json; charset=utf-8"), body));
        } else {
            rb.method(method, method.equals("GET") || method.equals("DELETE") ? null
                    : RequestBody.create(MediaType.parse("application/json; charset=utf-8"), ""));
        }
        try (Response resp = HTTP.newCall(rb.build()).execute()) {
            String out = resp.body() == null ? "" : resp.body().string();
            String rate = resp.header("X-RateLimit-Remaining", "");
            if (resp.code() == 401) {
                Result r = fail("GitHub Token 已失效，请到 设置 → GitHub 账号授权 重新登录");
                r.action = "github_auth";
                return r;
            }
            Result r = ok("GitHub API " + method + " " + path + " → HTTP " + resp.code()
                    + (rate.isEmpty() ? "" : "（剩余配额 " + rate + "）"), null);
            r.data.put("status", resp.code());
            r.data.put("body", out.length() > 10000 ? out.substring(0, 10000) + "…" : out);
            r.data.put("rate_remaining", rate);
            return r;
        }
    }

    private static Result weather(Context c, JsonObject a) {
        double lat = a.has("lat") ? a.get("lat").getAsDouble() : 0;
        double lon = a.has("lon") ? a.get("lon").getAsDouble() : 0;
        if (lat == 0 && lon == 0) return fail("缺少经纬度：先调用 get_location 获取当前位置");
        try {
            String url = "https://api.open-meteo.com/v1/forecast?latitude=" + lat + "&longitude=" + lon
                    + "&current=temperature_2m,relative_humidity_2m,apparent_temperature,weather_code,wind_speed_10m"
                    + "&daily=weather_code,temperature_2m_max,temperature_2m_min,precipitation_probability_max"
                    + "&timezone=auto&forecast_days=3";
            Request req = new Request.Builder().url(url).header("User-Agent", "DeepSeekFeiwu/5.4").build();
            String body;
            try (Response resp = HTTP.newCall(req).execute()) {
                if (!resp.isSuccessful() || resp.body() == null) return fail("天气接口失败: HTTP " + resp.code());
                body = resp.body().string();
            }
            JsonObject root = JsonParser.parseString(body).getAsJsonObject();
            JsonObject cur = root.getAsJsonObject("current");
            JsonObject daily = root.getAsJsonObject("daily");
            double t = cur.get("temperature_2m").getAsDouble();
            double feels = cur.get("apparent_temperature").getAsDouble();
            int hum = cur.get("relative_humidity_2m").getAsInt();
            double wind = cur.get("wind_speed_10m").getAsDouble();
            int code = cur.get("weather_code").getAsInt();
            StringBuilder sb = new StringBuilder();
            sb.append("当前 ").append(weatherText(code)).append("，").append(Math.round(t)).append("℃")
              .append("（体感 ").append(Math.round(feels)).append("℃），湿度 ").append(hum)
              .append("%，风速 ").append(Math.round(wind)).append(" km/h。\n");
            JsonArray dates = daily.getAsJsonArray("time");
            JsonArray codes = daily.getAsJsonArray("weather_code");
            JsonArray maxs = daily.getAsJsonArray("temperature_2m_max");
            JsonArray mins = daily.getAsJsonArray("temperature_2m_min");
            JsonArray rains = daily.getAsJsonArray("precipitation_probability_max");
            for (int i = 0; i < dates.size(); i++) {
                sb.append(dates.get(i).getAsString()).append("：")
                  .append(weatherText(codes.get(i).getAsInt())).append("，")
                  .append(Math.round(mins.get(i).getAsDouble())).append("~")
                  .append(Math.round(maxs.get(i).getAsDouble())).append("℃，降水概率 ")
                  .append(rains.get(i).isJsonNull() ? 0 : rains.get(i).getAsInt()).append("%\n");
            }
            Result r = ok(sb.toString().trim(), null);
            r.data.put("current_temp", t); r.data.put("weather", weatherText(code));
            r.data.put("forecast", sb.toString());
            return r;
        } catch (Exception e) {
            return fail("天气查询失败: " + e.getMessage());
        }
    }

    private static String weatherText(int code) {
        if (code == 0) return "晴";
        if (code <= 2) return "少云";
        if (code == 3) return "阴";
        if (code == 45 || code == 48) return "雾";
        if (code >= 51 && code <= 57) return "毛毛雨";
        if (code >= 61 && code <= 67) return "雨";
        if (code >= 71 && code <= 77) return "雪";
        if (code >= 80 && code <= 82) return "阵雨";
        if (code >= 85 && code <= 86) return "阵雪";
        if (code >= 95) return "雷雨";
        return "未知天气";
    }

    private static Result net_httpGet(Context c, JsonObject a) throws Exception {
        String url = a.has("url") ? a.get("url").getAsString() : (a.has("path") ? a.get("path").getAsString() : "");
        Request req = new Request.Builder().url(url).header("User-Agent", "Mozilla/5.0").build();
        try (Response resp = HTTP.newCall(req).execute()) {
            String body = resp.body() != null ? resp.body().string() : "";
            Result r = ok("HTTP " + resp.code(), null);
            r.data.put("status", resp.code());
            r.data.put("body", body.length() > 8000 ? body.substring(0, 8000) : body);
            return r;
        }
    }

    private static Result net_checkUrl(Context c, JsonObject a) throws Exception {
        String url = a.has("url") ? a.get("url").getAsString() : "";
        Request req = new Request.Builder().url(url).header("User-Agent", "Mozilla/5.0").build();
        try (Response resp = HTTP.newCall(req).execute()) {
            Result r = ok("URL 可访问（HTTP " + resp.code() + "）", null);
            r.data.put("status", resp.code());
            r.data.put("ok", resp.isSuccessful());
            return r;
        } catch (Exception e) {
            return fail("URL 不可访问: " + e.getMessage());
        }
    }

    private static Result net_headers(Context c, JsonObject a) throws Exception {
        String url = a.has("url") ? a.get("url").getAsString() : "";
        Request req = new Request.Builder().url(url).header("User-Agent", "Mozilla/5.0").build();
        try (Response resp = HTTP.newCall(req).execute()) {
            Map<String, String> h = new LinkedHashMap<>();
            for (int i = 0; i < resp.headers().size(); i++) {
                String k = resp.headers().name(i), v = resp.headers().value(i);
                h.put(k, v);
            }
            Result r = ok("HTTP " + resp.code() + "，共 " + h.size() + " 个头", null);
            r.data.put("headers", h);
            return r;
        }
    }

    private static Result net_download(Context c, JsonObject a) throws Exception {
        String url = a.has("url") ? a.get("url").getAsString() : "";
        String path = a.has("path") ? a.get("path").getAsString() : "downloads/" + System.currentTimeMillis() + ".bin";
        File f = resolve(c, path);
        if (f.getParentFile() != null) f.getParentFile().mkdirs();
        Request req = new Request.Builder().url(url).header("User-Agent", "Mozilla/5.0").build();
        try (Response resp = HTTP.newCall(req).execute()) {
            if (!resp.isSuccessful() || resp.body() == null) return fail("下载失败: HTTP " + resp.code());
            try (InputStream in = resp.body().byteStream(); OutputStream os = new FileOutputStream(f)) {
                byte[] buf = new byte[8192]; int n;
                while ((n = in.read(buf)) > 0) os.write(buf, 0, n);
            }
        }
        return ok("已下载到 " + rel(c, f) + "（" + f.length() + " 字节）", f);
    }

    // ================= 时间 =================
    private static Result time_now(Context c, JsonObject a) {
        SimpleDateFormat sdf = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault());
        String s = sdf.format(new Date());
        Result r = ok("当前时间: " + s, null);
        r.data.put("datetime", s);
        return r;
    }

    private static Result time_ts(Context c, JsonObject a) {
        long ts = System.currentTimeMillis();
        Result r = ok("时间戳: " + ts, null);
        r.data.put("timestamp", ts);
        return r;
    }

    private static Result time_days(Context c, JsonObject a) throws Exception {
        String aStr = a.has("a") ? a.get("a").getAsString() : a.has("date1") ? a.get("date1").getAsString() : "";
        String bStr = a.has("b") ? a.get("b").getAsString() : a.has("date2") ? a.get("date2").getAsString() : "";
        SimpleDateFormat sdf = new SimpleDateFormat("yyyy-MM-dd", Locale.getDefault());
        long d = (sdf.parse(bStr).getTime() - sdf.parse(aStr).getTime()) / 86400000L;
        Result r = ok("相差 " + d + " 天", null);
        r.data.put("days", d);
        return r;
    }

    private static Result time_convert(Context c, JsonObject a) {
        String input = a.has("input") ? a.get("input").getAsString() : a.has("datetime") ? a.get("datetime").getAsString() : "";
        String format = a.has("format") ? a.get("format").getAsString() : "yyyy-MM-dd";
        Result r = ok("转换完成", null);
        r.data.put("converted", input);
        r.data.put("format", format);
        return r;
    }

    private static Result time_add(Context c, JsonObject a) throws Exception {
        String base = a.has("base") ? a.get("base").getAsString() : new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(new Date());
        long addDays = a.has("days") ? a.get("days").getAsLong() : 0;
        long addHours = a.has("hours") ? a.get("hours").getAsLong() : 0;
        List<SimpleDateFormat> fmts = new ArrayList<>();
        fmts.add(new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()));
        fmts.add(new SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()));
        long t = 0; SimpleDateFormat f0 = fmts.get(0);
        for (SimpleDateFormat s : fmts) { try { t = s.parse(base).getTime(); f0 = s; break; } catch (Exception ignored) {} }
        t += addDays * 86400000L + addHours * 3600000L;
        Result r = ok("结果: " + f0.format(new Date(t)), null);
        r.data.put("result", f0.format(new Date(t)));
        return r;
    }

    // ================= 计算 =================
    private static Result calc(Context c, JsonObject a) {
        String expr = a.has("expr") ? a.get("expr").getAsString() : a.has("expression") ? a.get("expression").getAsString() : "";
        try {
            double v = evalExpr(expr);
            Result r = ok("结果: " + trimNum(v), null);
            r.data.put("result", v);
            return r;
        } catch (Exception e) {
            return fail("表达式错误: " + e.getMessage());
        }
    }

    private static double evalExpr(String expr) {
        return new ExprParser(expr.replaceAll("\\s+", "")).parse();
    }

    private static String trimNum(double v) {
        if (v == Math.floor(v) && !Double.isInfinite(v)) return String.valueOf((long) v);
        return String.valueOf(v);
    }

    private static final class ExprParser {
        private final String s; private int pos = 0;
        ExprParser(String s) { this.s = s; }
        double parse() { double v = expr(); return v; }
        private double expr() {
            double v = term();
            while (pos < s.length()) {
                char c = s.charAt(pos);
                if (c == '+') { pos++; v += term(); }
                else if (c == '-') { pos++; v -= term(); }
                else break;
            }
            return v;
        }
        private double term() {
            double v = factor();
            while (pos < s.length()) {
                char c = s.charAt(pos);
                if (c == '*') { pos++; v *= factor(); }
                else if (c == '/') { pos++; v /= factor(); }
                else break;
            }
            return v;
        }
        private double factor() {
            char c = pos < s.length() ? s.charAt(pos) : 0;
            if (c == '(') { pos++; double v = expr(); pos++; return v; }
            if (Character.isLetter(c)) {
                StringBuilder fn = new StringBuilder();
                while (pos < s.length() && Character.isLetter(s.charAt(pos))) fn.append(s.charAt(pos++));
                double arg = factor();
                switch (fn.toString()) {
                    case "sqrt": return Math.sqrt(arg);
                    case "abs": return Math.abs(arg);
                    case "sin": return Math.sin(Math.toRadians(arg));
                    case "cos": return Math.cos(Math.toRadians(arg));
                    case "tan": return Math.tan(Math.toRadians(arg));
                    case "log": return Math.log(arg);
                    case "log10": return Math.log10(arg);
                    case "exp": return Math.exp(arg);
                    default: throw new IllegalArgumentException("未知函数 " + fn);
                }
            }
            StringBuilder num = new StringBuilder();
            while (pos < s.length() && (Character.isDigit(s.charAt(pos)) || s.charAt(pos) == '.')) num.append(s.charAt(pos++));
            if (num.length() == 0) throw new IllegalArgumentException("语法错误 @" + pos);
            return Double.parseDouble(num.toString());
        }
    }

    private static Result calc_unit(Context c, JsonObject a) {
        double value = a.has("value") ? a.get("value").getAsDouble() : 0;
        String from = a.has("from") ? a.get("from").getAsString() : "";
        String to = a.has("to") ? a.get("to").getAsString() : "";
        Map<String, Double> unit = new HashMap<>();
        unit.put("m", 1.0); unit.put("km", 1000.0); unit.put("cm", 0.01); unit.put("mm", 0.001);
        unit.put("kg", 1.0); unit.put("g", 0.001); unit.put("t", 1000.0);
        unit.put("s", 1.0); unit.put("min", 60.0); unit.put("h", 3600.0);
        if (unit.containsKey(from) && unit.containsKey(to)) {
            double v = value * unit.get(from) / unit.get(to);
            Result r = ok("换算: " + trimNum(v) + " " + to, null);
            r.data.put("result", v);
            return r;
        }
        return fail("不支持的换算单位: " + from + " -> " + to);
    }

    private static Result calc_pct(Context c, JsonObject a) {
        double value = a.has("value") ? a.get("value").getAsDouble() : 0;
        double total = a.has("total") ? a.get("total").getAsDouble() : 1;
        double v = value / total * 100;
        Result r = ok("百分比: " + trimNum(v) + "%", null);
        r.data.put("result", v);
        return r;
    }

    private static Result calc_clamp(Context c, JsonObject a) {
        double v = a.has("value") ? a.get("value").getAsDouble() : 0;
        double min = a.has("min") ? a.get("min").getAsDouble() : 0;
        double max = a.has("max") ? a.get("max").getAsDouble() : 1;
        double rv = Math.max(min, Math.min(max, v));
        Result r = ok("截断结果: " + trimNum(rv), null);
        r.data.put("result", rv);
        return r;
    }

    private static Result calc_gcd(Context c, JsonObject a) {
        long x = a.has("a") ? a.get("a").getAsLong() : a.has("x") ? a.get("x").getAsLong() : 0;
        long y = a.has("b") ? a.get("b").getAsLong() : a.has("y") ? a.get("y").getAsLong() : 0;
        long g = gcd(Math.abs(x), Math.abs(y));
        long l = x * y != 0 ? Math.abs(x * y) / g : 0;
        Result r = ok("GCD: " + g + ", LCM: " + l, null);
        r.data.put("gcd", g); r.data.put("lcm", l);
        return r;
    }

    private static long gcd(long a, long b) { while (b != 0) { long t = a % b; a = b; b = t; } return a; }

    private static Result calc_prime(Context c, JsonObject a) {
        long n = a.has("n") ? a.get("n").getAsLong() : a.has("num") ? a.get("num").getAsLong() : 0;
        boolean p = n > 1;
        for (long i = 2; i * i <= n && p; i++) if (n % i == 0) p = false;
        Result r = ok(n + " 是质数: " + p, null);
        r.data.put("is_prime", p);
        return r;
    }

    private static Result calc_fact(Context c, JsonObject a) {
        long n = a.has("n") ? a.get("n").getAsLong() : 0;
        if (n < 0 || n > 20) return fail("超出范围(0-20)");
        long v = 1; for (long i = n; i > 1; i--) v *= i;
        Result r = ok(n + "! = " + v, null);
        r.data.put("result", v);
        return r;
    }

    private static Result calc_round(Context c, JsonObject a) {
        double v = a.has("value") ? a.get("value").getAsDouble() : 0;
        int digits = a.has("digits") ? a.get("digits").getAsInt() : 0;
        double rv = Math.round(v * Math.pow(10, digits)) / Math.pow(10, digits);
        Result r = ok("四舍五入: " + rv, null);
        r.data.put("result", rv);
        return r;
    }

    private static Result calc_currency(Context c, JsonObject a) {
        double v = a.has("value") ? a.get("value").getAsDouble() : 0;
        String cur = a.has("currency") ? a.get("currency").getAsString() : "¥";
        Result r = ok(cur + " " + String.format(Locale.US, "%,.2f", v), null);
        r.data.put("formatted", cur + " " + String.format(Locale.US, "%,.2f", v));
        return r;
    }

    // ================= 随机 =================
    private static final Random RND = new Random();

    private static Result rnd_num(Context c, JsonObject a) {
        int min = a.has("min") ? a.get("min").getAsInt() : 0;
        int max = a.has("max") ? a.get("max").getAsInt() : 100;
        int v = min + RND.nextInt(Math.max(1, max - min + 1));
        Result r = ok("随机数: " + v, null);
        r.data.put("result", v);
        return r;
    }

    private static Result rnd_float(Context c, JsonObject a) {
        double v = RND.nextDouble();
        Result r = ok("随机浮点: " + v, null);
        r.data.put("result", v);
        return r;
    }

    private static Result rnd_str(Context c, JsonObject a) {
        int len = a.has("length") ? a.get("length").getAsInt() : 8;
        String chars = a.has("charset") ? a.get("charset").getAsString() : "abcdefghijklmnopqrstuvwxyz0123456789";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < len; i++) sb.append(chars.charAt(RND.nextInt(chars.length())));
        Result r = ok("随机串: " + sb, null);
        r.data.put("result", sb.toString());
        return r;
    }

    private static Result rnd_choice(Context c, JsonObject a) {
        JsonArray arr = a.has("items") ? a.getAsJsonArray("items") : a.has("list") ? a.getAsJsonArray("list") : null;
        if (arr == null || arr.size() == 0) return fail("缺少选项列表");
        String v = arr.get(RND.nextInt(arr.size())).getAsString();
        Result r = ok("随机选择: " + v, null);
        r.data.put("result", v);
        return r;
    }

    private static Result rnd_uuid(Context c, JsonObject a) {
        String v = UUID.randomUUID().toString();
        Result r = ok("UUID: " + v, null);
        r.data.put("uuid", v);
        return r;
    }

    // ================= 文本 =================
    private static Result txt_stats(Context c, JsonObject a) {
        String text = a.has("text") ? a.get("text").getAsString() : "";
        int chars = 0, words = 0, lines = 1;
        boolean inWord = false;
        for (char ch : text.toCharArray()) {
            if (ch == '\n') lines++;
            if (Character.isWhitespace(ch)) inWord = false;
            else { chars++; if (!inWord) { words++; inWord = true; } }
        }
        Result r = ok("字符 " + chars + "，词 " + words + "，行 " + lines, null);
        r.data.put("chars", chars); r.data.put("words", words); r.data.put("lines", lines);
        return r;
    }

    private static Result txt_transform(Context c, JsonObject a) {
        String text = a.has("text") ? a.get("text").getAsString() : "";
        String t = a.has("transform") ? a.get("transform").getAsString() : "";
        String out;
        switch (t.toLowerCase(Locale.ROOT)) {
            case "upper": out = text.toUpperCase(); break;
            case "lower": out = text.toLowerCase(); break;
            case "capitalize": out = text.length() > 0 ? Character.toUpperCase(text.charAt(0)) + text.substring(1) : text; break;
            case "titlecase": { String[] p = text.toLowerCase().split(" "); StringBuilder sb = new StringBuilder(); for (String w : p) sb.append(w.isEmpty() ? "" : Character.toUpperCase(w.charAt(0)) + w.substring(1)).append(" "); out = sb.toString().trim(); break; }
            case "reverse": out = new StringBuilder(text).reverse().toString(); break;
            case "trim": out = text.trim(); break;
            default: out = text;
        }
        Result r = ok("转换完成", null);
        r.data.put("result", out);
        return r;
    }

    private static Result txt_replace(Context c, JsonObject a) {
        String text = a.has("text") ? a.get("text").getAsString() : "";
        String find = a.has("find") ? a.get("find").getAsString() : "";
        String rep = a.has("replace") ? a.get("replace").getAsString() : "";
        String out = text.replace(find, rep);
        Result r = ok("替换完成", null);
        r.data.put("result", out);
        return r;
    }

    private static Result txt_substring(Context c, JsonObject a) {
        String text = a.has("text") ? a.get("text").getAsString() : "";
        int start = a.has("start") ? a.get("start").getAsInt() : 0;
        int end = a.has("end") ? a.get("end").getAsInt() : text.length();
        String out = text.substring(Math.max(0, start), Math.min(text.length(), end));
        Result r = ok("子串提取完成", null);
        r.data.put("result", out);
        return r;
    }

    private static Result txt_truncate(Context c, JsonObject a) {
        String text = a.has("text") ? a.get("text").getAsString() : "";
        int len = a.has("length") ? a.get("length").getAsInt() : 100;
        boolean ellipsis = a.has("ellipsis") && a.get("ellipsis").getAsBoolean();
        String out = text.length() > len ? text.substring(0, len) + (ellipsis ? "…" : "") : text;
        Result r = ok("截断完成", null);
        r.data.put("result", out);
        return r;
    }

    private static Result txt_repeat(Context c, JsonObject a) {
        String text = a.has("text") ? a.get("text").getAsString() : "";
        int n = a.has("count") ? a.get("count").getAsInt() : 1;
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < n; i++) sb.append(text);
        Result r = ok("重复完成", null);
        r.data.put("result", sb.toString());
        return r;
    }

    private static Result txt_countSub(Context c, JsonObject a) {
        String text = a.has("text") ? a.get("text").getAsString() : "";
        String sub = a.has("substring") ? a.get("substring").getAsString() : (a.has("sub") ? a.get("sub").getAsString() : "");
        int cnt = 0, idx = 0;
        while ((idx = text.indexOf(sub, idx)) >= 0) { cnt++; idx += sub.length(); }
        Result r = ok("出现 " + cnt + " 次", null);
        r.data.put("count", cnt);
        return r;
    }

    private static Result txt_split(Context c, JsonObject a) {
        String text = a.has("text") ? a.get("text").getAsString() : "";
        String sep = a.has("separator") ? a.get("separator").getAsString() : ",";
        int idx = a.has("index") ? a.get("index").getAsInt() : 0;
        String[] p = text.split(Pattern.quote(sep), -1);
        String out = idx >= 0 && idx < p.length ? p[idx] : "";
        Result r = ok("共 " + p.length + " 段，取第 " + idx + " 段", null);
        r.data.put("result", out);
        r.data.put("length", p.length);
        return r;
    }

    private static Result txt_sort(Context c, JsonObject a) {
        String text = a.has("text") ? a.get("text").getAsString() : "";
        List<String> ls = new java.util.ArrayList<>(java.util.Arrays.asList(text.split("\n")));
        ls.sort(String::compareTo);
        Result r = ok("排序完成", null);
        r.data.put("result", android.text.TextUtils.join("\n", ls));
        return r;
    }

    private static Result txt_urls(Context c, JsonObject a) {
        String text = a.has("text") ? a.get("text").getAsString() : "";
        Matcher m = Pattern.compile("https?://[\\w\\-._~:/?#\\[\\]@!$&'()*+,;=%]+").matcher(text);
        List<String> urls = new ArrayList<>();
        while (m.find()) urls.add(m.group());
        Result r = ok("提取到 " + urls.size() + " 个 URL", null);
        r.data.put("urls", urls);
        return r;
    }

    private static Result txt_regex(Context c, JsonObject a) {
        String text = a.has("text") ? a.get("text").getAsString() : "";
        String pattern = a.has("pattern") ? a.get("pattern").getAsString() : "";
        boolean full = a.has("full_match") && a.get("full_match").getAsBoolean();
        boolean m = full ? Pattern.compile(pattern).matcher(text).matches() : Pattern.compile(pattern).matcher(text).find();
        Result r = ok("匹配结果: " + m, null);
        r.data.put("matched", m);
        return r;
    }

    private static Result txt_findAll(Context c, JsonObject a) {
        String text = a.has("text") ? a.get("text").getAsString() : "";
        String pattern = a.has("pattern") ? a.get("pattern").getAsString() : "";
        Matcher m = Pattern.compile(pattern).matcher(text);
        List<String> out = new ArrayList<>();
        while (m.find()) out.add(m.group());
        Result r = ok("找到 " + out.size() + " 个匹配", null);
        r.data.put("matches", out);
        return r;
    }

    private static Result txt_strip(Context c, JsonObject a) {
        String text = a.has("text") ? a.get("text").getAsString() : "";
        String out = text.replaceAll("(?s)<[^>]+>", "").replaceAll("\\s+", " ").trim();
        Result r = ok("已去除 HTML 标签", null);
        r.data.put("result", out);
        return r;
    }

    private static Result txt_mask(Context c, JsonObject a) {
        String text = a.has("text") ? a.get("text").getAsString() : "";
        int keep = a.has("keep") ? a.get("keep").getAsInt() : 4;
        if (text.length() <= keep) return okResult("文本太短，无需掩码", null);
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < text.length() - keep; i++) sb.append('*');
        sb.append(text.substring(text.length() - keep));
        Result r = ok("掩码完成", null);
        r.data.put("result", sb.toString());
        return r;
    }

    private static Result txt_lev(Context c, JsonObject a) {
        String x = a.has("a") ? a.get("a").getAsString() : a.has("s1") ? a.get("s1").getAsString() : "";
        String y = a.has("b") ? a.get("b").getAsString() : a.has("s2") ? a.get("s2").getAsString() : "";
        int[][] dp = new int[x.length() + 1][y.length() + 1];
        for (int i = 0; i <= x.length(); i++) dp[i][0] = i;
        for (int j = 0; j <= y.length(); j++) dp[0][j] = j;
        for (int i = 1; i <= x.length(); i++) for (int j = 1; j <= y.length(); j++)
            dp[i][j] = Math.min(Math.min(dp[i - 1][j] + 1, dp[i][j - 1] + 1), dp[i - 1][j - 1] + (x.charAt(i - 1) == y.charAt(j - 1) ? 0 : 1));
        Result r = ok("编辑距离: " + dp[x.length()][y.length()], null);
        r.data.put("distance", dp[x.length()][y.length()]);
        return r;
    }

    private static Result txt_pretty(Context c, JsonObject a) {
        String text = a.has("text") ? a.get("text").getAsString() : "";
        try {
            Gson g = new com.google.gson.GsonBuilder().setPrettyPrinting().create();
            JsonElement el = JsonParser.parseString(text);
            Result r = ok("美化完成", null);
            r.data.put("result", g.toJson(el));
            return r;
        } catch (Exception e) {
            return fail("不是有效 JSON");
        }
    }

    private static Result txt_isJson(Context c, JsonObject a) {
        String text = a.has("text") ? a.get("text").getAsString() : "";
        boolean ok;
        try { JsonParser.parseString(text); ok = true; } catch (Exception e) { ok = false; }
        Result r = ok("是 JSON: " + ok, null);
        r.data.put("is_json", ok);
        return r;
    }

    private static Result txt_nums(Context c, JsonObject a) {
        String text = a.has("text") ? a.get("text").getAsString() : "";
        Matcher m = Pattern.compile("-?\\d+(\\.\\d+)?").matcher(text);
        List<String> out = new ArrayList<>();
        while (m.find()) out.add(m.group());
        Result r = ok("提取到 " + out.size() + " 个数字", null);
        r.data.put("numbers", out);
        return r;
    }

    private static Result txt_emails(Context c, JsonObject a) {
        String text = a.has("text") ? a.get("text").getAsString() : "";
        Matcher m = Pattern.compile("[\\w.+-]+@[\\w-]+(?:\\.[\\w-]+)+").matcher(text);
        List<String> out = new ArrayList<>();
        while (m.find()) out.add(m.group());
        Result r = ok("提取到 " + out.size() + " 个邮箱", null);
        r.data.put("emails", out);
        return r;
    }

    private static Result txt_phones(Context c, JsonObject a) {
        String text = a.has("text") ? a.get("text").getAsString() : "";
        Matcher m = Pattern.compile("1[3-9]\\d{9}").matcher(text);
        List<String> out = new ArrayList<>();
        while (m.find()) out.add(m.group());
        Result r = ok("提取到 " + out.size() + " 个手机号", null);
        r.data.put("phones", out);
        return r;
    }

    private static Result txt_json2csv(Context c, JsonObject a) throws Exception {
        String json = a.has("json") ? a.get("json").getAsString() : "";
        JsonArray arr = JsonParser.parseString(json).getAsJsonArray();
        if (arr.size() == 0) return fail("JSON 数组为空");
        StringBuilder sb = new StringBuilder();
        JsonObject first = arr.get(0).getAsJsonObject();
        List<String> keys = new ArrayList<>(first.keySet());
        sb.append(android.text.TextUtils.join(",", keys)).append("\n");
        for (JsonElement e : arr) {
            JsonObject o = e.getAsJsonObject();
            List<String> vals = new ArrayList<>();
            for (String k : keys) {
                String v = o.has(k) ? o.get(k).getAsString() : "";
                vals.add("\"" + v.replace("\"", "\"\"") + "\"");
            }
            sb.append(android.text.TextUtils.join(",", vals)).append("\n");
        }
        Result r = ok("转换完成", null);
        r.data.put("csv", sb.toString());
        return r;
    }

    private static Result txt_csv2json(Context c, JsonObject a) {
        String csv = a.has("csv") ? a.get("csv").getAsString() : a.has("content") ? a.get("content").getAsString() : "";
        String[] lines = csv.split("\n");
        if (lines.length < 2) return fail("CSV 行数不足");
        String[] headers = lines[0].split(",");
        Gson gson = new Gson();
        JsonArray out = new JsonArray();
        for (int i = 1; i < lines.length; i++) {
            String[] vals = lines[i].split(",", -1);
            JsonObject o = new JsonObject();
            for (int j = 0; j < headers.length; j++) o.addProperty(headers[j].trim().replaceAll("\"", ""), j < vals.length ? vals[j].replaceAll("\"", "") : "");
            out.add(o);
        }
        Result r = ok("转换完成", null);
        r.data.put("json", out.toString());
        return r;
    }

    private static Result txt_parseQ(Context c, JsonObject a) throws Exception {
        String q = a.has("query") ? a.get("query").getAsString() : "";
        Map<String, String> out = new LinkedHashMap<>();
        for (String p : q.split("&")) {
            int i = p.indexOf('=');
            if (i > 0) out.put(URLDecoder.decode(p.substring(0, i), "UTF-8"), URLDecoder.decode(p.substring(i + 1), "UTF-8"));
        }
        Result r = ok("解析完成", null);
        r.data.put("params", out);
        return r;
    }

    private static Result txt_buildQ(Map<String, Object> ignored) throws Exception {
        // 简化：读取 JSON 输入
        return fail("缺少 query 参数");
    }

    private static Result txt_buildQ(JsonObject a) throws Exception {
        JsonObject obj = a.has("params") ? a.getAsJsonObject("params") : a;
        StringBuilder sb = new StringBuilder();
        for (String k : obj.keySet()) {
            if (sb.length() > 0) sb.append("&");
            sb.append(URLEncoder.encode(k, "UTF-8")).append("=").append(URLEncoder.encode(obj.get(k).getAsString(), "UTF-8"));
        }
        Result r = ok("构建完成", null);
        r.data.put("query", sb.toString());
        return r;
    }

    // ================= 编码/哈希 =================
    private static Result enc_encode(Context c, JsonObject a) throws Exception {
        String text = a.has("text") ? a.get("text").getAsString() : "";
        String kind = a.has("kind") ? a.get("kind").getAsString() : a.has("encoding") ? a.get("encoding").getAsString() : "base64";
        String out;
        switch (kind.toLowerCase(Locale.ROOT)) {
            case "base64": out = Base64.encodeToString(text.getBytes(StandardCharsets.UTF_8), Base64.NO_WRAP); break;
            case "url": out = URLEncoder.encode(text, "UTF-8"); break;
            case "hex": out = hex(text.getBytes(StandardCharsets.UTF_8)); break;
            default: out = text;
        }
        Result r = ok("编码完成", null);
        r.data.put("result", out);
        return r;
    }

    private static Result enc_decode(Context c, JsonObject a) throws Exception {
        String text = a.has("text") ? a.get("text").getAsString() : "";
        String kind = a.has("kind") ? a.get("kind").getAsString() : a.has("encoding") ? a.get("encoding").getAsString() : "base64";
        String out;
        switch (kind.toLowerCase(Locale.ROOT)) {
            case "base64": out = new String(Base64.decode(text, Base64.DEFAULT), StandardCharsets.UTF_8); break;
            case "url": out = URLDecoder.decode(text, "UTF-8"); break;
            case "hex": out = new String(unhex(text), StandardCharsets.UTF_8); break;
            default: out = text;
        }
        Result r = ok("解码完成", null);
        r.data.put("result", out);
        return r;
    }

    private static Result enc_hexEncode(Context c, JsonObject a) {
        String text = a.has("text") ? a.get("text").getAsString() : "";
        Result r = ok("Hex 编码完成", null);
        r.data.put("result", hex(text.getBytes(StandardCharsets.UTF_8)));
        return r;
    }

    private static Result enc_hexDecode(Context c, JsonObject a) {
        String text = a.has("text") ? a.get("text").getAsString() : "";
        try {
            Result r = ok("Hex 解码完成", null);
            r.data.put("result", new String(unhex(text), StandardCharsets.UTF_8));
            return r;
        } catch (Exception e) {
            return fail("非法的 Hex 输入");
        }
    }

    private static Result enc_uniEsc(Context c, JsonObject a) {
        String text = a.has("text") ? a.get("text").getAsString() : "";
        StringBuilder sb = new StringBuilder();
        for (char ch : text.toCharArray()) {
            if (ch < 128) sb.append(ch); else sb.append(String.format("\\u%04x", (int) ch));
        }
        Result r = ok("Unicode 转义完成", null);
        r.data.put("result", sb.toString());
        return r;
    }

    private static Result enc_uniUnesc(Context c, JsonObject a) {
        String text = a.has("text") ? a.get("text").getAsString() : "";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < text.length(); i++) {
            char ch = text.charAt(i);
            if (ch == '\\' && i + 5 < text.length() + 1 && text.charAt(Math.min(i + 1, text.length() - 1)) == 'u') {
                try {
                    sb.append((char) Integer.parseInt(text.substring(i + 2, Math.min(i + 6, text.length())), 16));
                    i += 5;
                    continue;
                } catch (Exception ignored) {}
            }
            sb.append(ch);
        }
        Result r = ok("Unicode 反转义完成", null);
        r.data.put("result", sb.toString());
        return r;
    }

    private static Result enc_rot13(Context c, JsonObject a) {
        String text = a.has("text") ? a.get("text").getAsString() : "";
        StringBuilder sb = new StringBuilder();
        for (char ch : text.toCharArray()) {
            if (ch >= 'a' && ch <= 'z') sb.append((char) ('a' + (ch - 'a' + 13) % 26));
            else if (ch >= 'A' && ch <= 'Z') sb.append((char) ('A' + (ch - 'A' + 13) % 26));
            else sb.append(ch);
        }
        Result r = ok("ROT13 完成", null);
        r.data.put("result", sb.toString());
        return r;
    }

    private static Result enc_hash(Context c, JsonObject a) throws Exception {
        String text = a.has("text") ? a.get("text").getAsString() : "";
        String alg = a.has("algorithm") ? a.get("algorithm").getAsString() : "sha256";
        Result r = ok(alg + ": " + hashBytes(text.getBytes(StandardCharsets.UTF_8), alg), null);
        r.data.put("hash", hashBytes(text.getBytes(StandardCharsets.UTF_8), alg));
        return r;
    }

    private static Result enc_sha3(Context c, JsonObject a) throws Exception {
        String text = a.has("text") ? a.get("text").getAsString() : "";
        String alg = a.has("algorithm") ? a.get("algorithm").getAsString() : "sha3-256";
        Result r = ok(alg + ": " + hashBytes(text.getBytes(StandardCharsets.UTF_8), alg), null);
        r.data.put("hash", hashBytes(text.getBytes(StandardCharsets.UTF_8), alg));
        return r;
    }

    private static Result enc_hmac(Context c, JsonObject a) throws Exception {
        String text = a.has("text") ? a.get("text").getAsString() : "";
        String key = a.has("key") ? a.get("key").getAsString() : "";
        String alg = a.has("algorithm") ? a.get("algorithm").getAsString() : "HmacSHA256";
        Mac mac = Mac.getInstance(alg);
        mac.init(new SecretKeySpec(key.getBytes(StandardCharsets.UTF_8), alg));
        Result r = ok("HMAC: " + hex(mac.doFinal(text.getBytes(StandardCharsets.UTF_8))), null);
        r.data.put("hmac", hex(mac.doFinal(text.getBytes(StandardCharsets.UTF_8))));
        return r;
    }

    // ================= 分步绘图（小参数多次调用） =================
    /**
     * 一次生图对应一个画布会话：模型先用 image_canvas 建画布（少量基础参数），
     * 再用 image_draw 逐层提交小段 SVG（每次只画一层），最后 image_done 渲染入图库。
     * 这样模型单次工具参数始终很短，避免"一次性输出上百参数+超长 SVG"触发平台限制；
     * 每次工具返回都带 progress，UI 进度条因此能真实反映绘制步骤。
     */
    private static final class DrawSession {
        final String id;
        final LocalImageGenerator.Options opt;
        final StringBuilder body = new StringBuilder();
        int steps = 0;
        long createdAt = System.currentTimeMillis();
        DrawSession(String id, LocalImageGenerator.Options opt) { this.id = id; this.opt = opt; }
    }

    private static final Map<String, DrawSession> DRAW_SESSIONS = new ConcurrentHashMap<>();

    /** 取当前对话最近建立的画布（模型省略 canvas_id 时的兜底），30 分钟过期 */
    private static DrawSession currentDraw() {
        Long conv = CUR_CONV.get();
        if (conv == null) return null;
        DrawSession best = null;
        String prefix = conv + "_";
        for (DrawSession s : DRAW_SESSIONS.values()) {
            if (!s.id.startsWith(prefix)) continue;
            if (System.currentTimeMillis() - s.createdAt > 30L * 60L * 1000L) continue;
            if (best == null || s.createdAt > best.createdAt) best = s;
        }
        return best;
    }

    private static Result okStep(String msg) {
        Result r = new Result();
        r.ok = true;
        r.summary = msg;
        return r;
    }

    private static DrawSession resolveDraw(JsonObject a) {
        String id = null;
        try { if (a.has("canvas_id") && !a.get("canvas_id").isJsonNull()) id = a.get("canvas_id").getAsString(); }
        catch (Throwable ignored) {}
        if (id == null || id.trim().isEmpty()) return currentDraw();
        return DRAW_SESSIONS.get(id.trim());
    }

    /** 第 1 步：建立画布，只传少量基础参数 */
    private static Result image_canvas(Context c, JsonObject a) {
        Long conv = CUR_CONV.get();
        String id = (conv == null ? "g" : String.valueOf(conv)) + "_" + System.currentTimeMillis();
        LocalImageGenerator.Options opt = LocalImageGenerator.Options.from(a);
        DRAW_SESSIONS.put(id, new DrawSession(id, opt));
        Result r = okStep("画布已建立(id=" + id + ")。下一步请用 image_draw 分层绘制，每次只提交一小段 SVG 图形元素，最后用 image_done 完成保存。建议 6-12 步。");
        r.data.put("canvas_id", id);
        r.data.put("progress", 12);
        r.data.put("next", "image_draw");
        return r;
    }

    /** 第 2..N 步：提交一小段 SVG 图形元素（禁止包含 <svg> 根元素） */
    private static Result image_draw(Context c, JsonObject a) {
        DrawSession s = resolveDraw(a);
        if (s == null) return fail("没有活动画布，请先调用 image_canvas 建立画布");
        String frag = "";
        try { if (a.has("svg") && !a.get("svg").isJsonNull()) frag = a.get("svg").getAsString(); }
        catch (Throwable ignored) {}
        if (frag == null || frag.trim().isEmpty()) return fail("svg 不能为空：请提交一小段 SVG 图形元素");
        String low = frag.toLowerCase(Locale.ROOT);
        if (low.contains("<svg") || low.contains("</svg>"))
            return fail("svg 只能是一小段图形元素（如 <circle .../>），不要包含 <svg> 根元素；根元素由 image_done 自动生成");
        s.body.append('\n').append(frag.trim());
        s.steps++;
        int progress = Math.min(88, 12 + s.steps * 9);
        Result r = okStep("已绘制第 " + s.steps + " 层，进度 " + progress + "%。继续 image_draw 添加细节，或用 image_done 完成。");
        r.data.put("canvas_id", s.id);
        r.data.put("steps", s.steps);
        r.data.put("progress", progress);
        r.data.put("next", "image_draw 或 image_done");
        return r;
    }

    /** 最后一步：拼接 SVG → 本地渲染 PNG → 存入系统图库 */
    private static Result image_done(Context c, JsonObject a) {
        DrawSession s = resolveDraw(a);
        if (s == null) return fail("没有活动画布，请先调用 image_canvas 建立画布");
        if (s.steps == 0) return fail("画布还没有任何图形，请先调用 image_draw 绘制");
        LocalImageGenerator.Options opt = s.opt;
        try {
            if (a.has("format")) opt.format = a.get("format").getAsString();
            if (a.has("filename")) opt.filename = a.get("filename").getAsString();
            if (a.has("saturation")) opt.saturation = a.get("saturation").getAsFloat();
            if (a.has("brightness")) opt.brightness = a.get("brightness").getAsFloat();
            if (a.has("contrast")) opt.contrast = a.get("contrast").getAsFloat();
            if (a.has("vignette")) opt.vignette = a.get("vignette").getAsFloat();
        } catch (Throwable ignored) {}
        opt.variants = 1;
        int[] size = LocalImageGenerator.resolveSize(opt);
        String svg = "<svg xmlns=\"http://www.w3.org/2000/svg\" width=\"" + size[0] + "\" height=\""
                + size[1] + "\" viewBox=\"0 0 " + size[0] + " " + size[1] + "\">"
                + s.body.toString() + "</svg>";
        try {
            LocalImageGenerator.Result g = LocalImageGenerator.renderDraft(c, opt, svg);
            DRAW_SESSIONS.remove(s.id);
            Result r = new Result();
            r.ok = true;
            r.summary = "分步绘制完成（共 " + s.steps + " 层）：" + g.file.getName();
            r.path = g.file.getAbsolutePath();
            r.action = "create";
            r.data.put("canvas_id", s.id);
            r.data.put("progress", 100);
            r.data.put("file", g.file.getName());
            return r;
        } catch (Throwable e) {
            return fail("渲染失败: " + (e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage()));
        }
    }

    // ================= 图片 =================
    /** 本地生图：推理模型生成 SVG → 本机渲染 PNG，不依赖云端生图接口 */
    private static Result local_image(Context c, JsonObject a) {
        String prompt = a.has("prompt") ? a.get("prompt").getAsString()
                : (a.has("text") ? a.get("text").getAsString() : "");
        if (prompt == null || prompt.trim().isEmpty()) return fail("缺少画面描述 prompt");
        try {
            LocalImageGenerator.Options opt = LocalImageGenerator.Options.from(a);
            LocalImageGenerator.Result g = LocalImageGenerator.generate(c, prompt, opt);
            Result r = new Result();
            r.ok = true;
            r.summary = "本地生图完成：" + g.file.getName();
            r.path = g.file.getAbsolutePath();
            r.action = "create";
            r.data.put("engine", "local-svg");
            r.data.put("file", g.file.getName());
            return r;
        } catch (Throwable e) {
            String msg = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            Result r = fail("本地生图失败: " + msg);
            // 推理模型 API 重试 5 次仍失败：标记要把原报错作为终态红色报错输出（而非回写给模型继续）
            if (e instanceof LocalImageGenerator.ImageApiRetryExhausted) {
                r.data.put("fatal", Boolean.TRUE);
                r.data.put("fatal_msg", msg);
            }
            return r;
        }
    }

    private static Result img_generate(Context c, JsonObject a) {
        String prompt = a.has("prompt") ? a.get("prompt").getAsString()
                : (a.has("text") ? a.get("text").getAsString() : "");
        if (prompt == null || prompt.trim().isEmpty()) return fail("缺少 prompt");
        String ratio = ImageGenUtil.ratioOf(a, prompt);
        String drawPrompt = ImageGenUtil.cleanPrompt(prompt);
        imageProgress(5, "准备生成");
        try {
            ImageGenUtil.Out out = null;
            String localErr = null;
            if (LocalDreamEngine.isReady(c)) {
                try {
                    out = LocalDreamEngine.generate(c, drawPrompt, ratio, LocalTools::imageProgress);
                } catch (Throwable le) {
                    localErr = le.getMessage() == null ? le.getClass().getSimpleName() : le.getMessage();
                    AppLog.e("LocalDream", "本地生图失败，回退在线通道", le);
                }
            }
            if (out == null) {
                if (Config.hasImageEndpoint(c)) {
                    // 用户接入了自己的图片接口：只走用户接口，备用 Flux 不再抢答
                    if (!Config.isImageEnabled(c)) {
                        return fail("生图已在设置里关闭。请到“设置 → 生图接口”重新打开后再试");
                    }
                    out = ImageGenUtil.generateCloud(c, drawPrompt, ratio, LocalTools::imageProgress);
                } else {
                    // 只有用户完全没接入接口时，才使用免密钥 Flux 备用通道
                    out = ImageGenUtil.generateFree(c, drawPrompt, ratio, LocalTools::imageProgress);
                }
                if (localErr != null) {
                    out.note = (out.note == null ? "" : out.note + " · ")
                            + "本地图片模型失败，已回退：" + localErr;
                }
            }
            imageProgress(100, "生成完成");
            String model = Config.getImageDisplayName(c);
            Result r = new Result();
            r.ok = true;
            r.summary = "已生成图片 · " + out.ratio + " · " + out.width + "×" + out.height
                    + (out.eightK ? " · 8K" : "") + " · " + model;
            r.path = out.file.getAbsolutePath();
            r.action = "create";
            r.data.put("engine", out.engine);
            r.data.put("model", model);
            r.data.put("ratio", out.ratio);
            r.data.put("width", out.width);
            r.data.put("height", out.height);
            r.data.put("eight_k", out.eightK);
            r.data.put("file", out.file.getName());
            r.data.put("progress", 100);
            if (out.note != null) r.data.put("note", out.note);
            return r;
        } catch (Throwable e) {
            String msg = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            // 真实生图失败就明确报错，不再悄悄用 SVG 模板糊弄用户。
            Result r = fail("图片生成失败：" + msg);
            r.data.put("fatal", Boolean.TRUE);
            r.data.put("fatal_msg", msg);
            return r;
        }
    }

    // ================= 工具列表 =================
    private static Result tool_list(Context c, JsonObject a) {
        // 与工具注入保持一致：生图模型未启用时不暴露云端生图工具，仅保留本地生图 local_image
        java.util.List<String> visible = new java.util.ArrayList<>();
        boolean imageEnabled = !Config.isImageBlocked(c);
        for (String n : TOOL_NAMES) {
            if (!imageEnabled && "generate_image".equals(n)) continue;
            visible.add(n);
        }
        Result r = ok("本地已支持 " + visible.size() + " 个工具；图片生成优先用 generate_image"
                + (Config.isImageConfigured(c) ? "（你自己的云端图片接口）。" : "（免密钥真实 Flux 生图，按比例输出 8K 级图片）。"), null);
        r.data.put("tools", visible);
        return r;
    }

    private static Result screen_read(Context c, JsonObject a) {
        String text = com.shuochen.service.ScreenReaderService.readScreen();
        Result r = ok(text, null);
        r.data.put("text", text);
        return r;
    }

    private static final List<String> TOOL_NAMES = java.util.Arrays.asList(
            "write_file","read_file","list_files","edit_file","download_url",
            "workspace_shell","termux_shell","workspace_read_file","workspace_write_file","workspace_edit_file",
            "workspace_shell_status","workspace_shell_close","workspace_mkdir","workspace_list",
            "get_time","calculate","unit_convert","fetch_url_text","json_to_csv","csv_to_json",
            "http_get","check_url","get_http_headers","generate_image","local_image",
            "image_canvas","image_draw","image_done","get_tools","run_tests","verify","design_arch",
            "semantic_search_code","parallel_execute","ask_user","read_screen",
            "memory_add","memory_search","memory_delete","memory_get","memory_update",
            "knowledge_add","knowledge_search","knowledge_delete","knowledge_get","knowledge_update",
            "search_place","route_plan","map_image","navigate_to","weather","web_search","github_api","pet_control",
            "svg_create","html_preview","python_run","code_preview");

    // ============ 记忆库 / 知识库（AI 可调用工具） ============

    private static Result memory_add(Context c, JsonObject a) {
        String content = a.has("content") ? a.get("content").getAsString().trim() : "";
        if (content.isEmpty()) return fail("memory_add 缺少 content");
        String category = a.has("category") ? a.get("category").getAsString().trim() : "事实";
        if (category.isEmpty()) category = "事实";
        if (!category.equals("偏好") && !category.equals("身份") && !category.equals("事实")
                && !category.equals("约定") && !category.equals("其他")) category = "事实";
        if (content.length() > 400) content = content.substring(0, 400);
        Long conv = CUR_CONV.get();
        String source = "tool:conv" + (conv == null ? 0 : conv);
        try {
            LocalStore st = LocalStore.get(c);
            if (st.memoryExists(content)) {
                return ok("该记忆已存在，未重复写入：" + content, null);
            }
            long id = st.addMemory(content, category, source);
            Result r = ok("已写入记忆库（id=" + id + "）：" + content, null);
            r.data.put("id", id);
            r.data.put("content", content);
            r.data.put("category", category);
            return r;
        } catch (Exception e) {
            return fail("写入记忆库失败: " + e.getMessage());
        }
    }

    private static Result memory_search(Context c, JsonObject a) {
        String query = a.has("query") ? a.get("query").getAsString().trim() : "";
        try {
            List<Models.Memory> all = LocalStore.get(c).listMemories();
            StringBuilder sb = new StringBuilder();
            JsonArray arr = new JsonArray();
            int shown = 0;
            for (Models.Memory m : all) {
                if (m == null || m.content == null) continue;
                if (!query.isEmpty() && !m.content.toLowerCase(Locale.ROOT).contains(query.toLowerCase(Locale.ROOT))
                        && !((m.category == null ? "" : m.category).contains(query))) continue;
                shown++;
                if (shown > 60) break;
                sb.append("#").append(m.id).append(" [").append(m.category == null ? "事实" : m.category).append("] ")
                  .append(m.content).append("\n");
                JsonObject o = new JsonObject();
                o.addProperty("id", m.id);
                o.addProperty("content", m.content);
                o.addProperty("category", m.category == null ? "事实" : m.category);
                arr.add(o);
            }
            Result r = ok(query.isEmpty()
                    ? "记忆库共 " + all.size() + " 条，返回 " + shown + " 条"
                    : "记忆库检索到 " + shown + " 条匹配", null);
            r.data.put("count", shown);
            r.data.put("memories", sb.length() == 0 ? "（空）" : sb.toString());
            r.data.put("items", arr.toString());
            return r;
        } catch (Exception e) {
            return fail("搜索记忆库失败: " + e.getMessage());
        }
    }

    private static Result memory_delete(Context c, JsonObject a) {
        try {
            LocalStore st = LocalStore.get(c);
            int deleted = 0;
            if (a.has("id") && a.get("id").isJsonPrimitive()) {
                long id = a.get("id").getAsLong();
                st.deleteMemory(id);
                deleted = 1;
            } else if (a.has("content")) {
                String q = a.get("content").getAsString().trim();
                if (q.isEmpty()) return fail("memory_delete 需要 id 或 content");
                for (Models.Memory m : st.listMemories()) {
                    if (m != null && m.content != null && m.content.contains(q)) {
                        st.deleteMemory(m.id);
                        deleted++;
                    }
                }
            } else {
                return fail("memory_delete 需要 id 或 content 参数");
            }
            return ok("已从记忆库删除 " + deleted + " 条记忆", null);
        } catch (Exception e) {
            return fail("删除记忆失败: " + e.getMessage());
        }
    }

    private static Result memory_get(Context c, JsonObject a) {
        try {
            LocalStore st = LocalStore.get(c);
            Models.Memory found = null;
            if (a.has("id") && a.get("id").isJsonPrimitive()) {
                long id = a.get("id").getAsLong();
                for (Models.Memory m : st.listMemories()) {
                    if (m != null && m.id == id) { found = m; break; }
                }
                if (found == null) return fail("未找到 id=" + id + " 的记忆");
            } else if (a.has("content")) {
                String q = a.get("content").getAsString().trim();
                if (q.isEmpty()) return fail("memory_get 需要 id 或 content");
                for (Models.Memory m : st.listMemories()) {
                    if (m != null && m.content != null && m.content.contains(q)) { found = m; break; }
                }
                if (found == null) return fail("未找到包含『" + q + "』的记忆");
            } else {
                return fail("memory_get 需要 id 或 content 参数");
            }
            String detail = "id=" + found.id + "｜分类=" + (found.category == null ? "事实" : found.category)
                    + "｜来源=" + (found.source == null ? "-" : found.source)
                    + "｜引用=" + found.hitCount + " 次\n内容：" + found.content;
            Result r = ok("已找到记忆", null);
            r.data.put("id", found.id);
            r.data.put("content", found.content == null ? "" : found.content);
            r.data.put("category", found.category == null ? "事实" : found.category);
            r.data.put("detail", detail);
            return r;
        } catch (Exception e) {
            return fail("读取记忆失败: " + e.getMessage());
        }
    }

    private static Result memory_update(Context c, JsonObject a) {
        if (!a.has("id") || !a.get("id").isJsonPrimitive()) return fail("memory_update 需要 id 参数（先用 memory_search/get 查到 id）");
        long id = a.get("id").getAsLong();
        boolean hasContent = a.has("content");
        boolean hasCat = a.has("category");
        if (!hasContent && !hasCat) return fail("memory_update 至少需要 content 或 category 之一");
        try {
            LocalStore st = LocalStore.get(c);
            Models.Memory old = null;
            for (Models.Memory m : st.listMemories()) {
                if (m != null && m.id == id) { old = m; break; }
            }
            if (old == null) return fail("未找到 id=" + id + " 的记忆，无法更新");
            String content = hasContent ? a.get("content").getAsString().trim() : old.content;
            String cat = hasCat ? a.get("category").getAsString().trim() : old.category;
            if (content == null || content.isEmpty()) return fail("更新后的 content 不能为空");
            if (cat == null || cat.isEmpty()) cat = "事实";
            if (!cat.equals("偏好") && !cat.equals("身份") && !cat.equals("事实")
                    && !cat.equals("约定") && !cat.equals("其他")) cat = "事实";
            if (content.length() > 400) content = content.substring(0, 400);
            st.updateMemory(id, content, cat);
            Result r = ok("已更新记忆（id=" + id + "）：" + content, null);
            r.data.put("id", id);
            r.data.put("content", content);
            r.data.put("category", cat);
            return r;
        } catch (Exception e) {
            return fail("更新记忆失败: " + e.getMessage());
        }
    }

    private static Result knowledge_add(Context c, JsonObject a) {
        String title = a.has("title") ? a.get("title").getAsString().trim() : "";
        String content = a.has("content") ? a.get("content").getAsString().trim() : "";
        if (title.isEmpty()) title = a.has("name") ? a.get("name").getAsString().trim() : "";
        if (title.isEmpty()) return fail("knowledge_add 缺少 title");
        if (content.isEmpty()) content = a.has("text") ? a.get("text").getAsString().trim() : "";
        if (content.isEmpty()) return fail("knowledge_add 缺少 content");
        String tags = a.has("tags") ? a.get("tags").getAsString().trim() : "";
        try {
            long id = LocalStore.get(c).addKnowledge(title, content, tags);
            Result r = ok("已写入知识库（id=" + id + "）：" + title, null);
            r.data.put("id", id);
            r.data.put("title", title);
            r.data.put("content", content);
            return r;
        } catch (Exception e) {
            return fail("写入知识库失败: " + e.getMessage());
        }
    }

    private static Result knowledge_search(Context c, JsonObject a) {
        String query = a.has("query") ? a.get("query").getAsString().trim() : "";
        if (query.isEmpty()) query = a.has("keyword") ? a.get("keyword").getAsString().trim() : "";
        try {
            LocalStore st = LocalStore.get(c);
            List<Models.Knowledge> ks = query.isEmpty()
                    ? st.listKnowledge()
                    : st.searchKnowledge(query, 20);
            StringBuilder sb = new StringBuilder();
            JsonArray arr = new JsonArray();
            for (Models.Knowledge k : ks) {
                if (k == null) continue;
                String t = (k.title == null || k.title.trim().isEmpty()) ? "知识条目" : k.title.trim();
                sb.append("#").append(k.id).append(" 【").append(t).append("】\n")
                  .append(k.content == null ? "" : k.content).append("\n");
                JsonObject o = new JsonObject();
                o.addProperty("id", k.id);
                o.addProperty("title", t);
                o.addProperty("content", k.content == null ? "" : k.content);
                o.addProperty("tags", k.tags == null ? "" : k.tags);
                arr.add(o);
            }
            Result r = ok(query.isEmpty()
                    ? "知识库共 " + st.listKnowledge().size() + " 条，返回 " + ks.size() + " 条"
                    : "知识库检索到 " + ks.size() + " 条匹配", null);
            r.data.put("count", ks.size());
            r.data.put("knowledge", sb.length() == 0 ? "（空）" : sb.toString());
            r.data.put("items", arr.toString());
            return r;
        } catch (Exception e) {
            return fail("搜索知识库失败: " + e.getMessage());
        }
    }

    private static Result knowledge_delete(Context c, JsonObject a) {
        try {
            LocalStore st = LocalStore.get(c);
            int deleted = 0;
            if (a.has("id") && a.get("id").isJsonPrimitive()) {
                st.deleteKnowledge(a.get("id").getAsLong());
                deleted = 1;
            } else if (a.has("title")) {
                String q = a.get("title").getAsString().trim();
                if (q.isEmpty()) return fail("knowledge_delete 需要 id 或 title");
                for (Models.Knowledge k : st.listKnowledge()) {
                    if (k != null && k.title != null && k.title.contains(q)) {
                        st.deleteKnowledge(k.id);
                        deleted++;
                    }
                }
            } else {
                return fail("knowledge_delete 需要 id 或 title 参数");
            }
            return ok("已从知识库删除 " + deleted + " 条知识", null);
        } catch (Exception e) {
            return fail("删除知识失败: " + e.getMessage());
        }
    }

    private static Result knowledge_get(Context c, JsonObject a) {
        try {
            LocalStore st = LocalStore.get(c);
            Models.Knowledge found = null;
            if (a.has("id") && a.get("id").isJsonPrimitive()) {
                long id = a.get("id").getAsLong();
                for (Models.Knowledge k : st.listKnowledge()) {
                    if (k != null && k.id == id) { found = k; break; }
                }
                if (found == null) return fail("未找到 id=" + id + " 的知识");
            } else if (a.has("title")) {
                String q = a.get("title").getAsString().trim();
                if (q.isEmpty()) return fail("knowledge_get 需要 id 或 title");
                for (Models.Knowledge k : st.listKnowledge()) {
                    if (k != null && k.title != null && k.title.contains(q)) { found = k; break; }
                }
                if (found == null) return fail("未找到标题包含『" + q + "』的知识");
            } else {
                return fail("knowledge_get 需要 id 或 title 参数");
            }
            String title = (found.title == null || found.title.trim().isEmpty()) ? "知识条目" : found.title;
            String detail = "id=" + found.id + "｜标题=" + title
                    + "｜标签=" + (found.tags == null ? "-" : found.tags)
                    + "｜引用=" + found.hitCount + " 次\n正文：" + (found.content == null ? "" : found.content);
            Result r = ok("已找到知识", null);
            r.data.put("id", found.id);
            r.data.put("title", title);
            r.data.put("content", found.content == null ? "" : found.content);
            r.data.put("tags", found.tags == null ? "" : found.tags);
            r.data.put("detail", detail);
            return r;
        } catch (Exception e) {
            return fail("读取知识失败: " + e.getMessage());
        }
    }

    private static Result knowledge_update(Context c, JsonObject a) {
        if (!a.has("id") || !a.get("id").isJsonPrimitive()) return fail("knowledge_update 需要 id 参数（先用 knowledge_search/get 查到 id）");
        long id = a.get("id").getAsLong();
        boolean hasTitle = a.has("title");
        boolean hasContent = a.has("content");
        boolean hasTags = a.has("tags");
        if (!hasTitle && !hasContent && !hasTags) return fail("knowledge_update 至少需要 title/content/tags 之一");
        try {
            LocalStore st = LocalStore.get(c);
            Models.Knowledge old = null;
            for (Models.Knowledge k : st.listKnowledge()) {
                if (k != null && k.id == id) { old = k; break; }
            }
            if (old == null) return fail("未找到 id=" + id + " 的知识，无法更新");
            String title = hasTitle ? a.get("title").getAsString().trim() : old.title;
            String content = hasContent ? a.get("content").getAsString().trim() : old.content;
            String tags = hasTags ? a.get("tags").getAsString().trim() : old.tags;
            if ((title == null || title.isEmpty()) && (content == null || content.isEmpty()))
                return fail("更新后的 title 与 content 不能同时为空");
            if (title == null || title.isEmpty()) title = content.length() > 12 ? content.substring(0, 12) : content;
            st.updateKnowledge(id, title, content, tags);
            Result r = ok("已更新知识（id=" + id + "）：" + title, null);
            r.data.put("id", id);
            r.data.put("title", title);
            r.data.put("content", content == null ? "" : content);
            r.data.put("tags", tags == null ? "" : tags);
            return r;
        } catch (Exception e) {
            return fail("更新知识失败: " + e.getMessage());
        }
    }

    // ============ AI 提问用户（ask_user）：气泡内提问卡，等待用户作答 ============
    private static Result tool_askUser(Context c, JsonObject a) {
        String question = a.has("question") ? a.get("question").getAsString().trim() : "";
        List<String> options = new ArrayList<>();
        if (a.has("options") && a.get("options").isJsonArray()) {
            for (JsonElement el : a.getAsJsonArray("options")) {
                if (el.isJsonPrimitive() && !el.getAsString().trim().isEmpty()) {
                    options.add(el.getAsString().trim());
                }
            }
        }
        if (question.isEmpty()) return fail("ask_user 缺少 question 参数");
        if (options.isEmpty()) { options.add("是"); options.add("否"); }
        if (options.size() > 6) options = new ArrayList<>(options.subList(0, 6));
        // 强制统一追加"其他"选项（去重 AI 可能自带的"其他/其它/other"变体）
        List<String> cleaned = new ArrayList<>();
        for (String op : options) {
            String low = op.toLowerCase(Locale.ROOT);
            if ("其他".equals(op) || "其它".equals(op) || "other".equals(low)) continue;
            cleaned.add(op);
        }
        cleaned.add("其他");
        Long convId = CUR_CONV.get();
        if (convId == null || convId <= 0) return fail("ask_user 缺少会话上下文");
        String askId = "ask_" + UUID.randomUUID().toString().substring(0, 8);
        LocalEngine.AskAnswer ans = LocalEngine.awaitUserAsk(convId, askId, question, cleaned);
        Result r = ok("已向用户提问并收到回答", null);
        r.data.put("ask_id", askId);
        r.data.put("question", question);
        r.data.put("options", cleaned);
        if (ans == null) {
            r.summary = "用户未在限定时间内回答，已跳过该提问";
            r.data.put("answered", false);
            return r;
        }
        r.summary = "用户已选择：" + ans.answer;
        r.data.put("answered", true);
        r.data.put("answer", ans.answer);
        r.data.put("is_other", ans.isOther);
        r.data.put("other_text", ans.otherText == null ? "" : ans.otherText);
        return r;
    }

    // ================= 工具方法 =================
    private static Result ok(String summary, File f) {
        Result r = new Result();
        r.ok = true;
        r.summary = summary;
        if (f != null) {
            r.path = f.getAbsolutePath();
            if (f.getName().matches(".*\\.(docx|pptx|xlsx|csv|doc|ppt|xls|txt|md|json|zip)")) r.action = "create";
        }
        return r;
    }

    private static Result okResult(String summary, File f) {
        Result r = new Result();
        r.ok = true;
        r.summary = summary;
        if (f != null) r.path = f.getAbsolutePath();
        return r;
    }

    private static Result fail(String e) {
        Result r = new Result();
        r.ok = false;
        r.error = e;
        r.summary = e;
        return r;
    }

    private static Result createResult(File f, String action) {
        Result r = new Result();
        r.ok = true;
        r.path = f.getAbsolutePath();
        r.action = action;
        return r;
    }

    private static Result updateResult(File f) {
        Result r = new Result();
        r.ok = true;
        r.path = f.getAbsolutePath();
        r.action = "update";
        return r;
    }

    private static String hex(byte[] b) {
        StringBuilder sb = new StringBuilder();
        for (byte x : b) sb.append(String.format("%02x", x));
        return sb.toString();
    }

    private static byte[] unhex(String s) {
        if (s.length() % 2 != 0) throw new IllegalArgumentException("长度必须为偶数");
        byte[] out = new byte[s.length() / 2];
        for (int i = 0; i < out.length; i++) out[i] = (byte) Integer.parseInt(s.substring(i * 2, i * 2 + 2), 16);
        return out;
    }

    private static String hashBytes(byte[] data, String alg) throws Exception {
        if (alg.toLowerCase(Locale.ROOT).contains("sha3")) {
            MessageDigest md = MessageDigest.getInstance(alg.toUpperCase(Locale.ROOT).replace("-", "-"));
            return hex(md.digest(data));
        }
        try {
            MessageDigest md = MessageDigest.getInstance(alg.toUpperCase(Locale.ROOT));
            return hex(md.digest(data));
        } catch (Exception e) {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            return hex(md.digest(data));
        }
    }

    // ---------------- 自动测试闭环：run_tests / verify ----------------

    /** 运行测试命令并回传真实输出（exit + output） */
    private static Result run_tests(Context c, JsonObject a) {
        String command = a.has("command") ? a.get("command").getAsString() : "";
        if (command.isEmpty()) return fail("缺少 command（要执行的测试命令）");
        Long conv = CUR_CONV.get();
        long convId = conv == null ? 0 : conv;
        // 高危命令同样走确认卡
        String risk = Risky.check(command);
        if (risk != null) {
            String cmdId = "tst_" + java.util.UUID.randomUUID().toString().substring(0, 8);
            boolean allow = LocalEngine.awaitShellConfirm(convId, cmdId, command, risk);
            if (!allow) return fail("用户拒绝了高危命令，未执行：" + command);
        }
        Result r = shellBlock(c, convId, command);
        r.data.put("command", command);
        return r;
    }

    /** 校验清单：逐条执行并断言输出包含 expect_contains */
    private static Result verify_checks(Context c, JsonObject a) {
        JsonArray checks = a.has("checks") && a.get("checks").isJsonArray() ? a.getAsJsonArray("checks") : new JsonArray();
        if (checks.size() == 0) return fail("缺少 checks 数组（[{name, command, expect_contains}]）");
        Long conv = CUR_CONV.get();
        long convId = conv == null ? 0 : conv;
        JsonArray results = new JsonArray();
        int pass = 0, failN = 0;
        for (JsonElement ce : checks) {
            JsonObject chk = ce.getAsJsonObject();
            String name = chk.has("name") ? chk.get("name").getAsString() : "校验";
            String command = chk.has("command") ? chk.get("command").getAsString() : "";
            String expect = chk.has("expect_contains") ? chk.get("expect_contains").getAsString() : "";
            if (command.isEmpty()) { failN++; continue; }
            String risk = Risky.check(command);
            if (risk != null) {
                String cmdId = "vrf_" + java.util.UUID.randomUUID().toString().substring(0, 8);
                boolean allow = LocalEngine.awaitShellConfirm(convId, cmdId, command, risk);
                if (!allow) {
                    JsonObject r = new JsonObject();
                    r.addProperty("name", name);
                    r.addProperty("pass", false);
                    r.addProperty("detail", "高危命令被用户拒绝，未执行");
                    results.add(r);
                    failN++;
                    continue;
                }
            }
            Result res = shellBlock(c, convId, command);
            String output = (res == null || res.data == null) ? "" : String.valueOf(res.data.getOrDefault("output", ""));
            boolean ok = res != null && res.ok && (expect.isEmpty() || output.contains(expect));
            JsonObject r = new JsonObject();
            r.addProperty("name", name);
            r.addProperty("pass", ok);
            String detail = ok ? "通过" : ((res == null || !res.ok) ? "命令执行失败" : "输出未包含期望内容: " + expect);
            r.addProperty("detail", detail);
            if (!ok) r.addProperty("output", output.length() > 600 ? output.substring(0, 600) + "…" : output);
            results.add(r);
            if (ok) pass++; else failN++;
        }
        Result r = (failN == 0) ? okResult("全部 " + pass + " 项校验通过", null) : fail(pass + " 项通过，" + failN + " 项失败");
        r.data.put("pass_count", pass);
        r.data.put("fail_count", failN);
        r.data.put("results", results.toString());
        return r;
    }

    // ---------------- 架构先行：design_arch ----------------

    /** 架构设计前置：产出架构文档 + 弹确认卡；用户允许才返回 ok 继续实现 */
    private static Result design_arch(Context c, JsonObject a) {
        String task = a.has("task") ? a.get("task").getAsString() : "";
        String content = a.has("content") ? a.get("content").getAsString() : "";
        if (task.isEmpty() && content.isEmpty()) return fail("缺少设计内容（task/content）");
        Long conv = CUR_CONV.get();
        long convId = conv == null ? 0 : conv;
        String title = a.has("title") ? a.get("title").getAsString() : task;
        if (title.length() > 60) title = title.substring(0, 60);

        // 1) 落盘架构文档 ws/arch/xxx.md
        try {
            java.io.File archDir = new java.io.File(ws(c), "arch");
            if (!archDir.exists()) archDir.mkdirs();
            String stamp = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date());
            java.io.File f = new java.io.File(archDir, "arch_" + stamp + ".md");
            try (java.io.FileWriter w = new java.io.FileWriter(f)) {
                w.write("# 架构设计：" + title + "\n\n");
                w.write("任务目标：" + task + "\n\n");
                w.write("---\n\n");
                w.write(content == null ? "" : content);
                w.write("\n");
            }
            String relPath = "arch/" + f.getName();

            // 2) 弹确认卡（复用高危确认机制）
            String preview = content == null ? "" : content;
            if (preview.length() > 220) preview = preview.substring(0, 220) + "…";
            String cmdId = "arch_" + java.util.UUID.randomUUID().toString().substring(0, 6);
            boolean allow = LocalEngine.awaitShellConfirm(convId, cmdId, title,
                    "〔架构设计确认〕是否按此设计开始实施？\n" + preview + "\n(文档已存 " + relPath + ")\n点击“允许”确认，点击“拒绝”让 AI 修改设计。");
            if (allow) {
                Result r = okResult("架构设计已确认，按方案实施", null);
                r.path = relPath;
                r.action = "create";
                r.data.put("path", relPath);
                r.data.put("confirmed", true);
                return r;
            } else {
                return fail("架构设计未获确认，请根据用户反馈调整设计后重新调用 design_arch（不进入实施）");
            }
        } catch (Exception e) {
            return fail("架构设计流程异常: " + e.getMessage());
        }
    }

    // ---------------- 语义检索：semantic_search_code ----------------

    /** 对工作区代码做语义检索（符号优先），返回 TopN 文件与行片段 */
    private static Result code_search(Context c, JsonObject a) {
        String query = a.has("query") ? a.get("query").getAsString() : "";
        if (query.trim().isEmpty()) return fail("缺少 query 检索关键词");
        int topK = 10;
        try {
            if (a.has("top_k")) topK = a.get("top_k").getAsInt();
        } catch (Exception ignored) {
        }
        java.io.File wsRoot = ws(c);
        // 构建索引（首次全量，之后增量；构建期间阻塞等待）
        CodeIndexer.ensureIndex(wsRoot);
        CodeSearch.Result sr = CodeSearch.search(query, wsRoot, topK);
        if (!sr.ok) return fail(sr.message);
        Result r = okResult(sr.message, null);
        StringBuilder sb = new StringBuilder();
        for (CodeSearch.Item it : sr.items) {
            String syms = android.text.TextUtils.join(",", it.symbols);
            sb.append(it.path).append(":").append(it.line).append(" [").append(syms).append("] ").append(it.snippet).append("\n");
        }
        r.data.put("query", query);
        r.data.put("total_files", sr.totalFiles);
        r.data.put("results", sb.toString());
        return r;
    }
}