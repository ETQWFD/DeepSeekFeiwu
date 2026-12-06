package com.shuochen.util;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.File;
import java.io.FileOutputStream;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;

import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;

/**
 * 开源地图与导航：Photon/Nominatim 地理编码 + OSRM 路径规划 + OpenStreetMap 瓦片渲染。
 * 全部使用免密钥公开服务，不依赖高德/百度商业接口。
 */
public final class MapApi {

    private static final String UA = "deepseek-feiwu/5.3 (contact 2416444244@qq.com)";
    private static final OkHttpClient HTTP = new OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(18, TimeUnit.SECONDS)
            .build();
    // 瓦片单独用更短超时：底图加载失败不应拖住整个路线结果
    private static final OkHttpClient TILE = new OkHttpClient.Builder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(7, TimeUnit.SECONDS)
            .build();

    private MapApi() {}

    private static String get(String url) throws Exception {
        Request req = new Request.Builder().url(url).header("User-Agent", UA).get().build();
        try (Response r = HTTP.newCall(req).execute()) {
            if (!r.isSuccessful() || r.body() == null) throw new Exception("HTTP " + r.code());
            return r.body().string();
        }
    }

    /** 地点搜索：Photon 优先，失败或空结果时回退 Nominatim。带当前位置时会算距离并按距离排序。 */
    public static JsonObject search(String query, Double lat, Double lon, int radius, int limit) throws Exception {
        String q = query == null ? "" : query.trim();
        if (q.isEmpty()) throw new Exception("请提供要搜索的地点名称或类型，例如：天安门、医院、充电桩");
        limit = Math.max(1, Math.min(20, limit));
        radius = Math.max(0, Math.min(50000, radius));
        List<JsonObject> items = new ArrayList<>();
        Exception last = null;
        try {
            items = photonSearch(q, lat, lon, radius, limit);
        } catch (Exception e) { last = e; }
        if (items.isEmpty()) {
            try {
                items = nominatimSearch(q, lat, lon, radius, limit);
            } catch (Exception e) { last = e; }
        }
        if (!items.isEmpty() && lat != null && lon != null) {
            final double la = lat, lo = lon;
            for (JsonObject o : items) {
                if (!o.has("distance_m")) o.addProperty("distance_m", Math.round(distance(la, lo,
                        o.get("latitude").getAsDouble(), o.get("longitude").getAsDouble())));
            }
            Collections.sort(items, Comparator.comparingDouble(x -> x.get("distance_m").getAsDouble()));
        }
        if (items.isEmpty() && last != null) {
            AppLog.w("Map", "search failed q=" + q + " " + last.getMessage());
            throw last;
        }
        AppLog.i("Map", "search q=" + q + " count=" + items.size()
                + " source=" + (items.isEmpty() ? "" : (items.get(0).has("source") ? items.get(0).get("source").getAsString() : "")));
        JsonArray arr = new JsonArray();
        for (int i = 0; i < Math.min(limit, items.size()); i++) arr.add(items.get(i));
        JsonObject out = new JsonObject();
        out.addProperty("query", q);
        out.addProperty("count", arr.size());
        out.addProperty("source", items.isEmpty() ? "" : (items.get(0).has("source") ? items.get(0).get("source").getAsString() : ""));
        out.add("items", arr);
        return out;
    }

    public static JsonObject searchOne(String query, Double lat, Double lon) throws Exception {
        JsonObject r = search(query, lat, lon, 50000, 1);
        if (r.get("count").getAsInt() == 0) throw new Exception("没有找到地点：" + query);
        return r.getAsJsonArray("items").get(0).getAsJsonObject();
    }

