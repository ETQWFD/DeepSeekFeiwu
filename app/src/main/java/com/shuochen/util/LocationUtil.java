package com.shuochen.util;

import android.Manifest;
import android.annotation.SuppressLint;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.location.Address;
import android.location.Geocoder;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.Bundle;
import android.os.Looper;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * 设备定位：GPS/网络/被动缓存 + 主动单次定位 + IP 兜底 + 上次成功位置缓存。
 *
 * 旧实现只挑一个 provider，网络 provider 在室内经常 8 秒拿不到就整个失败；
 * 现在同时监听 GPS 与网络，谁先给出可用精度就用谁，并且保留上一次成功位置。
 */
public final class LocationUtil {

    private static final String CACHE = "location_cache";
    private static final long CACHE_MAX_MS = 7L * 24 * 3600 * 1000;

    private LocationUtil() {}

    public static boolean hasPermission(Context c) {
        if (c == null) return false;
        boolean fine = c.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)
                == PackageManager.PERMISSION_GRANTED;
        boolean coarse = c.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION)
                == PackageManager.PERMISSION_GRANTED;
        return fine || coarse;
    }

    private static boolean hasFine(Context c) {
        return c != null && c.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)
                == PackageManager.PERMISSION_GRANTED;
    }

    /** 地名/城市中心地理编码：没有定位权限、IP 定位偏城市、或用户直接说“梅州”时使用。 */
    public static JsonObject geocode(Context c, String place) throws Exception {
        String q = place == null ? "" : place.trim();
        if (q.isEmpty()) throw new Exception("缺少城市或地名");
        // 1) 系统 Geocoder（华为/Google 都可能返回城市中心）
        try {
            Geocoder g = new Geocoder(c, Locale.getDefault());
            List<Address> list = g.getFromLocationName(q, 1);
            if (list != null && !list.isEmpty()) {
                Address a = list.get(0);
                if (a.hasLatitude() && a.hasLongitude()) {
                    JsonObject o = new JsonObject();
                    o.addProperty("latitude", a.getLatitude());
                    o.addProperty("longitude", a.getLongitude());
                    o.addProperty("accuracy_m", 3000);
                    o.addProperty("provider", "geocoder");
                    o.addProperty("source", "city");
                    o.addProperty("stale", false);
                    StringBuilder sb = new StringBuilder(q);
                    if (a.getLocality() != null && !q.contains(a.getLocality())) sb.append(' ').append(a.getLocality());
                    o.addProperty("address", sb.toString());
                    if (a.getLocality() != null) o.addProperty("city", a.getLocality());
                    if (a.getSubLocality() != null) o.addProperty("district", a.getSubLocality());
                    return o;
                }
            }
        } catch (Throwable ignored) { }
        // 2) 开源 Photon/Nominatim 兜底
        JsonObject hit = MapApi.searchOne(q, null, null);
        JsonObject o = new JsonObject();
        o.addProperty("latitude", hit.get("latitude").getAsDouble());
        o.addProperty("longitude", hit.get("longitude").getAsDouble());
        o.addProperty("accuracy_m", 3000);
        o.addProperty("provider", "photon");
        o.addProperty("source", "city");
        o.addProperty("stale", false);
        o.addProperty("address", hit.has("address") ? hit.get("address").getAsString() : q);
        o.addProperty("city", q);
        return o;
    }

    /** 优先用用户明确说的城市/地名，没给才用设备定位。 */
    public static JsonObject currentOrGeocode(Context c, String place) throws Exception {
        if (place != null && !place.trim().isEmpty()) {
            try { return geocode(c, place); } catch (Throwable ignored) { }
        }
        return current(c);
    }

    @SuppressLint("MissingPermission")
    public static JsonObject current(Context c) throws Exception {
        if (!hasPermission(c)) {
            AppLog.w("Location", "permission denied");
            throw new SecurityException("没有定位权限。请到 系统设置 → 应用 → 本应用 → 权限 → 位置，选择“使用应用时允许”。");
        }
        AppLog.i("Location", "current start fine=" + hasFine(c));
        LocationManager lm = (LocationManager) c.getSystemService(Context.LOCATION_SERVICE);
        if (lm == null) throw new Exception("系统定位服务不可用");

        Location best = null;
        // 1) 所有 provider 的最后位置，先保证有可用结果
        for (String p : new String[]{LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER,
                LocationManager.PASSIVE_PROVIDER}) {
            try {
                if (!lm.isProviderEnabled(p)) continue;
                Location l = lm.getLastKnownLocation(p);
                if (valid(l) && (best == null || better(l, best))) best = l;
            } catch (Throwable ignored) { }
        }
        AppLog.i("Location", "last known " + (best == null ? "none" : best.getProvider()
                + " acc=" + best.getAccuracy() + " age=" + (System.currentTimeMillis() - best.getTime())));

        // 2) 主动定位：同时等 GPS 与网络，10 秒内拿到最好的一个
        boolean needFresh = best == null || System.currentTimeMillis() - best.getTime() > 2 * 60 * 1000L;
        if (needFresh) {
            Location fresh = requestFresh(lm);
            if (valid(fresh) && (best == null || better(fresh, best))) best = fresh;
        }
        // 最后位置超过 30 分钟就不再当“当前位置”用，避免跨城市后仍显示旧地点
        if (best != null && System.currentTimeMillis() - best.getTime() > 30L * 60 * 1000) {
            AppLog.w("Location", "last known too old, discard provider=" + best.getProvider());
            best = null;
        }

        // 3) 没有实时定位：先用 IP（城市级但通常是当前城市），避免拿几天前的外地位置冒充“附近”
        if (best == null) {
            JsonObject ip = ipLocate(c);
            if (ip != null) return ip;
        }
        // 4) IP 也不可用：才用上次成功位置；超过 2 小时会明确标记很旧
        if (best == null) {
            JsonObject cached = loadCache(c);
            if (cached != null) {
                long at = cached.has("time") ? cached.get("time").getAsLong() : 0;
                AppLog.w("Location", "using cached location age=" + (System.currentTimeMillis() - at));
                return cached;
            }
            AppLog.w("Location", "no provider/last known/ip");
            throw new Exception("暂时拿不到位置。请打开系统“位置信息”，给本应用“使用应用时允许”权限，到窗边/室外再试；也可以在对话里直接说“梅州市梅江区XX路”。");
        }

        AppLog.i("Location", "got " + best.getProvider() + " acc=" + best.getAccuracy()
                + " age=" + (System.currentTimeMillis() - best.getTime()));
        JsonObject o = new JsonObject();
        o.addProperty("latitude", best.getLatitude());
        o.addProperty("longitude", best.getLongitude());
        o.addProperty("accuracy_m", Math.round(best.getAccuracy() * 10) / 10.0);
        o.addProperty("provider", best.getProvider() == null ? "" : best.getProvider());
        o.addProperty("time", best.getTime());
        o.addProperty("stale", System.currentTimeMillis() - best.getTime() > 5 * 60 * 1000L);
        fillAddress(c, o, best.getLatitude(), best.getLongitude());
        saveCache(c, o);
        AppLog.i("Location", "address=" + (o.has("address") ? o.get("address").getAsString() : ""));
        return o;
    }

    private static boolean better(Location a, Location b) {
        if (a == null) return false;
        if (b == null) return true;
        // 时效优先：昨天的高精度 GPS 不能压过刚刚拿到的网络定位
        boolean af = isFresh(a), bf = isFresh(b);
        if (af != bf) return af;
        // 精度优先；精度接近时用更新的
        if (a.hasAccuracy() && b.hasAccuracy()) {
            float d = a.getAccuracy() - b.getAccuracy();
            if (Math.abs(d) > 30) return d < 0;
        }
        return a.getTime() > b.getTime();
    }

    private static boolean isFresh(Location l) {
        return l != null && System.currentTimeMillis() - l.getTime() <= 10 * 60 * 1000L;
    }

    private static boolean valid(Location l) {
        if (l == null) return false;
        double la = l.getLatitude(), lo = l.getLongitude();
        if (Double.isNaN(la) || Double.isNaN(lo)) return false;
        // 拒绝模拟定位/未初始化 provider 返回的 0,0
        return Math.abs(la) > 0.0001 || Math.abs(lo) > 0.0001;
    }

    /** 同时请求 GPS + 网络；GPS 先到就用 GPS，网络先到但精度差则继续等 GPS。 */
    @SuppressLint("MissingPermission")
    private static Location requestFresh(LocationManager lm) {
        final Location[] best = new Location[1];
        final CountDownLatch done = new CountDownLatch(1);
        LocationListener listener = new LocationListener() {
            @Override public void onLocationChanged(Location location) {
                if (location == null) return;
                synchronized (best) {
                    if (best[0] == null || better(location, best[0])) best[0] = location;
                }
                // 精度 <=100m 或 GPS 结果足够好就提前结束；否则继续等 GPS
                if (location.hasAccuracy() && location.getAccuracy() <= 100f) done.countDown();
            }
            @Override public void onStatusChanged(String provider, int status, Bundle extras) { }
            @Override public void onProviderEnabled(String provider) { }
            @Override public void onProviderDisabled(String provider) { }
        };
        List<String> providers = new ArrayList<>();
        try {
            if (lm.isProviderEnabled(LocationManager.GPS_PROVIDER)) providers.add(LocationManager.GPS_PROVIDER);
            if (lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) providers.add(LocationManager.NETWORK_PROVIDER);
        } catch (Throwable ignored) { }
        if (providers.isEmpty()) return null;
        try {
            for (String p : providers) {
                try {
                    lm.requestLocationUpdates(p, 0L, 0f, listener, Looper.getMainLooper());
                } catch (Throwable ignored) { }
            }
            done.await(15, TimeUnit.SECONDS);
        } catch (Throwable ignored) {
        } finally {
            try { lm.removeUpdates(listener); } catch (Throwable ignored) { }
        }
        synchronized (best) { return best[0]; }
    }

    private static void fillAddress(Context c, JsonObject o, double lat, double lon) {
        try {
            Geocoder g = new Geocoder(c, Locale.getDefault());
            List<Address> list = g.getFromLocation(lat, lon, 1);
            if (list != null && !list.isEmpty()) {
                Address a = list.get(0);
                StringBuilder sb = new StringBuilder();
                for (int i = 0; i <= a.getMaxAddressLineIndex(); i++) {
                    String line = a.getAddressLine(i);
                    if (line != null && !line.trim().isEmpty()) {
                        if (sb.length() > 0) sb.append(' ');
                        sb.append(line.trim());
                    }
                }
                if (sb.length() == 0) {
                    if (a.getLocality() != null) sb.append(a.getLocality());
                    if (a.getSubLocality() != null) sb.append(a.getSubLocality());
                    if (a.getThoroughfare() != null) sb.append(a.getThoroughfare());
                }
                if (sb.length() > 0) o.addProperty("address", sb.toString());
                if (a.getLocality() != null) o.addProperty("city", a.getLocality());
                if (a.getSubLocality() != null) o.addProperty("district", a.getSubLocality());
            }
        } catch (Throwable ignored) { }
    }

    private static void saveCache(Context c, JsonObject o) {
        try {
            SharedPreferences sp = c.getSharedPreferences(CACHE, Context.MODE_PRIVATE);
            sp.edit()
                    .putString("json", o.toString())
                    .putLong("saved_at", System.currentTimeMillis())
                    .apply();
        } catch (Throwable ignored) { }
    }

    private static JsonObject loadCache(Context c) {
        try {
            SharedPreferences sp = c.getSharedPreferences(CACHE, Context.MODE_PRIVATE);
            long at = sp.getLong("saved_at", 0);
            if (at <= 0 || System.currentTimeMillis() - at > CACHE_MAX_MS) return null;
            String s = sp.getString("json", "");
            if (s == null || s.trim().isEmpty()) return null;
            JsonObject o = JsonParser.parseString(s).getAsJsonObject();
            o.addProperty("stale", true);
            o.addProperty("source", "cache");
            o.addProperty("cache_age_ms", System.currentTimeMillis() - at);
            return o;
        } catch (Throwable ignored) { return null; }
    }

    /** IP 粗定位：不依赖 GPS，精度约城市级；结果明确标记 source=ip。 */
    private static JsonObject ipLocate(Context c) {
        JsonObject o = getJson("http://ip-api.com/json/?lang=zh-CN&fields=status,message,country,regionName,city,lat,lon,isp,query");
        if (o != null && "success".equalsIgnoreCase(opt(o, "status"))) {
            JsonObject r = new JsonObject();
            r.addProperty("latitude", o.get("lat").getAsDouble());
            r.addProperty("longitude", o.get("lon").getAsDouble());
            r.addProperty("accuracy_m", 5000);
            r.addProperty("provider", "ip");
            r.addProperty("source", "ip");
            r.addProperty("stale", true);
            StringBuilder addr = new StringBuilder();
            for (String k : new String[]{"country", "regionName", "city"}) {
                String v = opt(o, k);
                if (!v.isEmpty()) { if (addr.length() > 0) addr.append(' '); addr.append(v); }
            }
            r.addProperty("address", addr.toString());
            String city = opt(o, "city");
            if (!city.isEmpty()) r.addProperty("city", city);
            return r;
        }
        JsonObject p = getJson("https://ipapi.co/json/");
        if (p != null && !p.has("error")) {
            try {
                JsonObject r = new JsonObject();
                r.addProperty("latitude", p.get("latitude").getAsDouble());
                r.addProperty("longitude", p.get("longitude").getAsDouble());
                r.addProperty("accuracy_m", 5000);
                r.addProperty("provider", "ip");
                r.addProperty("source", "ip");
                r.addProperty("stale", true);
                StringBuilder addr = new StringBuilder();
                for (String k : new String[]{"country_name", "region", "city"}) {
                    String v = opt(p, k);
                    if (!v.isEmpty()) { if (addr.length() > 0) addr.append(' '); addr.append(v); }
                }
                r.addProperty("address", addr.toString());
                String city = opt(p, "city");
                if (!city.isEmpty()) r.addProperty("city", city);
                return r;
            } catch (Throwable ignored) { }
        }
        return null;
    }

    private static JsonObject getJson(String url) {
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(url).openConnection();
            c.setConnectTimeout(4000);
            c.setReadTimeout(4000);
            c.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 10)");
            c.setRequestProperty("Accept", "application/json");
            if (c.getResponseCode() / 100 != 2) return null;
            StringBuilder sb = new StringBuilder();
            try (BufferedReader br = new BufferedReader(new InputStreamReader(c.getInputStream(), "UTF-8"))) {
                String line;
                while ((line = br.readLine()) != null) sb.append(line);
            }
            return JsonParser.parseString(sb.toString()).getAsJsonObject();
        } catch (Throwable ignored) {
            return null;
        } finally {
            if (c != null) c.disconnect();
        }
    }

    private static String opt(JsonObject o, String k) {
        try {
            return o != null && o.has(k) && !o.get(k).isJsonNull() ? o.get(k).getAsString() : "";
        } catch (Throwable ignored) { return ""; }
    }
}
