package com.shuochen.util;

import android.content.Context;
import android.content.SharedPreferences;

import com.shuochen.BuildConfig;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

/**
 * 全局配置：不再依赖服务端，只保存用户自填的接口信息（OpenAI 兼容）。
 */
public final class Config {
    public static final String BASE = "";   // 兼容字段：不再使用

    private Config() {}

    private static SharedPreferences sp(Context c) {
        return c.getSharedPreferences("shuochen", Context.MODE_PRIVATE);
    }

    // ---- 用户自填：AI 接口 ----
    public static String getApiBase(Context c) {
        String v = sp(c).getString("api_base", "").trim();
        if (!v.isEmpty()) return v;
        String builtIn = BuildConfig.BUILTIN_AI_BASE;
        return builtIn == null || builtIn.trim().isEmpty()
                ? "https://open.bigmodel.cn/api/paas/v4" : builtIn.trim();
    }

    public static void setApiBase(Context c, String v) {
        sp(c).edit().putString("api_base", v == null ? "" : v.trim()).apply();
    }

    public static String getApiKey(Context c) {
        String v = sp(c).getString("api_key", "").trim();
        if (!v.isEmpty()) return v;
        String builtIn = BuildConfig.BUILTIN_AI_KEY;
        return builtIn == null ? "" : builtIn.trim();
    }

    public static void setApiKey(Context c, String v) {
        sp(c).edit().putString("api_key", v == null ? "" : v.trim()).apply();
    }

    public static String getModel(Context c) {
        String v = sp(c).getString("model", "").trim();
        if (!v.isEmpty()) return v;
        String builtIn = BuildConfig.BUILTIN_AI_MODEL;
        return builtIn == null || builtIn.trim().isEmpty() ? "glm-4.5" : builtIn.trim();
    }

    /** 是否已配置模型（未配置过返回 false，用于决定是否显示品牌图标还是默认图标） */
    public static boolean isModelConfigured(Context c) {
        if (!sp(c).getString("model", "").trim().isEmpty()) return true;
        // 内置 AI 已注入时直接视为已配置，避免输入框显示“选择模型”而实际已经能聊。
        return BuildConfig.BUILTIN_AI_KEY != null && !BuildConfig.BUILTIN_AI_KEY.trim().isEmpty();
    }

    public static void setModel(Context c, String v) {
        sp(c).edit().putString("model", v == null ? "" : v.trim()).apply();
    }

    // ---- 推理模型列表：每个模型独立保存接口地址与密钥 ----

    /** 单个推理模型配置：名称 + 接口地址 + API Key + 该模型自己的高级参数 */
    public static final class ModelCfg {
        public String name;
        public String base;
        public String key;

        // 高级参数：每个模型独立一套，不再全局共用
        public boolean advOn;
        public String temp = "";
        public String topP = "";
        public String maxTokens = "";
        public String extra = "";

        public ModelCfg(String name, String base, String key) {
            this.name = name == null ? "" : name.trim();
            this.base = base == null ? "" : base.trim();
            this.key = key == null ? "" : key.trim();
        }

        public ModelCfg copy() {
            ModelCfg m = new ModelCfg(name, base, key);
            m.advOn = advOn;
            m.temp = temp;
            m.topP = topP;
            m.maxTokens = maxTokens;
            m.extra = extra;
            return m;
        }

        static ModelCfg fromJson(org.json.JSONObject o) {
            ModelCfg m = new ModelCfg(o.optString("name", ""), o.optString("base", ""), o.optString("key", ""));
            m.advOn = o.optBoolean("adv_on", false);
            m.temp = o.optString("temperature", "").trim();
            m.topP = o.optString("top_p", "").trim();
            m.maxTokens = o.optString("max_tokens", "").trim();
            m.extra = o.optString("extra", "").trim();
            return m;
        }

        org.json.JSONObject toJson() throws org.json.JSONException {
            org.json.JSONObject o = new org.json.JSONObject();
            o.put("name", name);
            o.put("base", base);
            o.put("key", key);
            o.put("adv_on", advOn);
            o.put("temperature", temp == null ? "" : temp);
            o.put("top_p", topP == null ? "" : topP);
            o.put("max_tokens", maxTokens == null ? "" : maxTokens);
            o.put("extra", extra == null ? "" : extra);
            return o;
        }
    }

    private static final String KEY_MODELS = "models";
    private static final String KEY_MODELS_JSON = "models_json";
    /** 列表上限，避免主界面下拉无限长 */
    public static final int MAX_MODELS = 20;