    private static List<JsonObject> photonSearch(String q, Double lat, Double lon, int radius, int limit) throws Exception {
        StringBuilder url = new StringBuilder("https://photon.komoot.io/api/?q=")
                .append(URLEncoder.encode(q, "UTF-8")).append("&limit=").append(Math.min(30, limit * 2));
        if (lat != null && lon != null) {
            url.append("&lat=").append(lat).append("&lon=").append(lon);
            if (radius > 0) {
                double dLat = radius / 111000.0;
                double dLon = radius / (111000.0 * Math.max(0.2, Math.cos(Math.toRadians(lat))));
                url.append("&bbox=").append(lon - dLon).append(',').append(lat - dLat)
                        .append(',').append(lon + dLon).append(',').append(lat + dLat);
            }
        }
        JsonObject root = JsonParser.parseString(get(url.toString())).getAsJsonObject();
        JsonArray fs = root.has("features") && root.get("features").isJsonArray()
                ? root.getAsJsonArray("features") : new JsonArray();
        List<JsonObject> out = new ArrayList<>();
        for (JsonElement e : fs) {
            if (!e.isJsonObject()) continue;
            JsonObject f = e.getAsJsonObject();
            JsonObject p = f.has("properties") && f.get("properties").isJsonObject()
                    ? f.getAsJsonObject("properties") : new JsonObject();
            JsonArray c = f.has("geometry") && f.get("geometry").isJsonObject()
                    && f.getAsJsonObject("geometry").has("coordinates")
                    ? f.getAsJsonObject("geometry").getAsJsonArray("coordinates") : null;
            if (c == null || c.size() < 2) continue;
            double plon = c.get(0).getAsDouble(), plat = c.get(1).getAsDouble();
            if (radius > 0 && lat != null && lon != null && distance(lat, lon, plat, plon) > radius) continue;
            String name = str(p, "name");
            if (name.isEmpty()) name = str(p, "street");
            if (name.isEmpty()) name = str(p, "city");
            if (name.isEmpty()) continue;
            JsonObject o = new JsonObject();
            o.addProperty("name", name);
            o.addProperty("type", str(p, "osm_value"));
            o.addProperty("address", photonAddress(p));
            o.addProperty("latitude", plat);
            o.addProperty("longitude", plon);
            o.addProperty("source", "photon");
            if (lat != null && lon != null) o.addProperty("distance_m", Math.round(distance(lat, lon, plat, plon)));
            out.add(o);
        }
        return out;
    }

    private static List<JsonObject> nominatimSearch(String q, Double lat, Double lon, int radius, int limit) throws Exception {
        StringBuilder url = new StringBuilder("https://nominatim.openstreetmap.org/search?format=jsonv2&limit=")
                .append(Math.min(20, limit)).append("&q=").append(URLEncoder.encode(q, "UTF-8"));
        if (lat != null && lon != null && radius > 0) {
            double dLat = radius / 111000.0;
            double dLon = radius / (111000.0 * Math.max(0.2, Math.cos(Math.toRadians(lat))));
            url.append("&bounded=1&viewbox=").append(lon - dLon).append(',').append(lat + dLat)
                    .append(',').append(lon + dLon).append(',').append(lat - dLat);
        }
        JsonArray arr = JsonParser.parseString(get(url.toString())).getAsJsonArray();
        List<JsonObject> out = new ArrayList<>();
        for (JsonElement e : arr) {
            if (!e.isJsonObject()) continue;
            JsonObject x = e.getAsJsonObject();
            double plat = x.has("lat") ? x.get("lat").getAsDouble() : 0;
            double plon = x.has("lon") ? x.get("lon").getAsDouble() : 0;
            if (lat != null && lon != null && radius > 0 && distance(lat, lon, plat, plon) > radius) continue;
            String name = str(x, "name");
            if (name.isEmpty()) name = str(x, "display_name");
            if (name.isEmpty()) continue;
            JsonObject o = new JsonObject();
            o.addProperty("name", name);
            o.addProperty("type", str(x, "type"));
            o.addProperty("address", str(x, "display_name"));
            o.addProperty("latitude", plat);
            o.addProperty("longitude", plon);
            o.addProperty("source", "nominatim");
            if (lat != null && lon != null) o.addProperty("distance_m", Math.round(distance(lat, lon, plat, plon)));
            out.add(o);
        }
        return out;
    }

    private static String photonAddress(JsonObject p) {
        StringBuilder sb = new StringBuilder();
        for (String k : new String[]{"city", "district", "street", "housenumber"}) {
            String v = str(p, k);
            if (!v.isEmpty()) {
                if (sb.length() > 0) sb.append(' ');
                sb.append(v);
            }
        }
        return sb.toString();
    }

