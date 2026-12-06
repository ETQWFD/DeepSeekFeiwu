package com.shuochen.util;

import android.content.Context;

/** 模型品牌图标：根据模型名选择本地 drawable，离线可用。 */
public final class ModelBrand {

    private ModelBrand() {}

    public static int iconRes(Context c, String model, boolean configured, boolean local) {
        if (local) return com.shuochen.R.mipmap.ic_launcher_round;
        if (!configured || model == null || model.trim().isEmpty()) {
            return com.shuochen.R.drawable.ic_model_default;
        }
        String name = iconName(model);
        int id = c.getResources().getIdentifier(name, "drawable", c.getPackageName());
        return id == 0 ? com.shuochen.R.drawable.ic_model_default : id;
    }

    /** 与旧版主界面保持一致的品牌识别规则。 */
    public static String iconName(String model) {
        if (model == null) return "ic_model_default";
        String m = model.toLowerCase(java.util.Locale.ROOT);
        if (containsAny(m, "codex")) return "provider_openai_codex";
        if (containsAny(m, "openrouter")) return "provider_openrouter";
        if (containsAny(m, "azure")) return "provider_azure_openai_responses";
        if (containsAny(m, "bedrock", "amazon")) return "provider_amazon_bedrock";
        if (containsAny(m, "workers")) return "provider_cloudflare_workers_ai";
        if (containsAny(m, "cloudflare")) return "provider_cloudflare_ai_gateway";
        if (containsAny(m, "vercel")) return "provider_vercel_ai_gateway";
        if (containsAny(m, "together")) return "provider_together";
        if (containsAny(m, "fireworks")) return "provider_fireworks";
        if (containsAny(m, "cerebras")) return "provider_cerebras";
        if (containsAny(m, "groq")) return "provider_groq";
        if (containsAny(m, "nvidia")) return "provider_nvidia";
        if (containsAny(m, "opencode")) return "provider_opencode";
        if (containsAny(m, "copilot", "github")) return "provider_github_copilot";
        if (containsAny(m, "openai", "gpt", "chatgpt")) return "provider_openai";
        if (containsAny(m, "anthropic", "claude")) return "provider_anthropic";
        if (containsAny(m, "google", "gemini")) return "provider_google";
        if (containsAny(m, "xai", "grok")) return "provider_xai";
        if (containsAny(m, "mistral")) return "provider_mistral";
        if (containsAny(m, "minimax")) return "provider_minimax";
        if (containsAny(m, "xiaomi", "小米")) return "provider_xiaomi";
        if (containsAny(m, "antling", "ant_ling", "ant-ling", "蚂蚁")) return "provider_ant_ling";
        if (containsAny(m, "moonshotai")) return "provider_moonshotai";
        if (containsAny(m, "qwen", "千问", "tongyi", "通义")) return "ic_model_qwen";
        if (containsAny(m, "zhipu", "glm", "智谱")) return "ic_model_zhipu";
        if (containsAny(m, "deepseek")) return "ic_model_deepseek";
        if (containsAny(m, "doubao", "豆包")) return "ic_model_doubao";
        if (containsAny(m, "kimi", "moonshot", "月之")) return "ic_model_kimi";
        if (containsAny(m, "ernie", "baidu", "wenxin", "文心", "一言")) return "ic_model_wenxin";
        if (containsAny(m, "tavily")) return "tavily_mark";
        return "ic_model_default";
    }

    private static boolean containsAny(String lower, String... keys) {
        for (String k : keys) if (lower.contains(k)) return true;
        return false;
    }
}