    /** 读取完整模型配置列表（含各自的接口地址与密钥）；旧版本只存模型名时自动迁移 */
    public static java.util.List<ModelCfg> getModelList(Context c) {
        java.util.List<ModelCfg> out = new java.util.ArrayList<>();
        String raw = sp(c).getString(KEY_MODELS_JSON, "");
        if (!raw.isEmpty()) {
            try {
                org.json.JSONArray arr = new org.json.JSONArray(raw);
                for (int i = 0; i < arr.length() && out.size() < MAX_MODELS; i++) {
                    org.json.JSONObject o = arr.optJSONObject(i);
                    if (o == null) continue;
                    String n = o.optString("name", "").trim();
                    if (n.isEmpty() || hasName(out, n)) continue;
                    out.add(ModelCfg.fromJson(o));
                }
            } catch (Exception ignored) {
            }
        }
        if (out.isEmpty()) {
            for (String s : sp(c).getString(KEY_MODELS, "").split("[\\n,，;；]")) {
                String v = s.trim();
                if (v.isEmpty() || hasName(out, v)) continue;
                out.add(new ModelCfg(v, "", ""));
                if (out.size() >= MAX_MODELS) break;
            }
        }
        if (out.isEmpty()) {
            String cur = sp(c).getString("model", "").trim();
            if (!cur.isEmpty()) out.add(new ModelCfg(cur, "", ""));
        }
        return out;
    }

    /** 写入完整模型配置列表，并把当前生效模型校正到列表内（原选中项不在列表里则取第一个） */
    public static void setModelList(Context c, java.util.List<ModelCfg> list) {
        java.util.List<ModelCfg> clean = new java.util.ArrayList<>();
        if (list != null) {
            for (ModelCfg m : list) {
                if (m == null || m.name == null || m.name.trim().isEmpty()) continue;
                String n = m.name.trim();
                if (hasName(clean, n)) continue;
                clean.add(m.copy());
                if (clean.size() >= MAX_MODELS) break;
            }
        }
        org.json.JSONArray arr = new org.json.JSONArray();
        StringBuilder names = new StringBuilder();
        for (ModelCfg m : clean) {
            try {
                arr.put(m.toJson());
            } catch (Exception ignored) {
            }
            if (names.length() > 0) names.append('\n');
            names.append(m.name);
        }
        String cur = sp(c).getString("model", "").trim();
        String next = clean.isEmpty() ? "" : (hasName(clean, cur) ? cur : clean.get(0).name);
        sp(c).edit()
                .putString(KEY_MODELS_JSON, arr.toString())
                .putString(KEY_MODELS, names.toString())
                .putString("model", next)
                .apply();
    }

    private static boolean hasName(java.util.List<ModelCfg> list, String name) {
        if (name == null || name.isEmpty()) return false;
        for (ModelCfg m : list) if (m.name.equals(name)) return true;
        return false;
    }

    /** 模型名列表（主界面下拉用） */
    public static java.util.List<String> getModels(Context c) {
        java.util.List<String> out = new java.util.ArrayList<>();
        for (ModelCfg m : getModelList(c)) out.add(m.name);
        return out;
    }

    /** 兼容旧调用：只写模型名，已存在的同名项保留原接口与密钥 */
    public static void setModels(Context c, java.util.List<String> list) {
        java.util.List<ModelCfg> old = getModelList(c);
        java.util.List<ModelCfg> next = new java.util.ArrayList<>();
        if (list != null) {
            for (String s : list) {
                if (s == null || s.trim().isEmpty()) continue;
                String n = s.trim();
                if (hasName(next, n)) continue;
                ModelCfg hit = null;
                for (ModelCfg e : old) if (e.name.equals(n)) { hit = e; break; }
                next.add(hit != null ? hit.copy() : new ModelCfg(n, "", ""));
                if (next.size() >= MAX_MODELS) break;
            }
        }
        setModelList(c, next);
    }

    /** 当前生效模型的接口地址：优先该模型自己的配置，未填时回退全局 api_base */
    public static String getActiveBase(Context c) {
        String cur = getModel(c);
        for (ModelCfg m : getModelList(c)) {
            if (m.name.equals(cur) && !m.base.isEmpty()) return m.base;
        }
        return getApiBase(c);
    }

    /** 当前生效模型的 API Key：优先该模型自己的配置，未填时回退全局 api_key */
    public static String getActiveKey(Context c) {
        String cur = getModel(c);
        for (ModelCfg m : getModelList(c)) {
            if (m.name.equals(cur) && !m.key.isEmpty()) return m.key;
        }
        return getApiKey(c);
    }

    /** 该对话模型的最大上下文窗口（tokens）。优先级：用户手动填写 > API 探测缓存 > 模型名识别。 */
    public static int getContextSize(Context c) {
        int m = getContextManual(c);
        if (m > 0) return m;
        int d = getContextDetected(c);
        if (d > 0) return d;
        return contextSizeOf(getModel(c));
    }

    /** 用户手动填写的上下文窗口；0 表示未填写 */
    public static int getContextManual(Context c) {
        return sp(c).getInt("ctx_manual", 0);
    }

    public static void setContextManual(Context c, int v) {
        sp(c).edit().putInt("ctx_manual", v).apply();
    }

    /** API 探测缓存的上下文窗口；0 表示未探测到 */
    public static int getContextDetected(Context c) {
        return sp(c).getInt("ctx_detected", 0);
    }