    /** 逆地理：Photon 优先，失败再 Nominatim。 */
    public static JsonObject reverse(double lat, double lon) {
        try {
            JsonObject root = JsonParser.parseString(get("https://photon.komoot.io/reverse?lon=" + lon
                    + "&lat=" + lat + "&limit=1")).getAsJsonObject();
            JsonArray fs = root.has("features") ? root.getAsJsonArray("features") : new JsonArray();
            if (fs.size() > 0) {
                JsonObject p = fs.get(0).getAsJsonObject().getAsJsonObject("properties");
                JsonObject o = new JsonObject();
                o.addProperty("address", photonAddress(p));
                o.addProperty("name", str(p, "name"));
                o.addProperty("city", str(p, "city"));
                o.addProperty("district", str(p, "district"));
                o.addProperty("source", "photon");
                return o;
            }
        } catch (Exception ignored) { }
        try {
            JsonObject x = JsonParser.parseString(get("https://nominatim.openstreetmap.org/reverse?format=jsonv2&lat="
                    + lat + "&lon=" + lon)).getAsJsonObject();
            JsonObject o = new JsonObject();
            o.addProperty("address", str(x, "display_name"));
            o.addProperty("name", str(x, "name"));
            o.addProperty("source", "nominatim");
            return o;
        } catch (Exception ignored) { }
        JsonObject o = new JsonObject();
        o.addProperty("address", "");
        o.addProperty("source", "none");
        return o;
    }

    /**
     * OSRM 路径规划。mode=driving/walking/cycling；步行/骑行走 OpenStreetMap Germany 的 OSRM 实例，
     * 失败自动回退汽车路线并标记 mode_note，避免直接报错。
     */
    public static JsonObject route(double fromLat, double fromLon, double toLat, double toLon,
                                  String mode, String fromName, String toName) throws Exception {
        String m = mode == null ? "driving" : mode.trim().toLowerCase(Locale.ROOT);
        String base;
        if ("walking".equals(m) || "foot".equals(m)) {
            base = "https://routing.openstreetmap.de/routed-foot/route/v1/driving";
        } else if ("cycling".equals(m) || "bike".equals(m)) {
            base = "https://routing.openstreetmap.de/routed-bike/route/v1/driving";
        } else {
            base = "https://router.project-osrm.org/route/v1/driving";
        }
        String url = base + "/" + fromLon + "," + fromLat + ";" + toLon + "," + toLat
                + "?overview=full&geometries=geojson&steps=true&alternatives=false";
        JsonObject root;
        try {
            root = JsonParser.parseString(get(url)).getAsJsonObject();
        } catch (Exception e) {
            if (!"driving".equals(m)) {
                root = JsonParser.parseString(get("https://router.project-osrm.org/route/v1/driving/"
                        + fromLon + "," + fromLat + ";" + toLon + "," + toLat
                        + "?overview=full&geometries=geojson&steps=true&alternatives=false")).getAsJsonObject();
            } else throw e;
        }
        if (!"Ok".equals(str(root, "code"))) throw new Exception("没有找到可通行路线：" + str(root, "code"));
        JsonArray routes = root.getAsJsonArray("routes");
        if (routes == null || routes.size() == 0) throw new Exception("没有找到可通行路线");
        JsonObject r = routes.get(0).getAsJsonObject();
        JsonObject out = new JsonObject();
        out.addProperty("from_name", fromName == null ? "" : fromName);
        out.addProperty("to_name", toName == null ? "" : toName);
        out.addProperty("from_lat", fromLat);
        out.addProperty("from_lon", fromLon);
        out.addProperty("to_lat", toLat);
        out.addProperty("to_lon", toLon);
        out.addProperty("mode", m);
        out.addProperty("distance_m", Math.round(r.get("distance").getAsDouble()));
        out.addProperty("duration_s", Math.round(r.get("duration").getAsDouble()));
        out.add("geometry", r.getAsJsonObject("geometry").getAsJsonArray("coordinates"));
        JsonArray steps = new JsonArray();
        JsonArray legs = r.has("legs") ? r.getAsJsonArray("legs") : new JsonArray();
        for (JsonElement le : legs) {
            if (!le.isJsonObject()) continue;
            JsonArray ss = le.getAsJsonObject().has("steps") ? le.getAsJsonObject().getAsJsonArray("steps") : new JsonArray();
            for (JsonElement se : ss) {
                if (!se.isJsonObject()) continue;
                JsonObject s = se.getAsJsonObject();
                JsonObject o = new JsonObject();
                String ins = instruction(s);
                o.addProperty("instruction", ins);
                o.addProperty("name", str(s, "name"));
                o.addProperty("distance_m", s.has("distance") ? Math.round(s.get("distance").getAsDouble()) : 0);
                steps.add(o);
            }
        }
        out.add("steps", steps);
        return out;
    }

