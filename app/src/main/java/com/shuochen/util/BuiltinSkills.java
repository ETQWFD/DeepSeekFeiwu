package com.shuochen.util;

import android.content.Context;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/** 随安装包内置的技能目录：即使云端仓库不可达，技能广场也能完整显示。 */
public final class BuiltinSkills {

    private BuiltinSkills() {}

    public static List<PlazaStore.Item> list(Context c) {
        List<PlazaStore.Item> out = new ArrayList<>();
        if (c == null) return out;
        try (InputStream in = c.getAssets().open("builtin_skills.json")) {
            byte[] buf = new byte[in.available()];
            int off = 0, n;
            while ((n = in.read(buf, off, buf.length - off)) > 0) off += n;
            JsonObject root = JsonParser.parseString(new String(buf, 0, off, StandardCharsets.UTF_8)).getAsJsonObject();
            JsonArray arr = root.has("skills") ? root.getAsJsonArray("skills") : new JsonArray();
            for (JsonElement e : arr) {
                if (!e.isJsonObject()) continue;
                JsonObject o = e.getAsJsonObject();
                PlazaStore.Item it = new PlazaStore.Item();
                it.id = str(o, "id");
                it.name = localized(o, "name", c);
                it.desc = localized(o, "desc", c);
                it.author = str(o, "author");
                it.icon = str(o, "icon");
                it.version = str(o, "version");
                it.prompt = str(o, "prompt");
                if (!it.id.isEmpty() && !it.name.isEmpty() && !it.prompt.isEmpty()) out.add(it);
            }
        } catch (Throwable ignored) {}
        return out;
    }

    /** 按当前应用语言选取内置技能名称/简介，缺翻译时回退中文 */
    public static String localized(JsonObject o, String base, Context c) {
        String lang = LocaleUtil.get(c);
        String key = base;
        if (LocaleUtil.EN.equals(lang)) key = base + "_en";
        else if (LocaleUtil.JA.equals(lang)) key = base + "_ja";
        else if (LocaleUtil.ZH_TW.equals(lang)) key = base + "_tw";
        String v = str(o, key);
        return v.isEmpty() ? str(o, base) : v;
    }

    private static String str(JsonObject o, String k) {
        try {
            return o.has(k) && !o.get(k).isJsonNull() ? o.get(k).getAsString() : "";
        } catch (Throwable e) {
            return "";
        }
    }
}