    public static void setContextDetected(Context c, int v) {
        sp(c).edit().putInt("ctx_detected", v).apply();
    }

    /** 按模型名返回上下文窗口 tokens；不区分大小写，命中子串即可。 */
    public static int contextSizeOf(String model) {
        if (model == null) return 128000;
        String m = model.toLowerCase();
        if (m.contains("glm-4.5") || m.contains("glm-4.6") || m.contains("glm-5")) return 128000;
        if (m.contains("glm-4")) return 128000;
        if (m.contains("qwen") && (m.contains("max") || m.contains("plus") || m.contains("turbo"))) return 65536;
        if (m.contains("qwen")) return 131072;
        if (m.contains("deepseek") && m.contains("r1")) return 65536;
        if (m.contains("deepseek")) return 65536;
        if (m.contains("kimi") || m.contains("moonshot")) return 128000;
        if (m.contains("gpt-4") || m.contains("gpt-4o") || m.contains("gpt-4.1")) return 128000;
        if (m.contains("gpt-3.5")) return 16385;
        if (m.contains("o1") || m.contains("o3") || m.contains("o4")) return 200000;
        if (m.contains("claude")) return 200000;
        if (m.contains("llama3") || m.contains("llama-3")) return 8192;
        return 128000;
    }

    public static boolean isConfigured(Context c) {
        if (!getApiKey(c).isEmpty()) return true;
        for (ModelCfg m : getModelList(c)) {
            if (!m.key.isEmpty()) return true;
        }
        return false;
    }

    /** 配置页"跳过"标记：允许未配置接口时直接进入主界面（发消息会得到 API 报错提示） */
    public static boolean isSkipped(Context c) {
        return sp(c).getBoolean("skipped", false);
    }

    public static void setSkipped(Context c, boolean v) {
        sp(c).edit().putBoolean("skipped", v).apply();
    }

    // ---- 用户自填：图片生成接口（可选，默认沿用主接口） ----
    public static String getImageBase(Context c) {
        String v = sp(c).getString("image_base", "").trim();
        return v.isEmpty() ? getActiveBase(c) : v;
    }

    public static void setImageBase(Context c, String v) {
        sp(c).edit().putString("image_base", v == null ? "" : v.trim()).apply();
    }

    // ---- 高德开放平台 Web 服务 Key（可选，用于国内 POI；免费申请） ----
    public static String getAmapKey(Context c) {
        return sp(c).getString("amap_key", "").trim();
    }
    public static void setAmapKey(Context c, String v) {
        sp(c).edit().putString("amap_key", v == null ? "" : v.trim()).apply();
    }

    // ---- 默认城市：定位失败/IP 偏城市时，附近美食按这个城市中心查 ----
    public static String getDefaultCity(Context c) {
        return sp(c).getString("default_city", "").trim();
    }
    public static void setDefaultCity(Context c, String v) {
        sp(c).edit().putString("default_city", v == null ? "" : v.trim()).apply();
    }

    /** 用户显式填写的生图地址（不回落主接口，设置页回显用） */
    public static String getImageBaseRaw(Context c) {
        return sp(c).getString("image_base", "").trim();
    }

    public static String getImageKeyRaw(Context c) {
        return sp(c).getString("image_key", "").trim();
    }

    public static String getImageModelRaw(Context c) {
        return sp(c).getString("image_model", "").trim();
    }

    public static String getImageKey(Context c) {
        String v = sp(c).getString("image_key", "").trim();
        if (!v.isEmpty()) return v;
        // 图片接口如果用的是自定义 Base（常见于把 token 直接写在 URL 里的中转站），
        // 不要再把聊天 Key 偷偷发过去；只有和聊天 Base 相同才沿用聊天 Key。
        String rawBase = getImageBaseRaw(c);
        if (rawBase.isEmpty() || rawBase.equals(getActiveBase(c))) return getActiveKey(c);
        return "";
    }

    public static void setImageKey(Context c, String v) {
        sp(c).edit().putString("image_key", v == null ? "" : v.trim()).apply();
    }

    public static String getImageModel(Context c) {
        String v = sp(c).getString("image_model", "").trim();
        return v.isEmpty() ? "flux" : v;
    }

    public static void setImageModel(Context c, String v) {
        sp(c).edit().putString("image_model", v == null ? "" : v.trim()).apply();
    }

    /** 进度卡上显示的模型名：用户可改成自己的品牌名，默认“deepseek_废物 画图” */
    public static String getImageDisplayNameRaw(Context c) {
        return sp(c).getString("image_display_name", "").trim();
    }

    public static void setImageDisplayName(Context c, String v) {
        sp(c).edit().putString("image_display_name", v == null ? "" : v.trim()).apply();
    }