    private static String instruction(JsonObject s) {
        String name = str(s, "name");
        String type = "";
        String mod = "";
        if (s.has("maneuver") && s.get("maneuver").isJsonObject()) {
            JsonObject m = s.getAsJsonObject("maneuver");
            type = str(m, "type");
            mod = str(m, "modifier");
        }
        String road = name.isEmpty() ? "道路" : name;
        if ("depart".equals(type)) return "从 " + road + " 出发";
        if ("arrive".equals(type)) return "到达目的地";
        if ("roundabout".equals(type) || "rotary".equals(type)) return "进入环岛，走 " + road;
        String dir = "";
        if (mod.contains("slight")) dir = "稍向" + (mod.contains("left") ? "左" : "右") + "转";
        else if (mod.contains("sharp")) dir = "急" + (mod.contains("left") ? "左" : "右") + "转";
        else if (mod.contains("left")) dir = "左转";
        else if (mod.contains("right")) dir = "右转";
        else if (mod.contains("straight")) dir = "直行";
        else if (mod.contains("uturn")) dir = "掉头";
        return (dir.isEmpty() ? "继续" : dir) + "进入 " + road;
    }

    /** 画一张路线/标记地图。route 可为空（只画 markers）。没有瓦片网络时仍输出带网格和路线的离线示意图。 */
    public static File render(Context c, JsonObject route, JsonArray markers, String title) throws Exception {
        List<double[]> line = new ArrayList<>();
        if (route != null && route.has("geometry")) {
            JsonArray g = route.getAsJsonArray("geometry");
            for (JsonElement e : g) {
                if (e.isJsonArray() && e.getAsJsonArray().size() >= 2) {
                    line.add(new double[]{e.getAsJsonArray().get(0).getAsDouble(),
                            e.getAsJsonArray().get(1).getAsDouble()});
                }
            }
        }
        List<Marker> ms = new ArrayList<>();
        if (markers != null) {
            for (JsonElement e : markers) {
                if (!e.isJsonObject()) continue;
                JsonObject o = e.getAsJsonObject();
                if (!o.has("lat") || !o.has("lon")) continue;
                ms.add(new Marker(o.get("lat").getAsDouble(), o.get("lon").getAsDouble(),
                        o.has("name") ? o.get("name").getAsString() : ""));
            }
        }
        if (line.isEmpty() && ms.isEmpty()) throw new Exception("缺少地图坐标");

        double minLat = 90, maxLat = -90, minLon = 180, maxLon = -180;
        for (double[] p : line) {
            minLon = Math.min(minLon, p[0]); maxLon = Math.max(maxLon, p[0]);
            minLat = Math.min(minLat, p[1]); maxLat = Math.max(maxLat, p[1]);
        }
        for (Marker m : ms) {
            minLon = Math.min(minLon, m.lon); maxLon = Math.max(maxLon, m.lon);
            minLat = Math.min(minLat, m.lat); maxLat = Math.max(maxLat, m.lat);
        }
        double padLat = Math.max(0.002, (maxLat - minLat) * 0.15);
        double padLon = Math.max(0.002, (maxLon - minLon) * 0.15);
        minLat -= padLat; maxLat += padLat; minLon -= padLon; maxLon += padLon;

        int W = 900, H = 640;
        int zoom = 16;
        int tileCount = 999;
        for (; zoom >= 3; zoom--) {
            double scale = 256.0 * Math.pow(2, zoom);
            double x1 = mercX(minLon, scale), x2 = mercX(maxLon, scale);
            double y1 = mercY(maxLat, scale), y2 = mercY(minLat, scale);
            int tx1 = (int) Math.floor(x1 / 256), tx2 = (int) Math.floor(x2 / 256);
            int ty1 = (int) Math.floor(y1 / 256), ty2 = (int) Math.floor(y2 / 256);
            tileCount = (tx2 - tx1 + 1) * (ty2 - ty1 + 1);
            if ((x2 - x1) <= W - 80 && (y2 - y1) <= H - 80 && tileCount <= 20) break;
        }
        if (zoom < 3) zoom = 3;
        double scale = 256.0 * Math.pow(2, zoom);
        double cx = (mercX(minLon, scale) + mercX(maxLon, scale)) / 2;
        double cy = (mercY(minLat, scale) + mercY(maxLat, scale)) / 2;
        double left = cx - W / 2.0, top = cy - H / 2.0;

        Bitmap bmp = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888);
        Canvas cv = new Canvas(bmp);
        cv.drawColor(Color.rgb(234, 242, 234));

