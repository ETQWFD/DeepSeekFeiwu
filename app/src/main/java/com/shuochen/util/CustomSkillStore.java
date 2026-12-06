package com.shuochen.util;

import android.content.Context;
import android.content.SharedPreferences;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.util.ArrayList;
import java.util.List;

/**
 * 用户自己导入的技能（本地文件 / GitHub 路径 / 技能市场）。
 * 与 PlazaStore 的远程技能分开存，启用状态仍统一由 PlazaStore 管理，
 * 因此系统提示词拼装、开关逻辑完全复用，不会出现两套状态。
 */
public final class CustomSkillStore {
    private static final String PREFS = "custom_skills";
    private static final String KEY = "items";

    private CustomSkillStore() {}

    private static SharedPreferences sp(Context c) {
        return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public static List<PlazaStore.Item> list(Context c) {
        List<PlazaStore.Item> out = new ArrayList<>();
        String json = sp(c).getString(KEY, "");
        if (json == null || json.isEmpty()) return out;
        try {
            JsonArray arr = JsonParser.parseString(json).getAsJsonArray();
            for (JsonElement e : arr) {
                if (!e.isJsonObject()) continue;
                JsonObject o = e.getAsJsonObject();
                PlazaStore.Item it = new PlazaStore.Item();
                it.id = str(o, "id");
                it.name = str(o, "name");
                it.desc = str(o, "desc");
                it.author = str(o, "author");
                it.icon = str(o, "icon");
                it.version = str(o, "version");
                it.prompt = str(o, "prompt");
                if (!it.id.isEmpty() && !it.name.isEmpty()) out.add(it);
            }
        } catch (Throwable ignored) {}
        return out;
    }

    public static boolean add(Context c, PlazaStore.Item it) {
        if (it == null || it.id == null || it.id.isEmpty() || it.name == null || it.name.isEmpty()) {
            return false;
        }
        List<PlazaStore.Item> all = list(c);
        for (int i = 0; i < all.size(); i++) {
            if (all.get(i).id.equals(it.id)) {
                all.set(i, it);
                save(c, all);
                return true;
            }
        }
        all.add(it);
        save(c, all);
        return true;
    }

    public static void remove(Context c, String id) {
        List<PlazaStore.Item> all = list(c);
        for (int i = all.size() - 1; i >= 0; i--) {
            if (all.get(i).id.equals(id)) all.remove(i);
        }
        save(c, all);
    }

    public static boolean isCustom(String id) {
        return id != null && id.startsWith("custom_");
    }

    private static void save(Context c, List<PlazaStore.Item> all) {
        JsonArray arr = new JsonArray();
        for (PlazaStore.Item it : all) {
            JsonObject o = new JsonObject();
            o.addProperty("id", it.id);
            o.addProperty("name", it.name);
            o.addProperty("desc", it.desc);
            o.addProperty("author", it.author);
            o.addProperty("icon", it.icon);
            o.addProperty("version", it.version);
            o.addProperty("prompt", it.prompt);
            arr.add(o);
        }
        sp(c).edit().putString(KEY, arr.toString()).apply();
    }

    private static String str(JsonObject o, String k) {
        try {
            return o.has(k) && !o.get(k).isJsonNull() ? o.get(k).getAsString() : "";
        } catch (Throwable e) {
            return "";
        }
    }
}