    public static String getImageDisplayName(Context c) {
        String v = getImageDisplayNameRaw(c);
        if (!v.isEmpty()) return v;
        // 进度卡默认只显示本 App 自己的品牌名；用户可在设置里改成任意名字
        return "deepseek_废物 画图";
    }

    // ---- 用户自填：视频生成接口（可选；未配置走内置免费兜底） ----
    public static String getVideoApiUrl(Context c) {
        return sp(c).getString("video_api_url", "").trim();
    }
    public static void setVideoApiUrl(Context c, String v) {
        sp(c).edit().putString("video_api_url", v == null ? "" : v.trim()).apply();
    }
    public static String getVideoApiKey(Context c) {
        return sp(c).getString("video_api_key", "").trim();
    }
    public static void setVideoApiKey(Context c, String v) {
        sp(c).edit().putString("video_api_key", v == null ? "" : v.trim()).apply();
    }
    public static String getVideoApiModel(Context c) {
        String v = sp(c).getString("video_api_model", "").trim();
        return v.isEmpty() ? "video-1" : v;
    }
    public static String getVideoApiModelRaw(Context c) {
        return sp(c).getString("video_api_model", "").trim();
    }
    public static void setVideoApiModel(Context c, String v) {
        sp(c).edit().putString("video_api_model", v == null ? "" : v.trim()).apply();
    }
    public static boolean hasVideoApi(Context c) {
        return !getVideoApiUrl(c).isEmpty();
    }

    /** 用户明确配置了接口后又关掉生图开关，才算禁用；未配置时默认可用免密钥真实生图 */
    public static boolean isImageBlocked(Context c) {
        return !isImageEnabled(c);
    }

    // ---- 本地工作区目录（工具读写文件的根） ----
    // 统一指向 /storage/emulated/0/deepseek_feiwu_v1/Workspace，AI 创建/修改的文件都落在公共目录，用户可直接查看
    public static java.io.File workspaceDir(Context c) {
        java.io.File ws = com.shuochen.util.StoragePaths.workspaceRoot();
        if (!ws.exists()) ws.mkdirs();
        return ws;
    }

    public static String getEmail(Context c) {
        String v = sp(c).getString("email", "").trim();
        return v.isEmpty() ? getModel(c) : v;
    }

    public static void setEmail(Context c, String email) {
        sp(c).edit().putString("email", email == null ? "" : email).apply();
    }

    public static void clear(Context c) {
        sp(c).edit().clear().apply();
    }

    public static boolean isLoggedIn(Context c) {
        return true;   // 无需登录
    }

    /** 用户头像：空 = 默认；file:路径 = 本地图片；http(s):// = 图片 URL（仅本地存储） */
    public static String getAvatar(Context c) {
        return sp(c).getString("user_avatar", "");
    }

    public static void setAvatar(Context c, String val) {
        sp(c).edit().putString("user_avatar", val == null ? "" : val).apply();
    }

    // ==================== 模型卡片开关 ====================

    /** 视觉模型是否启用（默认关闭） */
    public static boolean isVisionEnabled(Context c) {
        return sp(c).getBoolean("vision_enabled", false);
    }

    public static void setVisionEnabled(Context c, boolean v) {
        sp(c).edit().putBoolean("vision_enabled", v).apply();
    }

    /** 生图模型是否启用（默认关闭） */
    public static boolean isImageEnabled(Context c) {
        // 默认开启：未配置接口时也能用免密钥真实 Flux 生图；用户手动关掉才禁止
        return sp(c).getBoolean("image_enabled", true);
    }

    public static void setImageEnabled(Context c, boolean v) {
        sp(c).edit().putBoolean("image_enabled", v).apply();
    }

    // ==================== 记忆库 / 知识库 / 远程控制 ====================

    /** 自动记忆：每次对话结束后由 AI 抽取值得长期记住的事实（默认开启） */
    public static boolean isAutoMemoryEnabled(Context c) {
        return sp(c).getBoolean("auto_memory_enabled", true);
    }
    public static void setAutoMemoryEnabled(Context c, boolean v) {
        sp(c).edit().putBoolean("auto_memory_enabled", v).apply();
    }

    /** 记忆注入：每轮对话把记忆库内容带入 system prompt（默认开启） */
    public static boolean isMemoryInjectEnabled(Context c) {
        return sp(c).getBoolean("memory_inject_enabled", true);
    }
    public static void setMemoryInjectEnabled(Context c, boolean v) {
        sp(c).edit().putBoolean("memory_inject_enabled", v).apply();
    }

    /** 知识库注入：把检索到的知识条目带入 system prompt（默认开启） */
    public static boolean isKnowledgeEnabled(Context c) {
        return sp(c).getBoolean("knowledge_enabled", true);
    }
    public static void setKnowledgeEnabled(Context c, boolean v) {
        sp(c).edit().putBoolean("knowledge_enabled", v).apply();
    }

    // ==================== 视觉模型配置（可选，默认复用主接口） ====================

    public static String getVisionBase(Context c) {
        String v = sp(c).getString("vision_base", "").trim();
        return v.isEmpty() ? getActiveBase(c) : v;
    }

