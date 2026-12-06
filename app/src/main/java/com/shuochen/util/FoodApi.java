package com.shuochen.util;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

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

/** 公开美食接口：OpenStreetMap Overpass（附近餐厅）、TheMealDB（菜谱）、Open Food Facts（营养）。 */
public final class FoodApi {

    private static final OkHttpClient HTTP = new OkHttpClient.Builder()
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(12, TimeUnit.SECONDS)
            .build();

    private FoodApi() {}

    private static String get(String url) throws Exception {
        Request req = new Request.Builder().url(url).header("User-Agent", "deepseek-feiwu/5.2 (food helper)").get().build();
        try (Response r = HTTP.newCall(req).execute()) {
            if (!r.isSuccessful() || r.body() == null) throw new Exception("HTTP " + r.code());
            return r.body().string();
        }
    }

    private static String post(String url, String body) throws Exception {
        Request req = new Request.Builder().url(url)
                .header("User-Agent", "deepseek-feiwu/5.2 (food helper)")
                .post(okhttp3.RequestBody.create(okhttp3.MediaType.parse("application/x-www-form-urlencoded; charset=utf-8"), body))
                .build();
        try (Response r = HTTP.newCall(req).execute()) {
            if (!r.isSuccessful() || r.body() == null) throw new Exception("HTTP " + r.code());
            return r.body().string();
        }
    }

    /** Overpass 附近餐饮；返回 {center, count, items:[...]}。 */
    public static JsonObject nearby(double lat, double lon, int radius, String keyword, int limit) throws Exception {
        return nearby(lat, lon, radius, keyword, limit, "");
    }