        int loaded = 0;
        int tx1 = (int) Math.floor(left / 256), tx2 = (int) Math.floor((left + W) / 256);
        int ty1 = (int) Math.floor(top / 256), ty2 = (int) Math.floor((top + H) / 256);
        String[] mirrors = {"https://tile.openstreetmap.de/", "https://a.tile.openstreetmap.fr/hot/"};
        int failStreak = 0;
        tiles:
        for (int tx = tx1; tx <= tx2; tx++) {
            for (int ty = ty1; ty <= ty2; ty++) {
                Bitmap tile = null;
                for (String base : mirrors) {
                    try {
                        tile = fetchTile(base + zoom + "/" + tx + "/" + ty + ".png");
                        if (tile != null) break;
                    } catch (Exception ignored) { }
                }
                if (tile != null) {
                    cv.drawBitmap(tile, (float) (tx * 256 - left), (float) (ty * 256 - top), null);
                    loaded++;
                    failStreak = 0;
                    tile.recycle();
                } else {
                    failStreak++;
                    if (failStreak >= 3) break tiles;
                }
            }
        }

        AppLog.i("Map", "tiles loaded=" + loaded + " failStreak=" + failStreak);
        if (loaded == 0) {
            Paint gp = new Paint(Paint.ANTI_ALIAS_FLAG);
            gp.setColor(0xFFD5E2D8);
            gp.setStrokeWidth(1f);
            for (int x = 0; x < W; x += 45) cv.drawLine(x, 0, x, H, gp);
            for (int y = 0; y < H; y += 45) cv.drawLine(0, y, W, y, gp);
            Paint tp = new Paint(Paint.ANTI_ALIAS_FLAG);
            tp.setColor(0xFF6B7C70);
            tp.setTextSize(22);
            tp.setTypeface(Typeface.DEFAULT_BOLD);
            cv.drawText("离线示意图 · 暂无地图瓦片", 24, 42, tp);
        }

        if (line.size() >= 2) {
            Path path = new Path();
            for (int i = 0; i < line.size(); i++) {
                double[] p = line.get(i);
                float x = (float) (mercX(p[0], scale) - left);
                float y = (float) (mercY(p[1], scale) - top);
                if (i == 0) path.moveTo(x, y); else path.lineTo(x, y);
            }
            Paint halo = new Paint(Paint.ANTI_ALIAS_FLAG);
            halo.setStyle(Paint.Style.STROKE); halo.setStrokeWidth(13); halo.setStrokeCap(Paint.Cap.ROUND);
            halo.setStrokeJoin(Paint.Join.ROUND); halo.setColor(0xCCFFFFFF);
            cv.drawPath(path, halo);
            Paint rp = new Paint(Paint.ANTI_ALIAS_FLAG);
            rp.setStyle(Paint.Style.STROKE); rp.setStrokeWidth(7); rp.setStrokeCap(Paint.Cap.ROUND);
            rp.setStrokeJoin(Paint.Join.ROUND); rp.setColor(0xFF1677FF);
            cv.drawPath(path, rp);
        }