    public static void setVisionBase(Context c, String v) {
        sp(c).edit().putString("vision_base", v == null ? "" : v.trim()).apply();
    }

    public static String getVisionKey(Context c) {
        String v = sp(c).getString("vision_key", "").trim();
        return v.isEmpty() ? getActiveKey(c) : v;
    }

    public static void setVisionKey(Context c, String v) {
        sp(c).edit().putString("vision_key", v == null ? "" : v.trim()).apply();
    }

    public static String getVisionModel(Context c) {
        String v = sp(c).getString("vision_model", "").trim();
        return v.isEmpty() ? "glm-4v-flash" : v;
    }

    public static void setVisionModel(Context c, String v) {
        sp(c).edit().putString("vision_model", v == null ? "" : v.trim()).apply();
    }

    // ==================== 高级设置（scope: reason / vision / image） ====================

    private static String advKey(String scope, String k) {
        return scope + "_adv_" + k;
    }

    /** 是否勾选了高级设置（勾选后允许自定义请求参数） */
    public static boolean isAdvancedOn(Context c, String scope) {
        return sp(c).getBoolean(advKey(scope, "on"), false);
    }

    public static void setAdvancedOn(Context c, String scope, boolean v) {
        sp(c).edit().putBoolean(advKey(scope, "on"), v).apply();
    }

    /** 取高级参数原值（未填为空串）；p 取 temperature / top_p / max_tokens / extra */
    public static String getAdvParam(Context c, String scope, String p) {
        return sp(c).getString(advKey(scope, p), "").trim();
    }

    public static void setAdvParam(Context c, String scope, String p, String v) {
        sp(c).edit().putString(advKey(scope, p), v == null ? "" : v.trim()).apply();
    }

    /**
     * 把某模型的高级参数合并进请求 body（已勾选才生效）：
     * temperature / top_p / max_tokens + 附加 JSON（可覆盖同名键）。
     * scope 为 image 时只合并附加 JSON（生图接口无温控等参数，避免被严格网关拒绝）。
     */
    public static void applyAdvanced(Context c, JsonObject body, String scope) {
        if (!isAdvancedOn(c, scope)) return;
        mergeAdvanced(body, getAdvParam(c, scope, "extra"), getAdvParam(c, scope, "temperature"),
                getAdvParam(c, scope, "top_p"), getAdvParam(c, scope, "max_tokens"), "image".equals(scope));
    }

    /** 按模型名取配置项，未找到返回 null */
    public static ModelCfg findModel(Context c, String name) {
        if (name == null || name.trim().isEmpty()) return null;
        String n = name.trim();
        for (ModelCfg m : getModelList(c)) {
            if (m.name.equals(n)) return m;
        }
        return null;
    }

    /** 单个模型自己的高级参数：只有该模型勾选了高级设置才注入 */
    public static void applyModelAdvanced(Context c, JsonObject body, String modelName) {
        ModelCfg m = findModel(c, modelName);
        if (m == null || !m.advOn) return;
        mergeAdvanced(body, m.extra, m.temp, m.topP, m.maxTokens, false);
    }

    private static void mergeAdvanced(JsonObject body, String ext, String temp, String top, String maxTokens,
                                      boolean skipSampling) {
        try {
            if (ext != null && !ext.isEmpty()) {
                JsonObject o = JsonParser.parseString(ext).getAsJsonObject();
                for (java.util.Map.Entry<String, JsonElement> e : o.entrySet()) {
                    body.add(e.getKey(), e.getValue());
                }
            }
            if (skipSampling) return;
            if (temp != null && !temp.isEmpty()) body.addProperty("temperature", Double.parseDouble(temp));
            if (top != null && !top.isEmpty()) body.addProperty("top_p", Double.parseDouble(top));
            if (maxTokens != null && !maxTokens.isEmpty()) body.addProperty("max_tokens", (int) Double.parseDouble(maxTokens));
        } catch (Exception ignored) {
        }
    }

    // ==================== 个性化：AI 提示（system prompt） ====================

    public static String getSystemPrompt(Context c) {
        // 个性化入口已移除，开发者身份固定写在 LocalEngine.DEVELOPER_IDENTITY。
        // 这里始终返回空，避免旧版本残留的自定义提示词覆盖身份。
        return "";
    }

    public static void setSystemPrompt(Context c, String v) {
        sp(c).edit().putString("system_prompt", v == null ? "" : v.trim()).apply();
    }

    // ==================== 主题模式（system / light / dark） ====================

    public static String getThemeMode(Context c) {
        return sp(c).getString("theme_mode", "system");
    }

    public static void setThemeMode(Context c, String v) {
        String mode = "system";
        if ("light".equals(v) || "dark".equals(v)) mode = v;
        sp(c).edit().putString("theme_mode", mode).apply();
    }

    // ==================== 应用语言（zh-CN / zh-TW / en / ja） ====================