    /** 带高德 Key 的版本：国内优先高德，失败/为空再走 OSM。 */
    public static JsonObject nearby(double lat, double lon, int radius, String keyword, int limit, String amapKey) throws Exception {
        if (amapKey != null && !amapKey.trim().isEmpty()) {
            try {
                JsonObject a = amapNearby(lat, lon, Math.min(radius, 50000), keyword, limit, amapKey.trim());
                if (a.get("count").getAsInt() > 0) return a;
            } catch (Exception ignored) { }
        }
        radius = Math.max(200, Math.min(radius, 30000));
        limit = Math.max(1, Math.min(limit, 50));
        // 免 Key 国内真实 POI：360 地图（有中文店名、地址、电话、经纬度）。
        // 国内 OSM 数据极稀疏，梅州等地会是 0 条；360 数据覆盖到地级市与县城，优先使用。
        try {
            JsonObject s360 = so360Nearby(lat, lon, radius, keyword, limit);
            if (s360.get("count").getAsInt() > 0) return s360;
        } catch (Exception ignored) { }
        // nwr 同时覆盖 node/way/relation：很多餐厅在 OSM 里画成建筑轮廓（way），
        // 旧实现只查 node，会漏掉街区里大部分真实店铺。
        String q = "[out:json][timeout:30];"
                + "nwr(around:" + radius + "," + lat + "," + lon + ")"
                + "[\"amenity\"~\"restaurant|cafe|fast_food|food_court|bar|pub|ice_cream\"];"
                + "out center " + Math.min(120, Math.max(40, limit * 4)) + ";";
        String raw = null;
        Exception last = null;
        for (String url : new String[]{
                "https://overpass-api.de/api/interpreter",
                "https://overpass.kumi.systems/api/interpreter"}) {
            try {
                raw = post(url, "data=" + URLEncoder.encode(q, "UTF-8"));
                if (raw != null && raw.contains("elements")) break;
            } catch (Exception e) {
                last = e;
            }
        }
        if (raw == null || !raw.contains("elements")) {
            // Overpass 全部不可用时：Photon（免密钥、可访问性更好）优先，再退回 Nominatim
            try {
                return photonNearby(lat, lon, radius, keyword, limit);
            } catch (Exception e) {
                try {
                    return nominatimNearby(lat, lon, radius, keyword, limit);
                } catch (Exception e2) {
                    throw last == null ? e2 : last;
                }
            }
        }

        JsonObject root;
        JsonArray els;
        try {
            root = JsonParser.parseString(raw).getAsJsonObject();
            els = root.has("elements") ? root.getAsJsonArray("elements") : new JsonArray();
            if (els.size() == 0) return photonNearby(lat, lon, radius, keyword, limit);
        } catch (Exception e) {
            try { return photonNearby(lat, lon, radius, keyword, limit); }
            catch (Exception e2) { return nominatimNearby(lat, lon, radius, keyword, limit); }
        }
        List<JsonObject> items = new ArrayList<>();
        String kw = keyword == null ? "" : keyword.trim().toLowerCase(Locale.ROOT);
        for (JsonElement e : els) {
            if (!e.isJsonObject()) continue;
            JsonObject n = e.getAsJsonObject();
            JsonObject tags = n.has("tags") && n.get("tags").isJsonObject()
                    ? n.getAsJsonObject("tags") : new JsonObject();
            String name = str(tags, "name:zh");
            if (name.isEmpty()) name = str(tags, "name");
            if (name.isEmpty()) continue;
            String cuisine = str(tags, "cuisine");
            String street = str(tags, "addr:street");
            String house = str(tags, "addr:housenumber");
            String addr = (street + house).trim();
            if (!kw.isEmpty()) {
                String hay = (name + " " + cuisine + " " + addr + " " + str(tags, "description")).toLowerCase(Locale.ROOT);
                if (!hay.contains(kw)) continue;
            }
            double nlat = n.has("lat") ? n.get("lat").getAsDouble() : 0;
            double nlon = n.has("lon") ? n.get("lon").getAsDouble() : 0;
            if ((nlat == 0 && nlon == 0) && n.has("center") && n.get("center").isJsonObject()) {
                JsonObject cen = n.getAsJsonObject("center");
                nlat = cen.has("lat") ? cen.get("lat").getAsDouble() : 0;
                nlon = cen.has("lon") ? cen.get("lon").getAsDouble() : 0;
            }
            if (nlat == 0 && nlon == 0) continue;
            JsonObject o = new JsonObject();
            o.addProperty("name", name);
            o.addProperty("type", str(tags, "amenity"));
            o.addProperty("cuisine", cuisine);
            o.addProperty("address", addr);
            o.addProperty("opening_hours", str(tags, "opening_hours"));
            o.addProperty("phone", str(tags, "phone"));
            o.addProperty("website", str(tags, "website"));
            o.addProperty("latitude", nlat);
            o.addProperty("longitude", nlon);
            o.addProperty("distance_m", Math.round(distance(lat, lon, nlat, nlon)));
            items.add(o);
        }
        Collections.sort(items, Comparator.comparingDouble(x -> x.get("distance_m").getAsDouble()));
        JsonArray out = new JsonArray();
        for (int i = 0; i < Math.min(limit, items.size()); i++) out.add(items.get(i));
        JsonObject result = new JsonObject();
        result.addProperty("center_lat", lat);
        result.addProperty("center_lon", lon);
        result.addProperty("radius_m", radius);
        result.addProperty("count", out.size());
        result.addProperty("source", "overpass");
        result.add("items", out);
        return result;
    }