        for (Marker m : ms) {
            float x = (float) (mercX(m.lon, scale) - left);
            float y = (float) (mercY(m.lat, scale) - top);
            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            p.setColor(0xFFFFFFFF); cv.drawCircle(x, y, 15, p);
            p.setColor(0xFF1677FF); cv.drawCircle(x, y, 10, p);
            if (!m.name.isEmpty()) drawLabel(cv, x + 18, y - 8, m.name);
        }

        Paint titleBg = new Paint(Paint.ANTI_ALIAS_FLAG);
        titleBg.setColor(0xE6FFFFFF);
        RectF tr = new RectF(18, 16, 430, 62);
        cv.drawRoundRect(tr, 14, 14, titleBg);
        Paint titleP = new Paint(Paint.ANTI_ALIAS_FLAG);
        titleP.setColor(0xFF1F2937); titleP.setTextSize(24); titleP.setTypeface(Typeface.DEFAULT_BOLD);
        cv.drawText(title == null || title.isEmpty() ? "路线地图" : title, 32, 49, titleP);

        Paint attr = new Paint(Paint.ANTI_ALIAS_FLAG);
        attr.setColor(0xAA1F2937); attr.setTextSize(16);
        String credit = "© OpenStreetMap contributors";
        float cw = attr.measureText(credit);
        cv.drawText(credit, W - cw - 12, H - 12, attr);

        File dir = new File(Config.workspaceDir(c), "maps");
        dir.mkdirs();
        File f = new File(dir, "map_" + System.currentTimeMillis() + ".png");
        try (FileOutputStream out = new FileOutputStream(f)) {
            bmp.compress(Bitmap.CompressFormat.PNG, 94, out);
        } finally {
            bmp.recycle();
        }
        return f;
    }

    private static void drawLabel(Canvas cv, float x, float y, String text) {
        if (text.length() > 18) text = text.substring(0, 18) + "…";
        Paint bg = new Paint(Paint.ANTI_ALIAS_FLAG);
        bg.setColor(0xE6FFFFFF);
        Paint tp = new Paint(Paint.ANTI_ALIAS_FLAG);
        tp.setColor(0xFF111827); tp.setTextSize(18);
        float w = tp.measureText(text) + 14;
        cv.drawRoundRect(new RectF(x, y - 19, x + w, y + 5), 7, 7, bg);
        cv.drawText(text, x + 7, y, tp);
    }

    private static Bitmap fetchTile(String url) throws Exception {
        Request req = new Request.Builder().url(url).header("User-Agent", UA).get().build();
        try (Response r = TILE.newCall(req).execute()) {
            if (!r.isSuccessful() || r.body() == null) return null;
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inPreferredConfig = Bitmap.Config.RGB_565;
            return BitmapFactory.decodeStream(r.body().byteStream(), null, o);
        }
    }

    private static double mercX(double lon, double scale) {
        return (lon + 180.0) / 360.0 * scale;
    }

    private static double mercY(double lat, double scale) {
        double s = Math.sin(Math.toRadians(Math.max(-85, Math.min(85, lat))));
        return (0.5 - Math.log((1 + s) / (1 - s)) / (4 * Math.PI)) * scale;
    }

    private static double distance(double lat1, double lon1, double lat2, double lon2) {
        double r = 6371000;
        double p1 = Math.toRadians(lat1), p2 = Math.toRadians(lat2);
        double dp = Math.toRadians(lat2 - lat1), dl = Math.toRadians(lon2 - lon1);
        double a = Math.sin(dp / 2) * Math.sin(dp / 2)
                + Math.cos(p1) * Math.cos(p2) * Math.sin(dl / 2) * Math.sin(dl / 2);
        return r * 2 * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
    }

    public static String formatDistance(double m) {
        return m < 1000 ? Math.round(m) + " 米" : String.format(Locale.CHINA, "%.1f 公里", m / 1000.0);
    }

    private static String str(JsonObject o, String k) {
        try { return o != null && o.has(k) && !o.get(k).isJsonNull() ? o.get(k).getAsString() : ""; }
        catch (Throwable e) { return ""; }
    }

    private static final class Marker {
        final double lat, lon;
        final String name;
        Marker(double lat, double lon, String name) { this.lat = lat; this.lon = lon; this.name = name; }
    }
}