    public static String getLanguage(Context c) {
        return sp(c).getString("language", "zh-CN");
    }

    public static void setLanguage(Context c, String v) {
        String lang = "zh-CN";
        if ("zh-TW".equals(v) || "en".equals(v) || "ja".equals(v)) lang = v;
        sp(c).edit().putString("language", lang).apply();
    }

    // ==================== 语音播报 ====================

    /** 是否启用语音播报（AI 完整回复后朗读，默认关闭） */
    public static boolean isVoiceEnabled(Context c) {
        return sp(c).getBoolean("voice_enabled", false);
    }

    public static void setVoiceEnabled(Context c, boolean v) {
        sp(c).edit().putBoolean("voice_enabled", v).apply();
    }

    /** 播报方式：system=系统自带 TTS / model=模型语音合成 */
    public static String getVoiceMode(Context c) {
        return sp(c).getString("voice_mode", "system");
    }

    public static void setVoiceMode(Context c, String v) {
        String mode = "system";
        if ("model".equals(v)) mode = v;
        sp(c).edit().putString("voice_mode", mode).apply();
    }

    /** 模型语音合成接口地址：空则自动按主接口推导（{base}/audio/speech） */
    public static String getVoiceTtsBase(Context c) {
        return sp(c).getString("voice_tts_base", "").trim();
    }

    public static void setVoiceTtsBase(Context c, String v) {
        sp(c).edit().putString("voice_tts_base", v == null ? "" : v.trim()).apply();
    }

    /** 模型语音合成模型名（OpenAI 兼容 /audio/speech） */
    public static String getVoiceModel(Context c) {
        String v = sp(c).getString("voice_model", "").trim();
        return v.isEmpty() ? "tts-1" : v;
    }

    public static void setVoiceModel(Context c, String v) {
        sp(c).edit().putString("voice_model", v == null ? "" : v.trim()).apply();
    }

    /** 模型语音合成音色（OpenAI 兼容 voice 参数，默认 alloy） */
    public static String getVoiceSpeaker(Context c) {
        String v = sp(c).getString("voice_speaker", "").trim();
        return v.isEmpty() ? "alloy" : v;
    }

    public static void setVoiceSpeaker(Context c, String v) {
        sp(c).edit().putString("voice_speaker", v == null ? "" : v.trim()).apply();
    }

    /** 朗读语速倍率（0.5~2.0，默认 1.05：略快、接近主流 AI 助手节奏） */
    public static float getVoiceRate(Context c) {
        try { return sp(c).getFloat("voice_rate", 1.05f); }
        catch (Throwable ignored) { return 1.05f; }
    }

    public static void setVoiceRate(Context c, float v) {
        float rate = v;
        if (rate < 0.5f) rate = 0.5f;
        if (rate > 2.0f) rate = 2.0f;
        sp(c).edit().putFloat("voice_rate", rate).apply();
    }

    /** 基础音调（0.6~1.4，默认 1.0） */
    public static float getVoicePitch(Context c) {
        try {
            float v = sp(c).getFloat("voice_pitch", 1.0f);
            return Math.max(0.6f, Math.min(1.4f, v));
        } catch (Throwable ignored) { return 1.0f; }
    }

    public static void setVoicePitch(Context c, float v) {
        sp(c).edit().putFloat("voice_pitch", Math.max(0.6f, Math.min(1.4f, v))).apply();
    }

    /** 沙哑程度 0~100：系统 TTS 通过降低音调 + 轻微放慢模拟，模型 TTS 同步附带参数。 */
    public static int getVoiceHoarse(Context c) {
        try { return Math.max(0, Math.min(100, sp(c).getInt("voice_hoarse", 0))); }
        catch (Throwable ignored) { return 0; }
    }

    public static void setVoiceHoarse(Context c, int v) {
        sp(c).edit().putInt("voice_hoarse", Math.max(0, Math.min(100, v))).apply();
    }
    public static String getVoiceSamplePath(Context c) {
        return sp(c).getString("voice_sample_path", "");
    }
    public static void setVoiceSamplePath(Context c, String v) {
        sp(c).edit().putString("voice_sample_path", v == null ? "" : v).apply();
    }
    public static String getVoiceSampleName(Context c) {
        return sp(c).getString("voice_sample_name", "");
    }
    public static void setVoiceSampleName(Context c, String v) {
        sp(c).edit().putString("voice_sample_name", v == null ? "" : v).apply();
    }

    // ==================== 通知设置 ====================

    /** 任务进行时是否通知（默认关闭，不打扰） */
    public static boolean isNotifyTaskStart(Context c) {
        return sp(c).getBoolean("notify_task_start", false);
    }

    public static void setNotifyTaskStart(Context c, boolean v) {
        sp(c).edit().putBoolean("notify_task_start", v).apply();
    }

    /** 任务完成后是否通知（默认开启，保持原有行为） */
    public static boolean isNotifyTaskDone(Context c) {
        return sp(c).getBoolean("notify_task_done", true);
    }