    /** 360 地图免 Key 周边搜索：返回中文店名、地址、电话、经纬度，按距离过滤。 */
    private static JsonObject so360Nearby(double lat, double lon, int radius, String keyword, int limit) throws Exception {
        double dLat = radius / 111000.0;
        double dLon = radius / (111000.0 * Math.max(0.2, Math.cos(Math.toRadians(lat))));
        String kw = keyword == null || keyword.trim().isEmpty() ? "美食" : keyword.trim();
        String region = (lon - dLon) + "," + (lat - dLat) + ";" + (lon + dLon) + "," + (lat + dLat);
        StringBuilder u = new StringBuilder("http://map.360.cn/app/pit?");
        u.append("keyword=").append(URLEncoder.encode(kw, "UTF-8"))
                .append("&hquery=").append(URLEncoder.encode(kw, "UTF-8"))
                .append("&cityname=&city=&cityid=")
                .append("&batch=").append(URLEncoder.encode("2,3,4,5,6", "UTF-8"))
                .append("&number=").append(Math.min(50, Math.max(30, limit * 2)))
                .append("&citysuggestion=true&qii=true&region_id=&map_cpc=&scheme=http&ext=")
                .append("&regionType=rectangle&sid=1000&mobile=1&from_city_card=0")
                .append("&region=").append(URLEncoder.encode(region, "UTF-8"))
                .append("&mp=&address_aggregation=1&shuidixy=1&near_bus=1&p=year&poirank=on")
                .append("&cpc_num=1&cpc_abv=s0&map_level=13");
        Request req = new Request.Builder().url(u.toString())
                .header("User-Agent", "Mozilla/5.0 (Linux; Android 10) AppleWebKit/537.36 Chrome/122.0 Mobile Safari/537.36")
                .header("Referer", "https://map.360.cn/")
                .get().build();
        String raw;
        try (Response r = HTTP.newCall(req).execute()) {
            if (!r.isSuccessful() || r.body() == null) throw new Exception("360 HTTP " + r.code());
            raw = r.body().string();
        }
        JsonObject root = JsonParser.parseString(raw).getAsJsonObject();
        JsonArray pois = root.has("poi") ? root.getAsJsonArray("poi") : new JsonArray();
        List<JsonObject> items = new ArrayList<>();
        String lower = kw.toLowerCase(Locale.ROOT);
        for (JsonElement e : pois) {
            if (!e.isJsonObject()) continue;
            JsonObject p = e.getAsJsonObject();
            String name = str(p, "name").trim();
            if (name.isEmpty()) continue;
            double plat, plon;
            try {
                plat = p.get("y").getAsDouble();
                plon = p.get("x").getAsDouble();
            } catch (Exception ex) { continue; }
            if (plat == 0 && plon == 0) continue;
            double d = distance(lat, lon, plat, plon);
            if (d > radius * 1.05) continue;
            String addr = str(p, "address");
            if (addr.isEmpty()) {
                addr = (str(p, "province") + str(p, "city") + str(p, "area")).trim();
            }
            if (!lower.isEmpty() && !"美食".equals(kw) && !"餐厅".equals(kw)) {
                String hay = (name + " " + addr).toLowerCase(Locale.ROOT);
                if (!hay.contains(lower)) continue;
            }
            JsonObject o = new JsonObject();
            o.addProperty("name", name);
            o.addProperty("type", "餐饮");
            o.addProperty("cuisine", "");
            o.addProperty("address", addr);
            o.addProperty("opening_hours", "");
            o.addProperty("phone", str(p, "tel"));
            o.addProperty("website", "");
            o.addProperty("latitude", plat);
            o.addProperty("longitude", plon);
            o.addProperty("distance_m", Math.round(d));
            items.add(o);
        }
        // 去重：360 同一家店有时返回多个入口/分店名重复
        java.util.LinkedHashMap<String, JsonObject> uniq = new java.util.LinkedHashMap<>();
        for (JsonObject o : items) {
            String key = o.get("name").getAsString() + "|" + o.get("address").getAsString();
            if (!uniq.containsKey(key)) uniq.put(key, o);
        }
        items = new ArrayList<>(uniq.values());
        Collections.sort(items, Comparator.comparingDouble(x -> x.get("distance_m").getAsDouble()));
        JsonArray out = new JsonArray();
        for (int i = 0; i < Math.min(limit, items.size()); i++) out.add(items.get(i));
        JsonObject result = new JsonObject();
        result.addProperty("center_lat", lat);
        result.addProperty("center_lon", lon);
        result.addProperty("radius_m", radius);
        result.addProperty("count", out.size());
        result.addProperty("source", "360map");
        result.add("items", out);
        return result;
    }

