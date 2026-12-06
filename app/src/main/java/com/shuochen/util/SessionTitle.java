package com.shuochen.util;

import java.util.Locale;

/** 本地会话标题：不依赖模型，也能把用户第一句话变成可读的主题名。 */
public final class SessionTitle {
    private SessionTitle() {}

    public static String suggest(String raw) {
        String t = raw == null ? "" : raw.replace('\n', ' ').replace('\r', ' ').trim();
        if (t.isEmpty()) return "新对话";
        t = t.replaceAll("```[\\s\\S]*?```", " ")
                .replaceAll("[`*_#>~|]", " ")
                .replaceAll("\\s+", " ")
                .trim();
        String low = t.toLowerCase(Locale.ROOT);

        if (contains(low, "公安局", "派出所", "警察局")) return recent(low) ? "最近的公安局" : "查询附近公安局";
        if (contains(low, "附近", "周围", "周边") && contains(low, "美食", "饭店", "餐厅", "吃的", "小吃", "火锅")) return "附近美食";
        if (contains(low, "美食", "饭店", "餐厅", "吃什么", "小吃")) return "美食推荐";
        if (contains(low, "天气", "气温", "下雨", "weather")) return "天气查询";
        if (contains(low, "导航", "路线", "怎么走", "多远", "route", "navigate")) return "路线规划";
        if (contains(low, "地图", "map")) return "地图查看";
        if (contains(low, "ppt", "幻灯片", "演示文稿", "汇报材料")) return "PPT 制作";
        if (contains(low, "图片", "画一", "生成图", "海报", "图标", "头像", "svg")) return "图片生成";
        if (contains(low, "python", "代码", "脚本", "报错", "bug", "编译")) return "代码调试";
        if (contains(low, "导入", "导出", "备份", "zip")) return "数据导入";
        if (contains(low, "定位", "位置", "经纬度", "location", "gps")) return "设备定位";
        if (contains(low, "翻译", "translate")) return "翻译";
        if (contains(low, "写一", "文案", "作文", "总结", "润色")) return "写作助手";
        if (contains(low, "终端", "shell", "命令")) return "终端命令";
        if (contains(low, "qq", "机器人")) return "QQ 机器人";

        // 去掉开场白和代词，保留主题词
        t = t.replaceFirst("^(你好|您好|嗨|hi|hello)[，,。.!！\\s]*", "");
        t = t.replaceFirst("^(请|帮我|帮忙|麻烦|我想|我要|能不能|可以|给我|看一下|看看|查一下|查查|告诉我|问一下|帮忙看看|帮我看看)+", "").trim();
        t = t.replaceFirst("^(一下|下|关于|有关)", "").trim();
        if (t.isEmpty()) return "新对话";
        int max = 14;
        if (t.codePointCount(0, t.length()) > max) {
            int end = t.offsetByCodePoints(0, max);
            t = t.substring(0, end).trim();
        }
        return t.isEmpty() ? "新对话" : t;
    }

    private static boolean recent(String s) {
        return s.contains("最近") || s.contains("离我") || s.contains("附近") || s.contains("周围");
    }

    private static boolean contains(String s, String... keys) {
        for (String k : keys) if (s.contains(k)) return true;
        return false;
    }
}