    public static void setNotifyTaskDone(Context c, boolean v) {
        sp(c).edit().putBoolean("notify_task_done", v).apply();
    }

    // ==================== AI 工具开关 ====================

    private static final String KEY_DISABLED_TOOLS = "disabled_tools";
    private static final String KEY_DISABLED_GROUPS = "disabled_tool_groups";

    /** 判断某本地工具是否被用户禁用（含其所属分组被整体关闭的情况） */
    public static boolean isToolDisabled(Context c, String toolName) {
        if (toolName == null || toolName.isEmpty()) return false;
        // 分组总开关关闭 → 组内所有工具视为禁用
        String group = ToolGroups.groupOf(toolName);
        if (group != null && isGroupDisabled(c, group)) return true;
        // 工具自身单独开关
        for (String t : sp(c).getString(KEY_DISABLED_TOOLS, "").split(",")) {
            if (toolName.equals(t.trim())) return true;
        }
        return false;
    }

    /** 仅判断工具自身的开关（不含分组总开关），供分组详情页显示原始状态 */
    public static boolean isToolDisabledBySelf(Context c, String toolName) {
        if (toolName == null || toolName.isEmpty()) return false;
        for (String t : sp(c).getString(KEY_DISABLED_TOOLS, "").split(",")) {
            if (toolName.equals(t.trim())) return true;
        }
        return false;
    }

    /** 分组是否被整体关闭 */
    public static boolean isGroupDisabled(Context c, String groupId) {
        if (groupId == null || groupId.isEmpty()) return false;
        for (String g : sp(c).getString(KEY_DISABLED_GROUPS, "").split(",")) {
            if (groupId.equals(g.trim())) return true;
        }
        return false;
    }

    /** 设置分组总开关（true=关闭整组）。仅控制分组开关，不影响组内各工具的单独状态 */
    public static void setGroupDisabled(Context c, String groupId, boolean disabled) {
        if (groupId == null || groupId.isEmpty()) return;
        java.util.Set<String> set = new java.util.HashSet<>();
        for (String g : sp(c).getString(KEY_DISABLED_GROUPS, "").split(",")) {
            if (!g.trim().isEmpty()) set.add(g.trim());
        }
        if (disabled) set.add(groupId);
        else set.remove(groupId);
        StringBuilder sb = new StringBuilder();
        for (String g : set) {
            if (sb.length() > 0) sb.append(',');
            sb.append(g);
        }
        sp(c).edit().putString(KEY_DISABLED_GROUPS, sb.toString()).apply();
    }

    public static void setToolDisabled(Context c, String toolName, boolean disabled) {
        if (toolName == null || toolName.isEmpty()) return;
        java.util.Set<String> set = new java.util.HashSet<>();
        for (String t : sp(c).getString(KEY_DISABLED_TOOLS, "").split(",")) {
            if (!t.trim().isEmpty()) set.add(t.trim());
        }
        if (disabled) set.add(toolName);
        else set.remove(toolName);
        StringBuilder sb = new StringBuilder();
        for (String t : set) {
            if (sb.length() > 0) sb.append(',');
            sb.append(t);
        }
        sp(c).edit().putString(KEY_DISABLED_TOOLS, sb.toString()).apply();
    }

    // ==================== 本地 GGUF 模型 ====================

    /** 是否启用本地 GGUF 模型（启用后对话不走网络接口） */
    public static boolean isLocalModelEnabled(Context c) {
        return sp(c).getBoolean("local_model_enabled", false);
    }

    public static void setLocalModelEnabled(Context c, boolean v) {
        sp(c).edit().putBoolean("local_model_enabled", v).apply();
    }

    /** 本地 GGUF 模型文件绝对路径 */
    public static String getLocalModelPath(Context c) {
        return sp(c).getString("local_model_path", "").trim();
    }

    public static void setLocalModelPath(Context c, String v) {
        sp(c).edit().putString("local_model_path", v == null ? "" : v.trim()).apply();
    }

    /** 本地模型上下文窗口（tokens），默认 2048 */
    public static int getLocalCtx(Context c) {
        int v = sp(c).getInt("local_model_ctx", 2048);
        if (v < 512) v = 512;
        if (v > 32768) v = 32768;
        return v;
    }

    public static void setLocalCtx(Context c, int v) {
        if (v < 512) v = 512;
        if (v > 32768) v = 32768;
        sp(c).edit().putInt("local_model_ctx", v).apply();
    }

    /** 本地模型推理线程数，默认 4 */
    public static int getLocalThreads(Context c) {
        int v = sp(c).getInt("local_model_threads", 4);
        if (v < 1) v = 1;
        if (v > 16) v = 16;
        return v;
    }

    public static void setLocalThreads(Context c, int v) {
        if (v < 1) v = 1;
        if (v > 16) v = 16;
        sp(c).edit().putInt("local_model_threads", v).apply();
    }