    /** 高德 Web 服务周边搜索：国内中文店名/距离/地址更完整（免 Key 不可用，Key 由用户免费申请）。 */
    private static JsonObject amapNearby(double lat, double lon, int radius, String keyword, int limit, String key) throws Exception {
        String url = "https://restapi.amap.com/v3/place/around?key=" + URLEncoder.encode(key, "UTF-8")
                + "&location=" + lon + "," + lat
                + "&radius=" + Math.max(500, Math.min(radius, 50000))
                + "&types=050000&offset=" + Math.min(25, Math.max(1, limit))
                + "&page=1&extensions=base&sortrule=distance";
        JsonObject root = JsonParser.parseString(get(url)).getAsJsonObject();
        String status = str(root, "status");
        if (!"1".equals(status)) throw new Exception("高德：" + str(root, "info"));
        JsonArray pois = root.has("pois") ? root.getAsJsonArray("pois") : new JsonArray();
        JsonArray out = new JsonArray();
        for (JsonElement e : pois) {
            if (!e.isJsonObject()) continue;
            JsonObject p = e.getAsJsonObject();
            String name = str(p, "name");
            if (name.isEmpty()) continue;
            JsonObject o = new JsonObject();
            o.addProperty("name", name);
            o.addProperty("type", str(p, "type"));
            o.addProperty("cuisine", "");
            o.addProperty("address", str(p, "address"));
            o.addProperty("opening_hours", "");
            o.addProperty("phone", str(p, "tel"));
            o.addProperty("website", "");
            String loc = str(p, "location");
            double plat = lat, plon = lon;
            if (loc.contains(",")) {
                String[] xy = loc.split(",");
                try { plon = Double.parseDouble(xy[0]); plat = Double.parseDouble(xy[1]); } catch (Exception ignored) { }
            }
            o.addProperty("latitude", plat);
            o.addProperty("longitude", plon);
            String ds = str(p, "distance");
            double dist = ds.isEmpty() ? distance(lat, lon, plat, plon) : Double.parseDouble(ds);
            o.addProperty("distance_m", Math.round(dist));
            out.add(o);
            if (out.size() >= limit) break;
        }
        JsonObject result = new JsonObject();
        result.addProperty("center_lat", lat);
        result.addProperty("center_lon", lon);
        result.addProperty("radius_m", radius);
        result.addProperty("count", out.size());
        result.addProperty("source", "amap");
        result.add("items", out);
        return result;
    }

    /** Photon 兜底：开源 OSM 搜索，支持 bbox 限定范围。 */
    private static JsonObject photonNearby(double lat, double lon, int radius, String keyword, int limit) throws Exception {
        double dLat = radius / 111000.0;
        double dLon = radius / (111000.0 * Math.max(0.2, Math.cos(Math.toRadians(lat))));
        String q = keyword == null || keyword.trim().isEmpty() ? "restaurant" : keyword.trim();
        String url = "https://photon.komoot.io/api/?q=" + URLEncoder.encode(q, "UTF-8")
                + "&limit=" + Math.min(30, limit * 2)
                + "&bbox=" + (lon - dLon) + "," + (lat - dLat) + "," + (lon + dLon) + "," + (lat + dLat);
        JsonObject root = JsonParser.parseString(get(url)).getAsJsonObject();
        JsonArray fs = root.has("features") ? root.getAsJsonArray("features") : new JsonArray();
        List<JsonObject> items = new ArrayList<>();
        for (JsonElement e : fs) {
            if (!e.isJsonObject()) continue;
            JsonObject f = e.getAsJsonObject();
            JsonObject p = f.has("properties") && f.get("properties").isJsonObject()
                    ? f.getAsJsonObject("properties") : new JsonObject();
            JsonArray c = f.has("geometry") && f.getAsJsonObject("geometry").has("coordinates")
                    ? f.getAsJsonObject("geometry").getAsJsonArray("coordinates") : null;
            if (c == null || c.size() < 2) continue;
            double plon = c.get(0).getAsDouble(), plat = c.get(1).getAsDouble();
            double d = distance(lat, lon, plat, plon);
            if (d > radius) continue;
            String name = str(p, "name");
            if (name.isEmpty()) name = str(p, "street");
            if (name.isEmpty()) continue;
            JsonObject o = new JsonObject();
            o.addProperty("name", name);
            o.addProperty("type", str(p, "osm_value"));
            o.addProperty("cuisine", str(p, "cuisine"));
            o.addProperty("address", (str(p, "city") + str(p, "district") + str(p, "street")).trim());
            o.addProperty("opening_hours", str(p, "opening_hours"));
            o.addProperty("phone", "");
            o.addProperty("website", "");
            o.addProperty("latitude", plat);
            o.addProperty("longitude", plon);
            o.addProperty("distance_m", Math.round(d));
            items.add(o);
        }
        Collections.sort(items, Comparator.comparingDouble(x -> x.get("distance_m").getAsDouble()));
        JsonArray out = new JsonArray();
        for (int i = 0; i < Math.min(limit, items.size()); i++) out.add(items.get(i));
        JsonObject result = new JsonObject();
        result.addProperty("center_lat", lat);
        result.addProperty("center_lon", lon);
        result.addProperty("radius_m", radius);
        result.addProperty("count", out.size());
        result.addProperty("source", "photon");
        result.add("items", out);
        return result;
    }