    /** 是否当前真正走本地模型（启用且文件存在） */
    public static boolean isLocalMode(Context c) {
        if (!isLocalModelEnabled(c)) return false;
        String p = getLocalModelPath(c);
        if (p.isEmpty()) return false;
        return new java.io.File(p).isFile();
    }

    // ==================== 本地图片模型（Local Dream / SD1.5 MNN） ====================

    /** 已应用的本地图片模型目录（含 tokenizer.json / *.mnn / *.bin） */
    public static String getLocalImageModelDir(Context c) {
        return sp(c).getString("local_image_model_dir", "").trim();
    }

    public static void setLocalImageModelDir(Context c, String v) {
        sp(c).edit().putString("local_image_model_dir", v == null ? "" : v.trim()).apply();
    }

    public static String getLocalImageModelName(Context c) {
        return sp(c).getString("local_image_model_name", "").trim();
    }

    public static void setLocalImageModelName(Context c, String v) {
        sp(c).edit().putString("local_image_model_name", v == null ? "" : v.trim()).apply();
    }

    /** 是否当前真正走本地图片模型（目录存在且关键文件齐全） */
    public static boolean isLocalImageMode(Context c) {
        String p = getLocalImageModelDir(c);
        if (p.isEmpty()) return false;
        java.io.File d = new java.io.File(p);
        if (!d.isDirectory()) return false;
        String[] need = {"tokenizer.json", "clip_v2.mnn", "unet.mnn", "vae_decoder.mnn",
                "vae_encoder.mnn", "pos_emb.bin", "token_emb.bin",
                "clip_v2.mnn.weight", "unet.mnn.weight", "vae_decoder.mnn.weight", "vae_encoder.mnn.weight"};
        for (String n : need) {
            java.io.File f = new java.io.File(d, n);
            if (!f.isFile() || f.length() < 1024) return false;
        }
        return true;
    }

    // ==================== 深度思考 ====================

    public static boolean isDeepThinking(Context c) {
        return sp(c).getBoolean("deep_thinking", false);
    }

    public static void setDeepThinking(Context c, boolean v) {
        sp(c).edit().putBoolean("deep_thinking", v).apply();
    }

    /**
     * 把“深度思考”落成真实请求参数：
     * - DeepSeek R1 / reasoner 本身强制思考，无需额外参数；
     * - 通义千问：enable_thinking=true；
     * - 智谱 GLM：thinking={type:enabled}；
     * - OpenAI o 系列 / GPT-5：reasoning_effort=high；
     * - 其它模型不注入未知参数，避免严格网关直接 400。
     */
    public static void applyThinking(Context c, JsonObject body, String model) {
        if (!isDeepThinking(c) || body == null || model == null) return;
        String m = model.toLowerCase();
        try {
            if (m.contains("deepseek-reasoner") || m.contains("deepseek-r1") || m.contains("r1-")) {
                return; // 官方推理模型默认思考
            }
            // DeepSeek 官方只有 reasoner 会真正思考；开了深度思考就把普通对话模型换成 reasoner
            if (m.contains("deepseek-chat")) {
                body.addProperty("model", "deepseek-reasoner");
                return;
            }
            if (m.contains("qwen") || m.contains("qwq") || m.contains("tongyi")) {
                body.addProperty("enable_thinking", true);
                return;
            }
            if (m.contains("glm") || m.contains("zhipu") || m.contains("智谱")) {
                JsonObject thinking = new JsonObject();
                thinking.addProperty("type", "enabled");
                body.add("thinking", thinking);
                return;
            }
            if (m.startsWith("o1") || m.startsWith("o3") || m.startsWith("o4")
                    || m.contains("gpt-5") || m.contains("gpt5")) {
                body.addProperty("reasoning_effort", "high");
            }
        } catch (Throwable ignored) {
        }
    }

    // ==================== 生图接口是否由用户显式配置 ====================

    public static boolean isImageConfigured(Context c) {
        return hasImageEndpoint(c) && !isImageBlocked(c);
    }

    /** 用户是否真的填过图片接口（Base + 模型），与生图开关无关 */
    public static boolean hasImageEndpoint(Context c) {
        if (!sp(c).getBoolean("image_user_configured", false)) return false;
        String base = getImageBaseRaw(c);
        String model = getImageModel(c);
        // Key 可以留空：很多中转站把 sk-xxx 直接写在 Base URL 里，此时不应再强制要求单独填 Key
        return !base.isEmpty() && !model.isEmpty();
    }

    /** 已配置且开关打开，才允许注入/执行生图 */
    public static boolean isImageReady(Context c) {
        return isImageConfigured(c) && isImageEnabled(c);
    }

    public static void markImageConfigured(Context c) {
        sp(c).edit().putBoolean("image_user_configured", true).apply();
    }

    /** 开发者联系方式（日志反馈、关于页统一使用） */
    public static final String DEV_EMAIL = "2416444244@qq.com";

}