    /** Nominatim 兜底：按视野范围搜索餐厅，返回与 nearby 相同的结构。 */
    private static JsonObject nominatimNearby(double lat, double lon, int radius, String keyword, int limit) throws Exception {
        double d = Math.max(0.005, Math.min(0.05, radius / 111000.0));
        String q = keyword == null || keyword.trim().isEmpty() ? "restaurant" : keyword.trim();
        String url = "https://nominatim.openstreetmap.org/search?format=jsonv2&limit=" + Math.min(30, limit * 2)
                + "&bounded=1&viewbox=" + (lon - d) + "," + (lat + d) + "," + (lon + d) + "," + (lat - d)
                + "&q=" + URLEncoder.encode(q, "UTF-8");
        JsonArray arr = JsonParser.parseString(get(url)).getAsJsonArray();
        List<JsonObject> items = new ArrayList<>();
        for (JsonElement e : arr) {
            if (!e.isJsonObject()) continue;
            JsonObject n = e.getAsJsonObject();
            String name = str(n, "name");
            if (name.isEmpty()) name = str(n, "display_name");
            if (name.isEmpty()) continue;
            double nlat = n.has("lat") ? n.get("lat").getAsDouble() : 0;
            double nlon = n.has("lon") ? n.get("lon").getAsDouble() : 0;
            JsonObject o = new JsonObject();
            o.addProperty("name", name);
            o.addProperty("type", str(n, "type"));
            o.addProperty("cuisine", "");
            o.addProperty("address", str(n, "display_name"));
            o.addProperty("opening_hours", "");
            o.addProperty("phone", "");
            o.addProperty("website", "");
            o.addProperty("latitude", nlat);
            o.addProperty("longitude", nlon);
            o.addProperty("distance_m", Math.round(distance(lat, lon, nlat, nlon)));
            items.add(o);
        }
        Collections.sort(items, Comparator.comparingDouble(x -> x.get("distance_m").getAsDouble()));
        JsonArray out = new JsonArray();
        for (int i = 0; i < Math.min(limit, items.size()); i++) out.add(items.get(i));
        JsonObject result = new JsonObject();
        result.addProperty("center_lat", lat);
        result.addProperty("center_lon", lon);
        result.addProperty("radius_m", radius);
        result.addProperty("count", out.size());
        result.addProperty("source", "nominatim");
        result.add("items", out);
        return result;
    }

    /** TheMealDB 免费菜谱搜索。 */
    public static JsonObject recipes(String query) throws Exception {
        String url = "https://www.themealdb.com/api/json/v1/1/search.php?s="
                + URLEncoder.encode(query == null ? "" : query.trim(), "UTF-8");
        JsonObject root = JsonParser.parseString(get(url)).getAsJsonObject();
        JsonArray meals = root.has("meals") && root.get("meals").isJsonArray()
                ? root.getAsJsonArray("meals") : new JsonArray();
        JsonArray out = new JsonArray();
        for (int i = 0; i < Math.min(6, meals.size()); i++) {
            JsonObject m = meals.get(i).getAsJsonObject();
            JsonObject o = new JsonObject();
            o.addProperty("name", str(m, "strMeal"));
            o.addProperty("category", str(m, "strCategory"));
            o.addProperty("area", str(m, "strArea"));
            o.addProperty("instructions", trim(str(m, "strInstructions"), 1800));
            JsonArray ing = new JsonArray();
            for (int k = 1; k <= 20; k++) {
                String name = str(m, "strIngredient" + k);
                String amount = str(m, "strMeasure" + k);
                if (!name.trim().isEmpty()) ing.add((amount + " " + name).trim());
            }
            o.add("ingredients", ing);
            out.add(o);
        }
        JsonObject result = new JsonObject();
        result.addProperty("count", out.size());
        result.add("recipes", out);
        return result;
    }

    /** Open Food Facts：条码查询或名称搜索。 */
    public static JsonObject nutrition(String barcode, String query) throws Exception {
        if (barcode != null && !barcode.trim().isEmpty()) {
            String url = "https://world.openfoodfacts.org/api/v2/product/"
                    + URLEncoder.encode(barcode.trim(), "UTF-8") + ".json?fields=product_name,brands,quantity,nutriments,ingredients_text,allergens,image_url";
            JsonObject root = JsonParser.parseString(get(url)).getAsJsonObject();
            JsonObject result = new JsonObject();
            if (root.has("status") && root.get("status").getAsInt() == 1 && root.has("product")) {
                result.addProperty("found", true);
                result.add("product", product(root.getAsJsonObject("product")));
            } else {
                result.addProperty("found", false);
                result.addProperty("message", "该条码在 Open Food Facts 没有记录");
            }
            return result;
        }
        String url = "https://world.openfoodfacts.org/cgi/search.pl?search_terms="
                + URLEncoder.encode(query == null ? "" : query.trim(), "UTF-8")
                + "&search_simple=1&action=process&json=1&page_size=8"
                + "&fields=product_name,brands,quantity,nutriments,ingredients_text,allergens,image_url";
        JsonObject root = JsonParser.parseString(get(url)).getAsJsonObject();
        JsonArray arr = root.has("products") && root.get("products").isJsonArray()
                ? root.getAsJsonArray("products") : new JsonArray();
        JsonArray out = new JsonArray();
        for (JsonElement e : arr) if (e.isJsonObject()) out.add(product(e.getAsJsonObject()));
        JsonObject result = new JsonObject();
        result.addProperty("found", out.size() > 0);
        result.addProperty("count", out.size());
        result.add("products", out);
        return result;
    }

    private static JsonObject product(JsonObject p) {
        JsonObject o = new JsonObject();
        o.addProperty("name", str(p, "product_name"));
        o.addProperty("brand", str(p, "brands"));
        o.addProperty("quantity", str(p, "quantity"));
        o.addProperty("ingredients", trim(str(p, "ingredients_text"), 800));
        o.addProperty("allergens", str(p, "allergens"));
        o.addProperty("image", str(p, "image_url"));
        if (p.has("nutriments") && p.get("nutriments").isJsonObject()) {
            JsonObject n = p.getAsJsonObject("nutriments");
            JsonObject nut = new JsonObject();
            for (String k : new String[]{"energy-kcal_100g", "proteins_100g", "fat_100g",
                    "carbohydrates_100g", "sugars_100g", "salt_100g", "fiber_100g"}) {
                if (n.has(k)) nut.addProperty(k, n.get(k).getAsDouble());
            }
            o.add("per_100g", nut);
        }
        return o;
    }

    private static String str(JsonObject o, String k) {
        try { return o.has(k) && !o.get(k).isJsonNull() ? o.get(k).getAsString() : ""; }
        catch (Throwable e) { return ""; }
    }

    private static String trim(String s, int max) {
        if (s == null) return "";
        s = s.replace("\r", "").trim();
        return s.length() > max ? s.substring(0, max) + "…" : s;
    }

    private static double distance(double lat1, double lon1, double lat2, double lon2) {
        double r = 6371000;
        double p1 = Math.toRadians(lat1), p2 = Math.toRadians(lat2);
        double dp = Math.toRadians(lat2 - lat1), dl = Math.toRadians(lon2 - lon1);
        double a = Math.sin(dp / 2) * Math.sin(dp / 2)
                + Math.cos(p1) * Math.cos(p2) * Math.sin(dl / 2) * Math.sin(dl / 2);
        return r * 2 * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
    }
}
