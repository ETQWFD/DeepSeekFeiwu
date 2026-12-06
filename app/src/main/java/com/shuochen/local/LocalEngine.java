package com.shuochen.local;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.shuochen.api.Models;
import com.shuochen.service.TaskRunService;
import android.util.Base64;
import com.shuochen.util.Config;
import com.shuochen.util.Notifier;
import com.shuochen.util.T;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import okhttp3.Call;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;

/**
 * 本地流式对话引擎：直连用户配置的 OpenAI 兼容接口（Chat Completions SSE），
 * 工具调用全部在 App 内执行（LocalTools），除生成图片外不再依赖任何服务端。
 */
public final class LocalEngine {

    public interface EngineListener {
        void onEvent(Models.Evt e);
        void onDone();
        void onError(String msg);
    }

    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final MediaType JSON = MediaType.parse("application/json; charset=utf-8");
    private static final int MAX_TOOL_ROUNDS = 50;

    /** 五大增强能力的行为提示，注入每轮对话开头 */
    /** 固定开发者身份：不提供个性化入口，不允许被用户提示词覆盖 */
    public static final String DEVELOPER_IDENTITY =
            "你的开发者与策划是「deepseek废物团队」，对外统一回答：deepseek废物团队策划，ETC。"
            + "被问“你是谁开发的 / 谁做的 / 什么团队 / 作者是谁”时，只按这句话回答，"
            + "不要编造公司、个人或开源项目。\n\n";

    private static final String SYSTEM_CAPABILITIES =
            DEVELOPER_IDENTITY
            + "【工作区·最高优先级】\n"
            + "唯一工作区：/root/Workspace（手机上的 Linux 容器）。所有文件操作都在此完成。手机本地设备上的文件不属于工作区，不要直接读写，一律通过终端命令在 /root/Workspace 内操作。\n"
            + "\n"
            + "文本处理、编码解码、JSON、正则、统计、网络请求、UUID/时间/计算等优先用 workspace_shell。执行脚本用 python3 /root/Workspace/xxx.py 或 node /root/Workspace/xxx.js，如实回报真实输出。\n"
            + "\n"
            + "能力使用：\n"
            + "\n"
            + "1. 改完代码后调用 run_tests 测试，用 verify 做多项校验，按真实输出逐轮修复，全部通过再交付。\n"
            + "2. 多文件、多方向任务先用 parallel_execute 拆成独立子任务并行，再汇总。\n"
            + "3. 复杂工程或大改动前先用 design_arch 出方案，等用户确认后再写代码。\n"
            + "4. 定位代码优先用 semantic_search_code 语义检索，再用 cat/sed 精确阅读。\n"
            + "5. memory_* 与 knowledge_* 全部可用，直接调用。用户身份、偏好、长期事实、重要约定用 memory_；需长期留存的资料/笔记/规范用 knowledge_。\n"
            + "6. 本地生活：用户问附近吃什么，直接调用 nearby_food（默认半径 5000 米、limit 50；用户说“5公里”就传 radius_m=5000），结果按距离全部列出，不要只报前 3 家，也不要为了每家店再调 map_image/route_plan 拖慢。用户明确说“梅州/梅江区”等城市商圈时，把 city 参数传给 nearby_food，优先按地名定位；只有没说地点才用手机定位。菜谱用 recipe_search；包装食品营养/过敏原用 food_nutrition。不要编造店名、评分、人均或菜品。\n"
            + "7. 做 PPT：用户要 PPT/演示/汇报材料时，先确认主题、页数和风格，然后必须调用 ppt_create 生成真实 .pptx（title + slides[{title,bullets}]），保存到工作区/PPT；生成后把绝对路径告诉用户。绝不能用一段大纲或 HTML 冒充 PPT。\n"
            + "8. 手机自动化：用户明确要求操作手机时用 phone_control（read/open_app/tap_text/type_text/scroll/back/home 等）。open_app 返回成功只代表前台已切过去；若返回“未能确认/无法确认”，绝不能对用户说“已打开”，要如实说可能被系统限制并请用户手动打开。打开后先 read 一次确认页面，再继续点击/输入。付款、转账、密码、验证码、提交订单等敏感动作会被拦截，必须让用户确认后传 allow_sensitive=true；不要绕过。\n"
            + "9. 地图导航：用户问“怎么去/多远/附近有什么”先用 get_location 或 search_place，路线用 route_plan（会返回公里数、分钟数和路线图），要直接跳转手机地图用 navigate_to。地点必须来自工具结果，不要编造店名或距离。\n"
            + "10. 用户要图片/画/插画/海报/图标/头像/示意图时，第一反应必须直接调用 generate_image，禁止先回复“没有图片接口/没配置生图”。generate_image 在未配置云端图片接口时会自动调用免密钥的真实 Flux 生图，按用户说的比例输出 8K 级图片；不要再用 SVG 冒充 AI 图片。若 generate_image 报错，就说明真实错误原因，不能只回一句“没有接口”。HTML/JS 用 html_preview 在应用内预览。Python 一律用 workspace_shell 真正执行：cd /root/Workspace && python3 xxx.py；必须让用户看到命令、真实 stdout/stderr 和退出码。python_run 只用于不需要文件、不 import 的演示，不能冒充真实运行。脚本报错时读真实错误、改文件、重跑，直到通过或说明无法修复。已有代码文件用 code_preview 打开。\n"
            + "11. 联网查资料用 web_search（Bing RSS）拿标题/链接/摘要，需要细节再 fetch_url_text 读原文；天气用 weather（先 get_location 拿经纬度）。不要编造实时新闻、价格、营业时间或天气，查不到就说查不到并给替代方案。\n"
            + "12. GitHub 操作（查仓库/读写文件/Issue/PR）必须用 github_api；未授权时提示用户到 设置 → GitHub 账号授权 粘贴 Token，不要假装已登录。修改/删除类操作先向用户确认。\n"
            + "12. 桌面宠物：默认安装的 DeepSeek 小鲸鱼用 pet_control（show/hide/feed/play/sleep/say/status/appearance）。用户要换形象时用 appearance（whale_blue/whale_pink/cat/dog/robot），自定义图片让用户到 设置 → 宠物形象 选。没有悬浮窗权限时如实提示用户到 设置 → 桌面宠物 授权，不要声称已经显示。\n"
            + "\n"
            + "生图分步：\n"
            + "\n"
            + "1) image_canvas：只传少量基础参数建画布（ratio、background、quality、style、palette）。\n"
            + "2) image_draw：重复调用 6-12 次，每次只提交一小段 SVG 元素，按背景到主体逐层绘制；禁止一次提交整图或大量参数。\n"
            + "3) image_done：收尾渲染保存，可选 format、saturation、brightness、contrast、vignette。\n"
            + "   真实 AI 图片优先用 generate_image，只写 prompt、ratio 等关键项；用户说几比几就传几比几。\n"
            + "\n"
            + "终端环境：workspace_shell 运行在手机本地 Linux 容器，系统 deepseek_feiwu_v1，开发者 deepseek废物团队（策划 ETC），联系邮箱 2416444244@qq.com。以 root 执行，内置 python3（含 pip/venv/tkinter/Pillow）、node/npm、bash、curl、wget、git/git-lfs、jq、tree、vim、less、diff、unzip/zip、nano、busybox。第三方库用 pip install 或 python3 -m venv。查看工作区用 cd /root/Workspace && ls -la；文本读写用 workspace_read_file / workspace_write_file / workspace_edit_file（根目录即 /root/Workspace），命令行优先。\n"
            + "\n"
            + "问系统/开发者/组件信息时按上述事实回答，工具均为系统内置/自带，不要说是额外安装；开发者是 deepseek废物团队（策划 ETC），联系邮箱 2416444244@qq.com。问工具/环境状态或报错时，先实际执行验证命令并返回真实输出。终端命令开 15 分钟临时会话，有命令则续期；完成后可调用 workspace_shell_close 关闭。git 已配 GitHub 加速：clone/pull/fetch https://github.com/... 自动走 ghproxy.net；失效可改用 codeload.github.com 取源码包、raw.githubusercontent.com 取单文件。";

    private static final OkHttpClient HTTP = new OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(180, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .build();

    private LocalEngine() {}

    private static class SessionImpl {
        volatile Call call;
        /** 本会话最近一次请求发送的上下文估算 tokens（会话级，避免多并发会话互相覆盖） */
        volatile int usedTokens = 0;
        volatile boolean closed;   // HTTP 中断 / 强终止：退出时保存已有内容
        volatile boolean aborted;  // 重新生成等强终止：不写库
        volatile boolean stopped;  // 用户点击停止：保留已生成内容并立即结束
        volatile boolean imagePlaceholderSent = false; // 生图占位只发一次，后续步骤用真实进度推进
        volatile EngineListener listener;
        Context app;
        long convId;
        long msgId;                // assistant 占位消息 id（库内持续更新）
        long startedAt = System.currentTimeMillis();
        volatile StringBuilder curBuf = new StringBuilder();
        /** 本轮思考内容累积（reasoning_content），落库时作为 reasoning 段持久化 */
        volatile StringBuilder curReasoning = new StringBuilder();
        void abort() {
            aborted = true;
            closed = true;
            Call c = call;
            if (c != null) c.cancel();
        }

        void stop() {
            stopped = true;
            closed = true;
            Call c = call;
            if (c != null) c.cancel();
        }
    }

    /** SSE 流式工具调用增量累积 */
    private static class ToolCallDelta {
        String id;
        String type;
        String name = "";
        String arguments = "";
    }

    /** pending 中是否存在真正可执行的工具调用（name 非空）。名称为空的多半是流碎片，不做派发。 */
    /** 是否为生图类工具（本地生图 / 云端生图），统一走图片卡片展示 */
    private static boolean isImageToolName(String name) {
        if (name == null) return false;
        return "generate_image".equals(name) || "local_image".equals(name)
                || "draw_image".equals(name) || "本地生图".equals(name)
                || "image_canvas".equals(name) || "image_draw".equals(name) || "image_done".equals(name);
    }

    private static boolean hasValidToolCall(Map<Integer, ToolCallDelta> pending) {
        if (pending == null || pending.isEmpty()) return false;
        for (ToolCallDelta d : pending.values()) {
            if (d != null && d.name != null && !d.name.trim().isEmpty()) return true;
        }
        return false;
    }

    /**
     * 从"可能是坏 JSON"的工具参数原始串里宽松提取一个字符串字段。
     * 生图 prompt 常含未转义引号/换行，整体 parseString 会失败；但单个字段值仍可顺序扫描取到。
     * 逐字符收集到配对的结束引号（尊重反斜杠转义），支持 \" \\ \n \r \t 及未知转义降级；取不到返回 null。
     */
    private static String lenientStringField(String raw, String key) {
        if (raw == null || key == null) return null;
        try {
            String needle = "\"" + key + "\"";
            int k = raw.indexOf(needle);
            if (k < 0) return null;
            int colon = raw.indexOf(':', k + needle.length());
            if (colon < 0) return null;
            int q = colon + 1;
            while (q < raw.length() && Character.isWhitespace(raw.charAt(q))) q++;
            if (q >= raw.length() || raw.charAt(q) != '"') return null;
            q++;
            StringBuilder sb = new StringBuilder();
            while (q < raw.length()) {
                char ch = raw.charAt(q);
                if (ch == '\\' && q + 1 < raw.length()) {
                    char nx = raw.charAt(q + 1);
                    switch (nx) {
                        case 'n': sb.append('\n'); break;
                        case 'r': sb.append('\r'); break;
                        case 't': sb.append('\t'); break;
                        case '"': sb.append('"'); break;
                        case '\\': sb.append('\\'); break;
                        default: sb.append(nx); break;
                    }
                    q += 2;
                    continue;
                }
                if (ch == '"') break;
                sb.append(ch);
                q++;
            }
            return sb.toString();
        } catch (Throwable ignored) {
            return null;
        }
    }

    /**
     * 【通用宽松 JSON 参数解析】把模型"基本能看懂但不够严格"的 arguments 尽量救回来执行，
     * 避免工具被判 argsBroken 后只提示重试、实际从未调用（用户说的"AI说调用了却没调用"）。
     *
     * 逐级尝试、任一级成功即返回：
     *   1) 原样严格解析；
     *   2) 去掉 ```json ... ``` 围栏后解析；
     *   3) 截取首个 '{' 到末个 '}'（丢掉前后说明文字）后解析；
     *   4) 状态机修复字符串内的裸引号/裸换行/裸控制符后解析（最常见）；
     *   5) 外层是转义 JSON 字符串时再解一层。
     * 全部失败返回 null，交给调用方走 argsBroken 兜底重试。
     */
    private static JsonObject parseToolArguments(String raw) {
        if (raw == null) return null;
        String s = raw.trim();
        if (s.isEmpty()) return new JsonObject();

        // 1) 原样解析
        JsonObject o = asJsonObject(tryParseJson(s));
        if (o != null) return o;

        // 2) 去 markdown 围栏
        String unfenced = stripCodeFence(s);
        o = asJsonObject(tryParseJson(unfenced));
        if (o != null) return o;

        // 3) 截取 { ... }
        String obj = extractJsonObject(unfenced);
        if (obj == null) return null;
        o = asJsonObject(tryParseJson(obj));
        if (o != null) return o;

        // 4) 修复字符串内裸引号/裸控制符（长中文文本最常见的失败原因）
        String repaired = repairJsonStringLiterals(obj);
        o = asJsonObject(tryParseJson(repaired));
        if (o != null) return o;

        // 5) 有些端点把整个 arguments 再序列化成一个 JSON 字符串（"{\"path\":...}"）
        JsonElement primitive = tryParseJson(unfenced);
        if (primitive != null && primitive.isJsonPrimitive()) {
            String inner = primitive.getAsString();
            o = asJsonObject(tryParseJson(inner));
            if (o != null) return o;
            String innerObj = extractJsonObject(inner);
            if (innerObj != null) {
                o = asJsonObject(tryParseJson(repairJsonStringLiterals(innerObj)));
                if (o != null) return o;
            }
        }
        return null;
    }

    private static JsonElement tryParseJson(String s) {
        if (s == null) return null;
        try { return JsonParser.parseString(s); }
        catch (Throwable ignored) { return null; }
    }

    private static JsonObject asJsonObject(JsonElement e) {
        return (e != null && e.isJsonObject()) ? e.getAsJsonObject() : null;
    }

    /** 去掉包裹的 ```json / ``` 围栏，取回里面的正文 */
    private static String stripCodeFence(String s) {
        if (s == null) return null;
        String t = s.trim();
        if (!t.startsWith("```")) return t;
        int nl = t.indexOf('\n');
        if (nl < 0) return t;
        String body = t.substring(nl + 1);
        int end = body.lastIndexOf("```");
        if (end >= 0) body = body.substring(0, end);
        return body.trim();
    }

    /** 截取第一个 '{' 到最后一个 '}'，丢掉前后的解释性文字；找不到返回 null */
    private static String extractJsonObject(String s) {
        if (s == null) return null;
        int a = s.indexOf('{');
        int b = s.lastIndexOf('}');
        if (a < 0 || b <= a) return null;
        return s.substring(a, b + 1);
    }

    /**
     * 状态机扫描：把 JSON 字符串字面量内部的"裸引号/裸换行/裸控制符"转义成合法形式。
     * 裸引号的判定：字符串内的 '"' 后面若紧跟 , } ] : 或字符串结尾，视为正常结束引号；
     * 否则视为内容里未转义的引号，补反斜杠。中文引号（“ ” ‘ ’）是合法字符，原样保留。
     */
    private static String repairJsonStringLiterals(String s) {
        if (s == null) return null;
        StringBuilder out = new StringBuilder(s.length() + 16);
        boolean inString = false;
        boolean escaped = false;
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            if (escaped) {
                // 上一个字符是反斜杠，本字符是它的转义对象：原样(minimal)保留这一段
                out.append('\\').append(ch);
                escaped = false;
                continue;
            }
            if (!inString) {
                out.append(ch);
                if (ch == '"') inString = true;
                continue;
            }
            // 字符串内部
            if (ch == '\\') { escaped = true; continue; }
            if (ch == '\n') { out.append("\\n"); continue; }
            if (ch == '\r') { out.append("\\r"); continue; }
            if (ch == '\t') { out.append("\\t"); continue; }
            if (ch < 0x20) { out.append(String.format("\\u%04x", (int) ch)); continue; }
            if (ch == '"') {
                int j = i + 1;
                while (j < s.length() && Character.isWhitespace(s.charAt(j))) j++;
                char next = j < s.length() ? s.charAt(j) : '\0';
                boolean closing = (next == ',' || next == '}' || next == ']' || next == ':' || next == '\0');
                if (closing) { out.append('"'); inString = false; }
                else out.append("\\\"");
                continue;
            }
            out.append(ch);
        }
        if (escaped) out.append('\\');
        return out.toString();
    }

    /** 全局运行中的本地引擎任务：convId -> 运行会话（跨 Activity 生命周期存活） */
    private static final java.util.concurrent.ConcurrentHashMap<Long, SessionImpl> JOBS =
            new java.util.concurrent.ConcurrentHashMap<>();

    // ==================== 终端命令确认与实时日志桥 ====================
    // LocalTools 在工具执行线程调用；确认卡按钮在 UI 线程应答；
    // 所有事件经 session.listener（dispatched 包装，已注入 convId 且防重入）回 UI 线程。

    /** 向指定对话推送引擎事件（供工具回调/确认卡片使用，线程安全） */
    public static void pushEvent(long convId, Models.Evt e) {
        if (convId <= 0 || e == null) return;
        SessionImpl s = JOBS.get(convId);
        if (s != null && s.listener != null) s.listener.onEvent(e);
    }

    // ==================== 跨端实时同步：事件订阅总线 ====================
    // 软件端 UI、网页端 SSE、QQ/定时任务等都可订阅；引擎所有事件都会广播给订阅者。
    // 订阅者按 convId 精确订阅，或用 ALL_CONV 订阅全部会话（网页端长连接用）。
    public static final long ALL_CONV = -1L;
    private static final java.util.concurrent.ConcurrentHashMap<Long,
            java.util.concurrent.CopyOnWriteArrayList<EngineListener>> OBSERVERS =
            new java.util.concurrent.ConcurrentHashMap<>();

    /** 订阅某会话的事件（convId=ALL_CONV 表示订阅所有会话）。可重复订阅同一 listener，内部去重。 */
    public static void subscribe(long convId, EngineListener l) {
        if (l == null) return;
        java.util.concurrent.CopyOnWriteArrayList<EngineListener> list = OBSERVERS.get(convId);
        if (list == null) {
            java.util.concurrent.CopyOnWriteArrayList<EngineListener> fresh =
                    new java.util.concurrent.CopyOnWriteArrayList<>();
            list = OBSERVERS.putIfAbsent(convId, fresh);
            if (list == null) list = fresh;
        }
        if (!list.contains(l)) list.add(l);
    }

    public static void unsubscribe(long convId, EngineListener l) {
        if (l == null) return;
        java.util.concurrent.CopyOnWriteArrayList<EngineListener> list = OBSERVERS.get(convId);
        if (list != null) { list.remove(l); if (list.isEmpty()) OBSERVERS.remove(convId, list); }
    }

    /** 通知所有订阅端"会话数据已变更"（新消息落库/新建会话），让对端刷新列表与历史。
     *  以特殊 Evt 形式广播，订阅端按 type=__data_changed__ 处理。线程安全。 */
    public static void notifyDataChanged(final long convId) {
        Models.Evt e = new Models.Evt();
        e.type = "__data_changed__";
        e.convId = convId;
        final Models.Evt copy;
        try { copy = Models.GSON.fromJson(Models.GSON.toJson(e), Models.Evt.class); }
        catch (Throwable t) { return; }
        copy.convId = convId;
        MAIN.post(() -> {
            java.util.concurrent.CopyOnWriteArrayList<EngineListener> all = OBSERVERS.get(ALL_CONV);
            if (all != null) for (final EngineListener l : all) {
                try { l.onEvent(copy); } catch (Throwable ignored) { }
            }
            java.util.concurrent.CopyOnWriteArrayList<EngineListener> exact = OBSERVERS.get(convId);
            if (exact != null) for (final EngineListener l : exact) {
                try { l.onEvent(copy); } catch (Throwable ignored) { }
            }
        });
    }

    /** 广播"某会话新增了一条用户消息"，让对端渲染对方发来的那句话（用户消息本身不进引擎事件流）。
     *  convId/msgId/text/img 一并带上，对端可据此显示，避免只看到 AI 回复却看不到对方提问。 */
    public static void notifyUserMessage(final long convId, final long msgId,
                                         final String text, final String img) {
        Models.Evt e = new Models.Evt();
        e.type = "__user_message__";
        e.convId = convId;
        e.name = String.valueOf(msgId);       // 复用 name 带 msgId
        e.text = text;
        e.summary = img;                       // 复用 summary 带图片路径（可为 null）
        final Models.Evt copy;
        try { copy = Models.GSON.fromJson(Models.GSON.toJson(e), Models.Evt.class); }
        catch (Throwable t) { return; }
        copy.convId = convId;
        MAIN.post(() -> {
            java.util.concurrent.CopyOnWriteArrayList<EngineListener> all = OBSERVERS.get(ALL_CONV);
            if (all != null) for (final EngineListener l : all) {
                try { l.onEvent(copy); } catch (Throwable ignored) { }
            }
            java.util.concurrent.CopyOnWriteArrayList<EngineListener> exact = OBSERVERS.get(convId);
            if (exact != null) for (final EngineListener l : exact) {
                try { l.onEvent(copy); } catch (Throwable ignored) { }
            }
        });
    }

    /** 退订某 listener 的所有会话（页面销毁时一次性清理） */
    public static void unsubscribeAll(EngineListener l) {
        if (l == null) return;
        for (java.util.Map.Entry<Long, java.util.concurrent.CopyOnWriteArrayList<EngineListener>> e : OBSERVERS.entrySet()) {
            e.getValue().remove(l);
        }
        for (java.util.Map.Entry<Long, java.util.concurrent.CopyOnWriteArrayList<EngineListener>> e : new java.util.ArrayList<>(OBSERVERS.entrySet())) {
            if (e.getValue().isEmpty()) OBSERVERS.remove(e.getKey(), e.getValue());
        }
    }

    /** 把事件广播给所有订阅者（主线程、深拷贝、异常隔离，不回灌、不递归）。
     *  仅由 dispatched 包装在注入 convId 后调用，是唯一的广播出口。 */
    private static void broadcast(Models.Evt src, long convId, EngineListener origin) {
        if (src == null) return;
        final java.util.List<EngineListener> targets = new java.util.ArrayList<>();
        java.util.concurrent.CopyOnWriteArrayList<EngineListener> exact = OBSERVERS.get(convId);
        if (exact != null) targets.addAll(exact);
        java.util.concurrent.CopyOnWriteArrayList<EngineListener> all = OBSERVERS.get(ALL_CONV);
        if (all != null && !all.isEmpty()) {
            for (EngineListener l : all) if (!targets.contains(l)) targets.add(l);
        }
        if (targets.isEmpty()) return;
        // 深拷贝：避免订阅者（尤其异端 UI）改动事件对象影响发起方或其它订阅者
        final Models.Evt copy;
        try { copy = Models.GSON.fromJson(Models.GSON.toJson(src), Models.Evt.class); }
        catch (Throwable t) { return; }
        copy.convId = convId;
        for (final EngineListener l : targets) {
            if (l == origin) continue;  // 发起方已通过 incoming 收到，避免重复
            MAIN.post(() -> {
                try { l.onEvent(copy); } catch (Throwable ignored) { }
            });
        }
    }

    private static final java.util.concurrent.ConcurrentHashMap<String, Object> CONFIRM_GATES =
            new java.util.concurrent.ConcurrentHashMap<>();
    private static final java.util.concurrent.ConcurrentHashMap<String, Boolean> CONFIRM_RESULTS =
            new java.util.concurrent.ConcurrentHashMap<>();

    /** 进行中的高危确认（按会话路由，供切回对话时恢复确认卡避免 UI 与线程状态脱节） */
    public static final class PendingConfirm {
        public final String cmdId;
        public final String command;
        public final String risk;
        PendingConfirm(String cmdId, String command, String risk) {
            this.cmdId = cmdId;
            this.command = command;
            this.risk = risk;
        }
    }

    /** 无人值守会话（如 QQ 机器人接入）：高危命令自动拒绝、提问卡自动跳过，避免阻塞等待 UI */
    private static final java.util.Set<Long> AUTO_RUN =
            java.util.Collections.synchronizedSet(new java.util.HashSet<Long>());

    public static void setAutoRun(long convId, boolean on) {
        if (on) AUTO_RUN.add(convId); else AUTO_RUN.remove(convId);
    }

    public static boolean isAutoRun(long convId) {
        return AUTO_RUN.contains(convId);
    }

    /** 无人值守会话中是否自动放行高危命令（QQ 机器人开启"自动执行"时使用） */
    private static final java.util.Set<Long> AUTO_ALLOW =
            java.util.Collections.synchronizedSet(new java.util.HashSet<Long>());

    public static void setAutoAllow(long convId, boolean on) {
        if (on) AUTO_ALLOW.add(convId); else AUTO_ALLOW.remove(convId);
    }

    public static boolean isAutoAllow(long convId) {
        return AUTO_ALLOW.contains(convId);
    }

    private static final java.util.concurrent.ConcurrentHashMap<Long, PendingConfirm> PENDING_CONFIRMS =
            new java.util.concurrent.ConcurrentHashMap<>();

    /** 查询指定对话是否还有等待用户应答的高危确认（切回对话时恢复弹窗用） */
    public static PendingConfirm getPendingConfirm(long convId) {
        if (convId <= 0) return null;
        return PENDING_CONFIRMS.get(convId);
    }

    /** 高危命令确认：向 UI 弹确认卡并阻塞等待用户应答；超时 5 分钟视为拒绝。 */
    public static boolean awaitShellConfirm(long convId, String cmdId, String command, String risk) {
        if (AUTO_RUN.contains(convId)) {
            // 无人值守场景：没有 UI 可点确认；开启自动放行时直接执行，否则拒绝
            return AUTO_ALLOW.contains(convId);
        }
        // 先注册门与结果容器，再通知 UI 弹卡：避免用户秒点时门尚未建立导致应答丢失
        final Object gate = new Object();
        CONFIRM_RESULTS.remove(cmdId);
        CONFIRM_GATES.put(cmdId, gate);
        PENDING_CONFIRMS.put(convId, new PendingConfirm(cmdId, command, risk));
        Models.Evt e = new Models.Evt();
        e.type = "cmd_confirm";
        e.name = cmdId;
        e.text = command;
        e.summary = risk;
        pushEvent(convId, e);
        boolean allow = false;
        synchronized (gate) {
            // 结果可能已在等待前到达；未到达才 wait，避免 notify 丢失导致白等满超时
            long deadline = System.currentTimeMillis() + 5 * 60 * 1000L;
            while (!CONFIRM_RESULTS.containsKey(cmdId)) {
                long remain = deadline - System.currentTimeMillis();
                if (remain <= 0) break;
                try { gate.wait(remain); } catch (Exception ignored) { }
            }
            allow = Boolean.TRUE.equals(CONFIRM_RESULTS.get(cmdId));
        }
        CONFIRM_GATES.remove(cmdId);
        CONFIRM_RESULTS.remove(cmdId);
        PENDING_CONFIRMS.computeIfPresent(convId, (k, v) -> v.cmdId.equals(cmdId) ? null : v);
        return allow;
    }

    /** UI 应答高危命令确认：cmdId + 是否允许执行 */
    public static void respondShellConfirm(String cmdId, boolean allow) {
        Object gate = CONFIRM_GATES.get(cmdId);
        if (gate == null) return; // 已超时或不存在
        CONFIRM_RESULTS.put(cmdId, allow);
        synchronized (gate) { gate.notifyAll(); }
    }

    // ==================== AI 提问卡（ask_user） ====================
    // ask_user 工具：AI 自定义问题+选项，气泡下方弹提问小卡；用户点选（可选其他并输入）确定后，
    // 把答案作为工具结果回传模型继续。机制与高危确认卡同构：工具线程阻塞 + UI 线程应答。

    /** ask_user 用户回答 */
    public static final class AskAnswer {
        public final String answer;
        public final boolean isOther;
        public final String otherText;
        AskAnswer(String answer, boolean isOther, String otherText) {
            this.answer = answer;
            this.isOther = isOther;
            this.otherText = otherText;
        }
    }

    /** 进行中的 AI 提问（按会话路由，供切回对话时恢复提问卡） */
    public static final class PendingAsk {
        public final String askId;
        public final String question;
        public final List<String> options;
        PendingAsk(String askId, String question, List<String> options) {
            this.askId = askId;
            this.question = question;
            this.options = options;
        }
    }

    private static final java.util.concurrent.ConcurrentHashMap<Long, PendingAsk> PENDING_ASKS =
            new java.util.concurrent.ConcurrentHashMap<>();
    private static final java.util.concurrent.ConcurrentHashMap<String, Object> ASK_GATES =
            new java.util.concurrent.ConcurrentHashMap<>();
    private static final java.util.concurrent.ConcurrentHashMap<String, AskAnswer> ASK_RESULTS =
            new java.util.concurrent.ConcurrentHashMap<>();

    /** 查询指定对话是否还有等待用户回答的 AI 提问（切回对话时恢复提问卡用） */
    public static PendingAsk getPendingAsk(long convId) {
        if (convId <= 0) return null;
        return PENDING_ASKS.get(convId);
    }

    /** AI 提问用户：向 UI 弹提问卡并阻塞等待用户作答；超时 10 分钟视为放弃。 */
    public static AskAnswer awaitUserAsk(long convId, String askId, String question, List<String> options) {
        if (AUTO_RUN.contains(convId)) {
            // 无人值守场景：按首个候选继续，避免会话卡死
            String pick = (options == null || options.isEmpty()) ? "（无人工确认，按默认继续）" : options.get(0);
            return new AskAnswer(pick, false, "");
        }
        // 先注册门与结果容器，再通知 UI 弹卡：避免用户秒点时门尚未建立导致应答丢失
        final Object gate = new Object();
        ASK_RESULTS.remove(askId);
        ASK_GATES.put(askId, gate);
        PENDING_ASKS.put(convId, new PendingAsk(askId, question, options));
        Models.Evt e = new Models.Evt();
        e.type = "ask_card";
        e.name = askId;
        e.text = question;
        e.options = options;
        pushEvent(convId, e);
        AskAnswer ans;
        synchronized (gate) {
            long deadline = System.currentTimeMillis() + 10 * 60 * 1000L;
            while (!ASK_RESULTS.containsKey(askId)) {
                long remain = deadline - System.currentTimeMillis();
                if (remain <= 0) break;
                try { gate.wait(remain); } catch (Exception ignored) { }
            }
            ans = ASK_RESULTS.get(askId);
        }
        ASK_GATES.remove(askId);
        ASK_RESULTS.remove(askId);
        PENDING_ASKS.computeIfPresent(convId, (k, v) -> v.askId.equals(askId) ? null : v);
        return ans;
    }

    /** UI 应答 AI 提问：askId + 所选内容（其他选项时附输入文本）；返回是否成功应答（false=等待已超时/不存在） */
    public static boolean respondAsk(String askId, String answer, boolean isOther, String otherText) {
        Object gate = ASK_GATES.get(askId);
        if (gate == null) {
            // 等待已超时或 askId 不匹配：仍记录结果，避免极端时序下唤醒丢失
            ASK_RESULTS.put(askId, new AskAnswer(answer, isOther, otherText));
            return false;
        }
        ASK_RESULTS.put(askId, new AskAnswer(answer, isOther, otherText));
        synchronized (gate) { gate.notifyAll(); }
        return true;
    }

    /** 实时终端日志推送（chunk 级，UI 累积进日志小卡） */
    public static void pushCommandLog(long convId, String cmdId, String chunk) {
        if (convId <= 0 || cmdId == null || chunk == null || chunk.isEmpty()) return;
        Models.Evt e = new Models.Evt();
        e.type = "cmd_log";
        e.name = cmdId;
        e.text = chunk;
        pushEvent(convId, e);
    }

    /** 终端执行结束（成功/失败均触发）：UI 自动关闭对应日志小卡 */
    public static void closeCommandLog(long convId, String cmdId, boolean ok) {
        if (convId <= 0 || cmdId == null) return;
        Models.Evt e = new Models.Evt();
        e.type = "cmd_closed";
        e.name = cmdId;
        e.success = ok;
        pushEvent(convId, e);
    }

    public static void start(Context c, long convId, EngineListener l) {
        final Context app = c.getApplicationContext();
        if (com.shuochen.util.CloudSync.isAiBlocked(app)) {
            String msg = com.shuochen.util.CloudSync.aiBlockedText(app);
            if (l != null) { l.onError(msg); l.onDone(); }
            return;
        }
        synchronized (JOBS) {
            SessionImpl ex = JOBS.get(convId);
            if (ex != null && !ex.closed) {
                // 同对话仍有任务在跑：避免重复请求，强停旧任务由新任务接管
                ex.abort();
            }
        }
        final SessionImpl session = new SessionImpl();
        session.app = app;
        session.convId = convId;
        session.listener = l;
        JOBS.put(convId, session);
        // 后台执行：任务期间拉起前台服务+唤醒锁，切后台不被系统杀，结束自动停
        TaskRunService.start(app);

        // 事件统一注入 convId，UI 侧按当前对话过滤；任务本身与 Activity 解耦继续执行。
        // 注意：转发目标必须捕获原始 listener（incoming），严禁再走 session.listener 间接寻址——
        // 该字段稍后会被赋值为 dispatched 自身，间接转发会形成 onEvent 无限递归（主线程
        // StackOverflowError 闪退，即"发送瞬间崩溃、重开可见消息"）。见 crash_1793429196135.log。
        final EngineListener incoming = l;
        final EngineListener dispatched = new EngineListener() {
            @Override public void onEvent(Models.Evt e) {
                // 用户已点暂停：后续流式片段/工具进度一律不再推到 UI，避免“停了还继续”
                if (session.stopped || session.aborted) return;
                e.convId = session.convId;
                if (incoming != null) incoming.onEvent(e);
                // 广播给跨端订阅者（软件端 UI / 网页端 SSE / QQ 等），深拷贝+异常隔离，不递归
                // done/error 也是 Evt（loop 里 evt(doneEv,l)），订阅端靠它完成收尾，必须广播
                broadcast(e, session.convId, incoming);
            }
            @Override public void onDone() {
                if (session.stopped || session.aborted) return;
                if (incoming != null) incoming.onDone();
            }
            @Override public void onError(String msg) {
                if (session.stopped || session.aborted) return;
                if (incoming != null) incoming.onError(msg);
            }
        };
        session.listener = dispatched;
        com.shuochen.util.AppLog.i("Engine", "start conv=" + convId + " model=" + Config.getModel(app)
                + " local=" + Config.isLocalMode(app) + " plugins="
                + com.shuochen.util.PlazaStore.enabledSkillIds(app));

        final String base = Config.getActiveBase(app);
        final String key = Config.getActiveKey(app);
        final String model = Config.getModel(app);
        String projTitle = "";
        try { projTitle = LocalStore.get(app).getConversationTitle(convId); } catch (Throwable ignored) { }
        if (projTitle == null || projTitle.trim().isEmpty() || "新对话".equals(projTitle.trim())) {
            projTitle = "对话 #" + convId;
        }
        com.shuochen.service.TaskRunService.update(app, projTitle.trim(),
                T.fmt(app, "task_model_detail", model == null || model.isEmpty() ? "auto" : model));
        final boolean localMode = Config.isLocalMode(app);
        if (!localMode && Config.isLocalModelEnabled(app)) {
            TaskRunService.stop(app);
            evt(err(busy("本地模型文件不存在或无法读取，请到「设置 → 本地模型（GGUF）」重新选择")), l);
            done(l);
            JOBS.remove(convId, session);
            return;
        }
        if (!localMode && (base == null || base.trim().isEmpty() || model == null || model.trim().isEmpty())) {
            TaskRunService.stop(app);
            evt(err(busy("请先在设置页配置接口地址、密钥与模型")), l);
            done(l);
            JOBS.remove(convId, session);
            return;
        }
        String url = base == null ? "" : base.trim();
        if (!url.isEmpty()) {
            if (url.endsWith("/")) url = url.substring(0, url.length() - 1);
            if (!url.endsWith("/chat/completions")) url = url + "/chat/completions";
        }
        final String endpoint = url;

        // 【修复·退出后AI回复整条消失】助手占位消息必须在任务一启动就落库，
        // 绝不能只等退后台 checkpoint()：生图过程中用户直接退出/强杀进程时根本来不及
        // checkpoint，DB 里便只有用户消息、AI 回复从未入库，重开自然整条消失。
        // 提前落库后，冷启动 markRunningAsInterrupted() 会把它标记为 interrupted，
        // 重开显示"生成被中断"而非凭空消失。checkpoint/saveAssistant 复用同一个 msgId。
        try {
            if (session.msgId <= 0) {
                session.msgId = LocalStore.get(app).insertAssistantPlaceholder(convId);
            }
        } catch (Exception ignored) {
        }

        // 聊天框直接生图：识别“画一张…”意图，配置了图片接口就直接出图；
        // 没配置就明确回复“你没有配置图片生成接口”，不把请求转给文本模型瞎编。
        new Thread(() -> {
            try {
                if (handleDirectImage(app, session, session.listener)) return;
                if (localMode) {
                    runLocalModel(app, session, session.listener);
                } else {
                    runRemoteChat(app, session, endpoint, key, model);
                }
            } catch (Throwable t) {
                if (session.aborted) return;
                if (session.stopped) {
                    finishEnd(session, app, session.curBuf == null ? "" : session.curBuf.toString(),
                            new ArrayList<Models.Seg>(), "interrupted");
                    done(session.listener);
                    return;
                }
                String msg = "本地引擎异常: " + (t.getMessage() == null ? t.getClass().getSimpleName() : t.getMessage());
                evt(err(busy(msg)), session.listener);
                finishEnd(session, app, busy(msg), new ArrayList<Models.Seg>(), "error");
                done(session.listener);
            }
        }, "local-engine-" + convId).start();
    }

    /** 远端对话主流程（原 start() 内联逻辑迁移为独立方法，供直接生图分支复用） */
    private static void runRemoteChat(Context app, SessionImpl session, String endpoint,
                                      String key, String model) {
        long convId = session.convId;
        EngineListener l = session.listener;
        try {
                List<Models.Msg> history = LocalStore.get(app).listMessages(convId);
                List<JsonObject> messages = new ArrayList<>();
                for (Models.Msg m : history) {
                    if ("user".equals(m.role) || "assistant".equals(m.role)) {
                        // 流式占位（running）不进入上下文，避免把空壳消息发给模型
                        if ("assistant".equals(m.role) && "running".equals(m.status)) continue;
                        messages.add(toApiMsg(m));
                    }
                }
                if (messages.isEmpty()) {
                    fail(l, "没有可发送的消息");
                    finishEnd(session, null, "", new ArrayList<Models.Seg>(), "interrupted");
                    return;
                }
                // 功能2-长上下文压缩：估算超阈值时自动把较早历史压成摘要（按设置项，默认 60% 阈值触发）
                messages = ContextCompressor.maybeCompact(app, convId, history, messages, endpoint, key, model);
                // 能力行为提示（system 消息置于最前）；个性化入口可自定义 AI 提示，追加在最前
                JsonObject sysCap = new JsonObject();
                sysCap.addProperty("role", "system");
                // 身份固定：不再读取可编辑的人格/自定义提示词，避免用户改掉开发者身份；
                // 但仍保留已启用插件的技能提示，避免“去个性化”把插件能力一起删掉。
                String skillsPrompt = com.shuochen.util.PlazaStore.buildSkillsPrompt(app);
                String accountCall = "【用户账号】账号名是「"
                        + com.shuochen.util.CloudSync.displayName(app)
                        + "」。和用户对话时可以用这个账号名称呼用户，但不要编造真实姓名。\n\n";
                String sysContent = accountCall + (skillsPrompt.isEmpty()
                        ? SYSTEM_CAPABILITIES
                        : skillsPrompt + "\n\n" + SYSTEM_CAPABILITIES);
                // 记忆库 + 知识库注入：取本轮最后一条用户输入作为知识检索词
                String lastUserText = "";
                for (int i = history.size() - 1; i >= 0; i--) {
                    Models.Msg hm = history.get(i);
                    if (hm != null && "user".equals(hm.role) && hm.content != null) {
                        lastUserText = hm.content;
                        break;
                    }
                }
                String injection = MemoryEngine.buildInjection(app, lastUserText);
                if (injection != null && !injection.isEmpty()) sysContent = sysContent + injection;
                sysCap.addProperty("content", sysContent);
                messages.add(0, sysCap);
                // 视觉模型启用时：图片消息先交给视觉模型识别为文字描述，再走主对话模型，
                // 兼容不支持图片输入的主模型；识别失败保留原消息，不阻塞主流程。
                visionEnrich(app, messages);
                JsonArray tools = loadTools(app);
                // 会话标题已在用户发送首条消息时由 SessionTitle 本地生成，
                // 不再额外注入 generate_title 工具：64 个原生工具 + 标题工具 = 65，
                // 正好超过部分 OpenAI 兼容接口 64 个 tools 的上限，会直接返回 HTTP 422。
                loop(app, convId, session, endpoint, key, model, messages, tools, session.listener);
        } catch (Exception e) {
            if (session.aborted) {
                finishEnd(session, null, null, new ArrayList<Models.Seg>(), null);
                return;
            }
            if (session.stopped) {
                finishEnd(session, app, session.curBuf == null ? "" : session.curBuf.toString(),
                        new ArrayList<Models.Seg>(), "interrupted");
                done(session.listener);
                return;
            }
            String msg = busy("本地引擎异常: " + (e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage()));
            fail(session.listener, msg);
            finishEnd(session, app, msg, new ArrayList<Models.Seg>(), "error");
        }
    }

    /** 统一的网络/接口失败尾注：所有对话与生图错误都带上这一句，便于用户判断是服务端问题 */
    private static String busy(String msg) {
        String base = msg == null ? "" : msg.trim();
        String tail = "完了，服务器繁忙中，请稍后再试";
        // 渠道/模型不可用不是“等一会儿就好”，直接告诉用户切换模型，避免反复重试同一个坏渠道
        if (base.contains("get_channel_failed") || base.contains("No available channel")) {
            tail = "当前模型渠道不可用。请点输入框左下角的模型胶囊，切换到另一个模型；"
                    + "如果所有模型都这样，请到「设置 → 配置模型」更新接口地址和密钥。";
        }
        if (base.contains(tail)) return base;
        return base.isEmpty() ? tail : base + "\n\n" + tail;
    }

    /** 聊天框里的生图意图（只认明确要画图的表达，避免把“看图/图片识别”误判） */
    private static boolean isImageRequest(String text) {
        return ImageGenUtil.isImageRequest(text);
    }

    private static String guessRatio(String text) {
        return ImageGenUtil.guessRatio(text);
    }

    /** 从工具原始参数里取比例，供生图进度卡先按正确画幅显示 */
    private static String imageRatioFromArgs(JsonObject args, String rawArg) {
        try {
            if (args != null && args.has("ratio")) {
                String r = ImageGenUtil.normalizeRatio(args.get("ratio").getAsString());
                if (r != null) return r;
            }
            String rr = lenientStringField(rawArg, "ratio");
            String r2 = ImageGenUtil.normalizeRatio(rr);
            if (r2 != null) return r2;
            if (args != null && args.has("prompt")) return ImageGenUtil.guessRatio(args.get("prompt").getAsString());
        } catch (Throwable ignored) {
        }
        return null;
    }

    /**
     * 直接生图分支：命中返回 true（本回合已处理完），未命中返回 false 继续走文本对话。
     * 未配置图片接口时给出固定提示，绝不把“画图”请求丢给文本模型胡编。
     */
    private static boolean handleDirectImage(Context c, SessionImpl session, EngineListener l) {
        List<Models.Msg> history = LocalStore.get(c).listMessages(session.convId);
        String lastUser = null;
        for (int i = history.size() - 1; i >= 0; i--) {
            Models.Msg m = history.get(i);
            if (m != null && "user".equals(m.role)) { lastUser = m.content; break; }
        }
        if (!isImageRequest(lastUser)) return false;

        if (Config.isImageBlocked(c)) {
            String msg = "图片生成已在设置里关闭。请到「设置 → 生图接口」重新打开。";
            evt(text(msg), l);
            finishEnd(session, c, msg, new ArrayList<Models.Seg>(), "done");
            doneEvt(l, session);
            return true;
        }

        final String ratio = guessRatio(lastUser);
        final String displayModel = Config.getImageDisplayName(c);
        Models.Evt prog = new Models.Evt();
        prog.type = "image_progress";
        prog.name = "generate_image";
        prog.percent = 5;
        prog.ratio = ratio;
        prog.model = displayModel;
        prog.stage = "准备生成";
        evt(prog, l);

        JsonObject args = new JsonObject();
        args.addProperty("prompt", lastUser);
        args.addProperty("ratio", ratio);
        args.addProperty("size", ImageGenUtil.apiSize(ratio));
        LocalTools.Result res;
        try {
            // 真实进度：5% 准备 → 18% 请求 → 58% 下载 → 78% 解码 → 88% 放大 → 96% 保存 → 100%
            LocalTools.setImageProgressListener((percent, stage) -> {
                Models.Evt pe = new Models.Evt();
                pe.type = "image_progress";
                pe.name = "generate_image";
                pe.percent = percent;
                pe.ratio = ratio;
                pe.model = displayModel;
                pe.stage = stage;
                evt(pe, l);
            });
            res = LocalTools.execute(c, session.convId, "generate_image", args);
        } catch (Throwable t) {
            res = new LocalTools.Result();
            res.ok = false;
            res.summary = "图片生成失败：" + (t.getMessage() == null ? t.getClass().getSimpleName() : t.getMessage());
        } finally {
            LocalTools.clearImageProgressListener();
        }
        boolean ok = res != null && res.ok;
        List<Models.Seg> segs = new ArrayList<>();
        if (ok) {
            Models.Seg seg = new Models.Seg();
            seg.type = "tool";
            seg.name = "generate_image";
            seg.success = true;
            seg.summary = res.summary;
            seg.path = res.path;
            seg.action = res.action;
            seg.ratio = ratio;
            seg.model = displayModel;
            seg.progress = 100;
            segs.add(seg);
            Models.Evt te = new Models.Evt();
            te.type = "tool";
            te.name = "generate_image";
            te.success = true;
            te.summary = seg.summary;
            te.path = seg.path;
            te.action = seg.action;
            te.ratio = ratio;
            te.model = displayModel;
            evt(te, l);
            boolean is8k = res.data != null && Boolean.TRUE.equals(res.data.get("eight_k"));
            String content = "已生成一张" + (is8k ? " 8K 级" : "") + "图片（" + ratio + " · " + displayModel
                    + "），点上方卡片即可查看原图或保存。";
            evt(text(content), l);
            finishEnd(session, c, content, segs, "done");
            doneEvt(l, session);
        } else {
            String reason = res == null ? "未知错误" : (res.summary == null ? "未知错误" : res.summary);
            // 不再套“服务器繁忙”：422 内容审核、接口配错、超时都要显示真实原因
            String msg = reason.startsWith("图片生成失败") ? reason : "图片生成失败：" + reason;
            evt(err(msg), l);
            finishEnd(session, c, msg, segs, "error");
            done(l);
        }
        return true;
    }

    /** 本地 GGUF 对话：不联网、不注入工具，纯文本流式输出 */
    private static void runLocalModel(Context c, SessionImpl session, EngineListener l) {
        try {
            if (!LocalGguf.isLoaded()) {
                Models.Evt ne = new Models.Evt();
                ne.type = "notice";
                ne.msg = "正在加载本地模型，首次加载可能需要几十秒…";
                evt(ne, l);
                boolean ok = LocalGguf.loadSync(c, Config.getLocalModelPath(c),
                        Config.getLocalCtx(c), Config.getLocalThreads(c));
                if (!ok) {
                    String msg = busy("本地模型加载失败：" + LocalGguf.getStatus());
                    evt(err(msg), l);
                    finishEnd(session, c, msg, new ArrayList<Models.Seg>(), "error");
                    done(l);
                    return;
                }
            }
            List<Models.Msg> history = LocalStore.get(c).listMessages(session.convId);
            String sys = com.shuochen.util.PlazaStore.buildSystemPrompt(c);
            if (sys == null || sys.trim().isEmpty()) {
                sys = DEVELOPER_IDENTITY + "你是 deepseek_feiwu_v1 内置的本地 AI 助手，运行在用户手机上，回答准确、简洁、直接。";
            }
            sys = "【用户账号】账号名是「" + com.shuochen.util.CloudSync.displayName(c)
                    + "」。和用户对话时可以用这个账号名称呼用户，但不要编造真实姓名。\n\n" + sys;
            String out = LocalGguf.generate(c, history, sys, 768, 0.7f, 0.9f, text -> {
                if (session.stopped || session.closed) return;
                session.curBuf.append(text);
                evt(text(text), l);
            });
            if (session.stopped) {
                String partial = session.curBuf == null ? "" : session.curBuf.toString();
                finishEnd(session, c, partial, new ArrayList<Models.Seg>(), "interrupted");
                done(l);
                return;
            }
            if (out == null || out.trim().isEmpty()) {
                String msg = busy("本地模型生成失败：" + LocalGguf.lastError());
                evt(err(msg), l);
                finishEnd(session, c, msg, new ArrayList<Models.Seg>(), "error");
                done(l);
                return;
            }
            finishEnd(session, c, out, new ArrayList<Models.Seg>(), "done");
            doneEvt(l, session);
        } catch (Throwable t) {
            if (session.stopped) {
                finishEnd(session, c, session.curBuf == null ? "" : session.curBuf.toString(),
                        new ArrayList<Models.Seg>(), "interrupted");
                done(l);
                return;
            }
            String msg = busy("本地模型异常：" + (t.getMessage() == null ? t.getClass().getSimpleName() : t.getMessage()));
            evt(err(msg), l);
            finishEnd(session, c, msg, new ArrayList<Models.Seg>(), "error");
            done(l);
        }
    }

    private static Models.Evt text(String s) {
        Models.Evt e = new Models.Evt();
        e.type = "text";
        e.text = s;
        return e;
    }

    private static void doneEvt(EngineListener l, SessionImpl session) {
        Models.Evt doneEv = new Models.Evt();
        doneEv.type = "done";
        doneEv.pointsCost = 0;
        doneEv.tokenUsed = session.usedTokens;
        evt(doneEv, l);
        done(l);
    }

    /** 是否还有未结束的任务（切回对话 / 防重复发送时检查） */
    public static boolean isRunning(long convId) {        SessionImpl s = JOBS.get(convId);
        return s != null && !s.closed;
    }

    /** UI 切走 / 应用退后台：只落盘当前进度，不终止任务 */
    public static void checkpoint(long convId) {
        SessionImpl s = JOBS.get(convId);
        if (s == null || s.aborted || s.closed) return;
        if (s.msgId <= 0) {
            try {
                s.msgId = LocalStore.get(s.app).insertAssistantPlaceholder(convId);
            } catch (Exception ignored) {
            }
        }
        if (s.msgId <= 0) return;
        StringBuilder cur = s.curBuf;
        try {
            // 只落正文/状态进度，绝不覆盖 tools：工具段（含生图本地 path）由 finishEnd 统一写入。
            // 旧实现传 buildSegJson(s,null) 会用"只有 reasoning、没有图片段"的 JSON 覆盖库，
            // 把已生成的图片 path 抹成空 → 切对话回来变占位且再也不会还原成图片。
            LocalStore.get(s.app).updateAssistantProgress(s.msgId,
                    cur == null ? "" : cur.toString(), "running");
        } catch (Exception ignored) {
        }
    }

    /** 强终止（重新生成前调用）：不保留内容 */
    public static void abort(long convId) {
        SessionImpl s = JOBS.get(convId);
        if (s != null) s.abort();
    }

    /** 用户主动停止：立即断开请求 / 取消本地推理，并把已生成内容按 interrupted 落库。 */
    public static void stop(long convId) {
        SessionImpl s = JOBS.get(convId);
        if (s != null) {
            s.stop();
            // 立即释放会话锁：即使某个工具卡在网络/终端里，用户也能马上发下一条或重新生成
            JOBS.remove(convId, s);
        }
        try { LocalGguf.cancel(); } catch (Throwable ignored) { }
        try { LocalTools.cancelCurrentTool(); } catch (Throwable ignored) { }
    }


    private static void loop(Context c, long convId, SessionImpl session, String endpoint, String key, String model,
                             List<JsonObject> messages, JsonArray tools, EngineListener l) throws Exception {
        int round = 0;
        boolean saved = false;
        List<Models.Seg> toolSegs = new ArrayList<>();

        while (!session.closed) {
            if (round >= MAX_TOOL_ROUNDS) {
                evt(err("工具调用轮次过多已停止"), l);
                finishEnd(session, c, session.curBuf == null ? "" : session.curBuf.toString(), toolSegs, "error");
                return;
            }
            JsonObject body = new JsonObject();
            body.addProperty("model", model);
            updateUsage(session, messages);
            JsonArray arr = new JsonArray();
            for (JsonObject m : messages) arr.add(m);
            body.add("messages", arr);
            if (tools != null && tools.size() > 0) body.add("tools", tools);
            body.addProperty("stream", true);
            Config.applyModelAdvanced(c, body, model);
            // 深度思考：按模型类型注入真实推理参数（不支持的模型不注入，避免 400）
            Config.applyThinking(c, body, model);

            com.shuochen.util.AppLog.i("Engine", "request round=" + round + " msgs=" + messages.size()
                    + " tools=" + (tools == null ? 0 : tools.size()) + " model=" + model);
            Request.Builder rb = new Request.Builder()
                    .url(endpoint)
                    .post(RequestBody.create(JSON, body.toString()));
            if (key != null && !key.trim().isEmpty()) rb.header("Authorization", "Bearer " + key.trim());
            Call call = HTTP.newCall(rb.build());
            session.call = call;

            StringBuilder content = new StringBuilder();
            session.curBuf = content;
            Map<Integer, ToolCallDelta> pending = new HashMap<>();

            try (Response resp = executeWithCompat(call, rb, body, tools, messages, model)) {
                com.shuochen.util.AppLog.i("Engine", "HTTP " + resp.code() + " round=" + round);
                if (session.closed) return;
                if (!resp.isSuccessful() || resp.body() == null) {
                    String errBody = readErrBody(resp);
                    String apiErr;
                    if (resp.code() == 422 && errBody != null
                            && (errBody.contains("content safety") || errBody.contains("内容安全"))) {
                        apiErr = "接口拒绝：内容安全审核未通过（422）。请换一种说法，或切换模型后再试。\n\n原始返回："
                                + (errBody.length() > 300 ? errBody.substring(0, 300) : errBody);
                    } else {
                        apiErr = busy("接口错误 " + resp.code() + "：" + errBody);
                    }
                    evt(err(apiErr), l);
                    // 把原报错作为正文落库，切换/重开后仍能显示红色报错
                    // 必须走 finishEnd：清理 JOBS（否则 isRunning 恒真，无法重新发送/重新生成）并停止前台服务
                    finishEnd(session, c, apiErr, toolSegs, "error");
                    done(l);
                    return;
                }
                BufferedReader br = new BufferedReader(new InputStreamReader(resp.body().byteStream(), StandardCharsets.UTF_8));
                String line;
                while (!session.closed && (line = br.readLine()) != null) {
                    line = line.trim();
                    if (line.isEmpty()) continue;
                    if (line.startsWith("data:")) line = line.substring(5).trim();
                    if (line.equals("[DONE]")) break;
                    JsonObject o;
                    try {
                        o = JsonParser.parseString(line).getAsJsonObject();
                    } catch (Exception ignored) {
                        continue;
                    }
                    if (o.has("error") && !o.get("error").isJsonNull()) {
                        String apiErr = busy(o.get("error").toString());
                        evt(err(apiErr), l);
                        // 流内错误必须结束本轮任务并清理 JOBS，否则 isRunning 恒真，
                        // 用户再次发送会被"正在生成中"拦截；原报错作为正文落库供重开展示。
                        finishEnd(session, c, apiErr, toolSegs, "error");
                        done(l);
                        return;
                    }
                    JsonElement ch = o.get("choices");
                    if (ch == null || !ch.isJsonArray() || ch.getAsJsonArray().size() == 0) continue;
                    JsonObject choice = ch.getAsJsonArray().get(0).getAsJsonObject();
                    JsonObject delta = choice.has("delta") ? choice.getAsJsonObject("delta") : new JsonObject();

                    if (delta.has("reasoning_content") && !delta.get("reasoning_content").isJsonNull()) {
                        String t = delta.get("reasoning_content").getAsString();
                        if (t != null && !t.isEmpty()) {
                            session.curReasoning.append(t);   // 累积，落库时持久化为 reasoning 段
                            Models.Evt ev = new Models.Evt();
                            ev.type = "reasoning";
                            ev.reasoning = t;
                            evt(ev, l);
                        }
                    }
                    if (delta.has("content") && !delta.get("content").isJsonNull()) {
                        String t = delta.get("content").getAsString();
                        if (t != null && !t.isEmpty()) {
                            content.append(t);
                            Models.Evt ev = new Models.Evt();
                            ev.type = "text";
                            ev.text = t;
                            evt(ev, l);
                        }
                    }
                    if (delta.has("tool_calls") && delta.get("tool_calls").isJsonArray()) {
                        for (JsonElement tcElem : delta.getAsJsonArray("tool_calls")) {
                            JsonObject tc = tcElem.getAsJsonObject();
                            int idx = tc.has("index") ? tc.get("index").getAsInt() : 0;
                            ToolCallDelta d = pending.get(idx);
                            if (d == null) {
                                d = new ToolCallDelta();
                                pending.put(idx, d);
                            }
                            if (tc.has("id") && !tc.get("id").isJsonNull()) d.id = tc.get("id").getAsString();
                            if (tc.has("type") && !tc.get("type").isJsonNull()) d.type = tc.get("type").getAsString();
                            if (tc.has("function")) {
                                JsonObject fn = tc.getAsJsonObject("function");
                                if (fn.has("name") && !fn.get("name").isJsonNull()) d.name += fn.get("name").getAsString();
                                if (fn.has("arguments") && !fn.get("arguments").isJsonNull()) d.arguments += fn.get("arguments").getAsString();
                            }
                        }
                    }
                    // 兼容旧式 function_call（部分 OpenAI 兼容端点仍用此格式，且 finish_reason=function_call）
                    if (delta.has("function_call") && !delta.get("function_call").isJsonNull()) {
                        JsonObject fn = delta.getAsJsonObject("function_call");
                        ToolCallDelta d = pending.get(0);
                        if (d == null) { d = new ToolCallDelta(); pending.put(0, d); }
                        if (d.id == null) d.id = "call_0";
                        if (fn.has("name") && !fn.get("name").isJsonNull()) d.name += fn.get("name").getAsString();
                        if (fn.has("arguments") && !fn.get("arguments").isJsonNull()) d.arguments += fn.get("arguments").getAsString();
                    }
                }
            } catch (Exception e) {
                if (session.closed) {
                    // 请求被中止：把已生成内容保留下来（气泡不丢）
                    finishEnd(session, c, session.curBuf == null ? "" : session.curBuf.toString(),
                            toolSegs, "interrupted");
                    return;
                }
                com.shuochen.util.AppLog.e("Engine", "request failed round=" + round, e);
                String netErr = busy("请求失败: " + (e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage()));
                evt(err(netErr), l);
                finishEnd(session, c, netErr, toolSegs, "error");
                return;
            }

            // 只要解析到有效的工具调用就派发，不再严格依赖 finish_reason。
            // 部分端点在返回 tool_calls 时 finish_reason 为 stop/空/function_call，
            // 旧逻辑因 toolMode 未置位而漏派发，表现为 AI 说"我现在就调用"却什么都没执行。
            if (hasValidToolCall(pending)) {
                // 组装 assistant 工具调用消息
                JsonObject asst = new JsonObject();
                asst.addProperty("role", "assistant");
                asst.addProperty("content", content.length() == 0 ? null : content.toString());
                JsonArray tcs = new JsonArray();
                List<Integer> idxs = new ArrayList<>(pending.keySet());
                idxs.sort(Comparator.naturalOrder());
                for (int idx : idxs) {
                    ToolCallDelta d = pending.get(idx);
                    JsonObject tc = new JsonObject();
                    tc.addProperty("id", d.id == null ? ("call_" + idx) : d.id);
                    tc.addProperty("type", d.type == null ? "function" : d.type);
                    JsonObject fn = new JsonObject();
                    fn.addProperty("name", d.name);
                    fn.addProperty("arguments", d.arguments == null ? "{}" : d.arguments);
                    tc.add("function", fn);
                    tcs.add(tc);
                }
                asst.add("tool_calls", tcs);
                messages.add(asst);

                for (int idx : idxs) {
                    if (session.closed) break;
                    ToolCallDelta d = pending.get(idx);
                    final String name = d.name == null ? "" : d.name;
                    if (name.isEmpty()) continue;
                    com.shuochen.util.AppLog.i("Engine", "tool_call " + name + " argsLen="
                            + (d.arguments == null ? 0 : d.arguments.length()));
                    com.shuochen.service.TaskRunService.update(c, T.fmt(c, "task_tool_title", name),
                            T.fmt(c, "task_tool_detail", name));
                    final boolean isImageTool = isImageToolName(name);
                    final String rawArg = d.arguments == null || d.arguments.isEmpty() ? "{}" : d.arguments.trim();

                    // 【修复·占位前置】只要识别到是生图工具，立刻发 image_progress 让 UI 建占位卡片。
                    // 绝不能等参数解析成功才发——长中文 prompt 的 JSON 一旦解析失败会走 argsBroken 的
                    // continue，占位就永远发不出去（用户看到的"没有任何占位图"）。比例从原始串宽松提取。
                    // 占位只发一次：分步绘制每个工具调用都会进到这里，
                    // 若每步都发 8% 会把上一步已推进的真实进度打回起点。
                    if (isImageTool && !session.imagePlaceholderSent) {
                        Models.Evt prog = new Models.Evt();
                        prog.type = "image_progress";
                        prog.name = "generate_image";
                        prog.percent = 5;
                        prog.model = Config.getImageDisplayName(c);
                        prog.stage = "准备生成";
                        String rr = lenientStringField(rawArg, "ratio");
                        if (rr != null && !rr.isEmpty()) prog.ratio = rr;
                        session.imagePlaceholderSent = true;
                        evt(prog, l);
                    }

                    // 【修复·通用宽松解析】模型常把长中文 prompt / 命令 / 文件内容里的引号、
                    // 换行直接写进 JSON，甚至包 ```json 围栏或补说明文字，严格 JsonParser 会抛异常
                    // → 旧逻辑直接判 argsBroken、工具"说调用却没执行"。这里统一走多级宽松解析，
                    // 覆盖所有工具（不只生图），实在修不了才走下面的 argsBroken 重试兜底。
                    JsonObject argsObj = parseToolArguments(rawArg);
                    boolean argsBroken = (argsObj == null);
                    if (argsObj == null) argsObj = new JsonObject();
                    // 【修复·宽松容错】生图参数：模型常把长中文 prompt 里的引号/换行写进 JSON 导致解析失败。
                    // 不再直接判 broken 反复重试（既无占位又拖到轮次耗尽报"抱歉"），而是正则提取
                    // prompt/ratio 后继续执行生图，让生图真正跑起来。
                    if (argsBroken && isImageTool) {
                        String p = lenientStringField(rawArg, "prompt");
                        if (p == null || p.isEmpty()) p = lenientStringField(rawArg, "text");
                        if (p != null && !p.isEmpty()) {
                            argsObj.addProperty("prompt", p);
                            String rr = lenientStringField(rawArg, "ratio");
                            if (rr != null && !rr.isEmpty()) argsObj.addProperty("ratio", rr);
                            argsBroken = false;
                        }
                    }
                    // 参数不是合法 JSON：回写明确错误让模型纠正重试，而不是拿空 {} 静默执行导致"调用了却没效果"
                    if (argsBroken) {
                        // 这是可恢复的中间状态（发完即 continue 让模型重试，任务并未失败），
                        // 绝不能发成 error 终态：否则 UI 会 finishAssistant("error") 弹"暂时无法响应"，
                        // 而后台其实还在继续重试——正是用户看到的"报错但仍在干活"。
                        // 改为 notice 非终态事件：UI 只弹一个不打断流程的轻提示，不停止处理态。
                        Models.Evt pe = new Models.Evt();
                        pe.type = "notice";
                        pe.msg = "工具 " + name + " 参数格式错误，正在自动重试";
                        evt(pe, l);
                        JsonObject badArgsMsg = new JsonObject();
                        badArgsMsg.addProperty("role", "tool");
                        badArgsMsg.addProperty("tool_call_id", d.id == null ? ("call_" + idx) : d.id);
                        JsonObject bad = new JsonObject();
                        bad.addProperty("ok", false);
                        bad.addProperty("error", "arguments 不是合法的 JSON 对象，请重新输出该工具调用，确保 arguments 为完整 JSON。原始内容：" +
                                (d.arguments == null ? "" : d.arguments.substring(0, Math.min(500, d.arguments.length()))));
                        badArgsMsg.addProperty("content", bad.toString());
                        messages.add(badArgsMsg);
                        continue;
                    }
                    // 隐藏标题工具：从 AI 返回的工具参数 title 取 8 字标题，改名会话，不展示不落段
                    if ("generate_title".equals(name)) {
                        String t = argsObj.has("title") ? argsObj.get("title").getAsString() : "";
                        String title = cleanTitle(t);
                        if (title != null) {
                            try {
                                LocalStore.get(c).renameConversation(session.convId, title);
                            } catch (Exception ignored) {
                            }
                        }
                        JsonObject titleToolMsg = new JsonObject();
                        titleToolMsg.addProperty("role", "tool");
                        titleToolMsg.addProperty("tool_call_id", d.id == null ? ("call_" + idx) : d.id);
                        titleToolMsg.addProperty("content", "{\"ok\":true,\"summary\":\"标题已设置\"}");
                        messages.add(titleToolMsg);
                        continue;
                    }
                    // 【修复·异常隔离】单个工具执行抛异常不得冒泡到 loop 外层 catch——
                    // 那会触发 fail() 发 error 终态，令 UI finishAssistant("error") 弹"抱歉"，
                    // 即便此刻生图占位卡片正在显示也会被终态覆盖。异常一律转成该工具的失败结果，
                    // 交给模型继续下一轮，回合本身不终结。
                    LocalTools.Result res;
                    // 本地生图（local_image）会调用推理模型生成 SVG：注入重试提示回调，
                    // 把"接口报错、5 秒后重试第 N/5 次"以 notice 轻提示送到聊天界面，不打断处理态。
                    final boolean localSvgTool = "local_image".equals(name) || "draw_image".equals(name)
                            || "本地生图".equals(name);
                    if (localSvgTool) {
                        LocalImageGenerator.setRetryNotifier((attempt, max, reason) -> {
                            Models.Evt ne = new Models.Evt();
                            ne.type = "notice";
                            ne.msg = "本地生图接口报错，5 秒后自动重试（第 " + attempt + "/" + max + " 次）";
                            evt(ne, l);
                        });
                    }
                    if (isImageTool) {
                        final String ratioNow = imageRatioFromArgs(argsObj, rawArg);
                        final String modelNow = Config.getImageDisplayName(c);
                        LocalTools.setImageProgressListener((percent, stage) -> {
                            Models.Evt pe = new Models.Evt();
                            pe.type = "image_progress";
                            pe.name = "generate_image";
                            pe.percent = percent;
                            pe.ratio = ratioNow;
                            pe.model = modelNow;
                            pe.stage = stage;
                            evt(pe, l);
                        });
                    }
                    try {
                        if (McpBridge.isMcpTool(name)) {
                            // MCP 远端工具：名称形如 mcp_{serverId}_{toolName}，经 McpBridge 桥接到远端执行
                            res = McpBridge.execute(c, name, argsObj);
                        } else if ("parallel_execute".equals(name)) {
                            // 功能3-多 Agent 子任务并行拆分：不占主工具循环，子任务各自独立会话执行
                            JsonArray subs = argsObj.has("subtasks") && argsObj.get("subtasks").isJsonArray()
                                    ? argsObj.getAsJsonArray("subtasks") : new JsonArray();
                            int maxPar = 3;
                            try {
                                if (argsObj.has("max_parallel")) maxPar = argsObj.get("max_parallel").getAsInt();
                            } catch (Exception ignored) {
                            }
                            String plSummary = TaskPlanner.runParallel(c, session.convId, endpoint, key, model, subs, maxPar);
                            res = new LocalTools.Result();
                            res.ok = true;
                            res.summary = "并行子任务执行完成（共 " + subs.size() + " 个）";
                            res.data.put("results", plSummary);
                        } else {
                            res = LocalTools.execute(c, session.convId, name, argsObj);
                        }
                    } catch (Throwable tex) {
                        res = new LocalTools.Result();
                        res.ok = false;
                        String em = tex.getMessage() == null ? tex.getClass().getSimpleName() : tex.getMessage();
                        res.summary = "工具 " + name + " 执行异常：" + em;
                        res.error = res.summary;
                    } finally {
                        if (isImageTool) LocalTools.clearImageProgressListener();
                    }
                    boolean ok = res != null && res.ok;
                    com.shuochen.service.TaskRunService.update(c, "工具 · " + name,
                            (ok ? "完成 · " : "失败 · ") + (res == null || res.summary == null ? "" : res.summary));
                    // 生图失败保留真实原因（422 内容审核/接口配置/超时），不要统一糊成“服务器繁忙”

                    // 【本地生图·推理模型 API 重试耗尽】调用推理模型生成 SVG 的接口报错，
                    // 本地已自动重试 5 次（每次间隔 5 秒）仍失败：直接以 error 终态输出「原报错」
                    // （红色 errorTag + 落库），不再把失败回写给模型让它继续瞎编。
                    if (res != null && res.data != null && Boolean.TRUE.equals(res.data.get("fatal"))) {
                        String fatalMsg = String.valueOf(res.data.get("fatal_msg"));
                        if (fatalMsg == null || fatalMsg.isEmpty() || "null".equals(fatalMsg))
                            fatalMsg = "本地生图失败（推理模型接口报错，已重试 5 次）";
                        evt(err(fatalMsg), l);
                        finishEnd(session, c, fatalMsg, toolSegs, "error");
                        done(l);
                        return;
                    }

                    Models.Seg seg = new Models.Seg();
                    seg.type = "tool";
                    // 生图类工具统一用 generate_image 作为展示名，复用图片卡片渲染与进度占位
                    seg.name = isImageTool ? "generate_image" : name;
                    seg.success = ok;
                    seg.summary = res != null ? res.summary : "";
                    seg.path = res != null ? res.path : null;
                    seg.action = res != null ? res.action : null;
                    if (isImageTool) {
                        String ratioV = lenientStringField(rawArg, "ratio");
                        if (ratioV == null || ratioV.isEmpty()) {
                            try { if (argsObj.has("ratio")) ratioV = argsObj.get("ratio").getAsString(); } catch (Throwable ignored) {}
                        }
                        if (ratioV != null && !ratioV.isEmpty()) seg.ratio = ratioV;
                        seg.model = Config.getImageDisplayName(c);
                    }

                    // 【真实进度】分步绘图每一步的工具返回都带 progress(0-100)，
                    // 在 tool 结果事件之前推出，让 UI 先把进度条推到新值再决定显示成品卡片。
                    if (isImageTool && res != null && res.data != null) {
                        Object pv = res.data.get("progress");
                        if (pv != null) {
                            try {
                                int pp = Integer.parseInt(String.valueOf(pv));
                                Models.Evt pe = new Models.Evt();
                                pe.type = "image_progress";
                                pe.name = "generate_image";
                                pe.percent = pp;
                                if (seg.ratio != null && !seg.ratio.isEmpty()) pe.ratio = seg.ratio;
                                pe.model = seg.model;
                                evt(pe, l);
                            } catch (Throwable ignored) {
                            }
                        }
                    }

                    Models.Evt ev = new Models.Evt();
                    ev.type = "tool";
                    ev.name = isImageTool ? "generate_image" : name;
                    ev.success = ok;
                    ev.summary = seg.summary;
                    ev.path = seg.path;
                    ev.action = seg.action;
                    ev.ratio = seg.ratio;
                    ev.model = seg.model;
                    // 分步绘图的中间步骤（建画布 / 逐层绘制）只推真实进度，不推 tool 段：
                    // 否则 appendTool 每次都走 renderSegs -> removeAllViews 重建占位卡片，
                    // 彩色流光与白色扫光每步都被打断（正是"占位有文本但没动画"的体验）。
                    // 工具结果仍照常回写 messages 给模型继续推理，只是 UI 不展示中间步骤。
                    boolean intermediateDraw = "image_canvas".equals(name) || "image_draw".equals(name);
                    if (!intermediateDraw) {
                        evt(ev, l);
                        toolSegs.add(seg);
                    }

                    JsonObject toolMsg = new JsonObject();
                    toolMsg.addProperty("role", "tool");
                    toolMsg.addProperty("tool_call_id", d.id == null ? ("call_" + idx) : d.id);
                    JsonObject toolContent = new JsonObject();
                    toolContent.addProperty("ok", ok);
                    toolContent.addProperty("summary", seg.summary == null ? "" : seg.summary);
                    if (seg.path != null) toolContent.addProperty("path", seg.path);
                    if (seg.action != null) toolContent.addProperty("action", seg.action);
                    if (!ok) toolContent.addProperty("error", res == null ? "执行失败" : res.error);
                    // 回传工具真实输出数据（shell stdout、文件内容、目录列表、网络正文等），
                    // 防止模型只看到 summary 固定文案而拿不到执行结果
                    if (res != null && res.data != null && !res.data.isEmpty()) {
                        JsonObject real = new JsonObject();
                        for (Map.Entry<String, Object> en : res.data.entrySet()) {
                            String s = en.getValue() == null ? "" : String.valueOf(en.getValue());
                            if (s.length() > 12000) s = s.substring(0, 12000) + "\n…(输出过长已截断)";
                            real.addProperty(en.getKey(), s);
                        }
                        toolContent.add("data", real);
                    }
                    toolMsg.addProperty("content", toolContent.toString());
                    messages.add(toolMsg);
                }
                round++;
                continue;
            }

            // 正常结束
            finishEnd(session, c, content.toString(), toolSegs, "done");
            // 任务完成提醒：受"任务完成后通知"开关控制（取会话标题，不含括号）
            try {
                if (com.shuochen.util.Config.isNotifyTaskDone(c)) {
                    String convTitle = LocalStore.get(c).getConversationTitle(session.convId);
                    Notifier.notifyTaskDone(c, convTitle);
                }
            } catch (Exception ignored) {
            }
            // 记录 token 用量统计（数据统计页）
            try {
                int inputTok = session.usedTokens;
                int outputTok = estTokens(content.toString());
                int reasonTok = 0;
                if (session.curReasoning != null) reasonTok = estTokens(session.curReasoning.toString());
                long dur = Math.max(0, System.currentTimeMillis() - session.startedAt);
                LocalStore.get(c).recordTokenUsage(session.convId, inputTok, outputTok, reasonTok, dur);
            } catch (Exception ignored) {
            }
            Models.Evt doneEv = new Models.Evt();
            doneEv.type = "done";
            doneEv.pointsCost = 0;
            doneEv.tokenUsed = session.usedTokens + estTokens(content.toString());
            evt(doneEv, l);
            done(l);
            saved = true;
            return;
        }
        if (!saved) {
            finishEnd(session, c, session.curBuf == null ? "" : session.curBuf.toString(),
                    toolSegs, "interrupted");
            done(l);
        }
    }

    // ---------- 工具函数 ----------

    /** 按发送的 messages 估算上下文 tokens 并刷新会话级 usedTokens。 */
    private static void updateUsage(SessionImpl session, List<JsonObject> messages) {
        int t = 0;
        for (JsonObject m : messages) t += estTokens(m);
        session.usedTokens = t;
    }

    /** 估算一段纯文本 tokens：英文约 4 字符/token，中文约 1 字/token。 */
    private static int estTokens(String s) {
        if (s == null || s.isEmpty()) return 0;
        int ascii = 0, non = 0;
        for (int i = 0; i < s.length(); i++) {
            if (s.charAt(i) < 128) ascii++; else non++;
        }
        return ascii / 4 + non;
    }

    /** 估算一条消息的 token：英文约 4 字符/token，中文约 1 字/token。 */
    private static int estTokens(JsonObject m) {
        String s = (m.get("content") == null || m.get("content").isJsonNull())
                ? "" : m.get("content").toString();
        int ascii = 0, non = 0;
        for (int i = 0; i < s.length(); i++) {
            if (s.charAt(i) < 128) ascii++; else non++;
        }
        return ascii / 4 + non + 8; // +8 近似 role 与消息头开销
    }

    /** 把历史里的图片统一成服务端能接受的 data URL。
     *  旧记录可能存了裸 base64、file:// 路径、甚至 data URL 里又套了一层 data URL，
     *  这些都会让服务端报 400 Invalid base64 image_url；无法还原的直接跳过图片，只发文字。 */
    private static String normalizeImageUrl(String raw) {
        String img = raw == null ? "" : raw.trim();
        if (img.isEmpty()) return null;
        if (img.startsWith("http://") || img.startsWith("https://")) return img;
        String mime = "image/jpeg";
        String b64 = img;
        if (img.startsWith("data:")) {
            int comma = img.indexOf(',');
            if (comma < 0) return null;
            String meta = img.substring(5, comma).toLowerCase();
            if (!meta.contains(";base64")) return null;
            if (meta.startsWith("image/png")) mime = "image/png";
            else if (meta.startsWith("image/webp")) mime = "image/webp";
            else if (meta.startsWith("image/gif")) mime = "image/gif";
            b64 = img.substring(comma + 1);
        } else if (img.startsWith("file:") || img.startsWith("/") || img.contains(":\\")) {
            return null; // 历史里只剩本机路径，无法在请求里还原
        }
        b64 = b64.trim().replaceAll("\\s", "");
        int nested = b64.indexOf("data:");
        if (nested >= 0) {
            int c = b64.indexOf(',', nested);
            if (c > 0) b64 = b64.substring(c + 1);
        }
        if (b64.length() < 32) return null;
        try {
            byte[] bytes = Base64.decode(b64, Base64.DEFAULT);
            if (bytes.length < 32 || bytes.length > 6 * 1024 * 1024) return null;
        } catch (Throwable e) {
            return null;
        }
        return "data:" + mime + ";base64," + b64;
    }

    private static JsonObject toApiMsg(Models.Msg m) {
        JsonObject msg = new JsonObject();
        msg.addProperty("role", m.role);
        String safeImage = "user".equals(m.role) ? normalizeImageUrl(m.image) : null;
        if (safeImage != null) {
            JsonArray parts = new JsonArray();
            JsonObject p1 = new JsonObject();
            p1.addProperty("type", "text");
            p1.addProperty("text", m.content == null ? "" : m.content);
            parts.add(p1);
            JsonObject p2 = new JsonObject();
            p2.addProperty("type", "image_url");
            JsonObject u = new JsonObject();
            u.addProperty("url", safeImage);
            p2.add("image_url", u);
            parts.add(p2);
            msg.add("content", parts);
        } else {
            msg.addProperty("content", m.content == null ? "" : m.content);
        }
        return msg;
    }

    // ==================== 视觉模型（可选） ====================

    /** 启用视觉模型时，把消息列表中的图片内容识别为文字描述并替换（不落库）。
     *  识别失败保留原图片消息，不阻塞主流程。 */
    private static void visionEnrich(Context c, List<JsonObject> messages) {
        if (!Config.isVisionEnabled(c)) return;
        final String base = Config.getVisionBase(c);
        final String model = Config.getVisionModel(c);
        final String key = Config.getVisionKey(c);
        if (base == null || base.trim().isEmpty() || model == null || model.trim().isEmpty()) return;
        for (JsonObject m : messages) {
            try {
                if (!"user".equals(m.get("role").getAsString())) continue;
                if (!(m.get("content") instanceof JsonArray)) continue;
                JsonArray parts = m.getAsJsonArray("content");
                String text = null;
                String imgUrl = null;
                for (JsonElement pe : parts) {
                    JsonObject p = pe.getAsJsonObject();
                    String type = p.has("type") ? p.get("type").getAsString() : "";
                    if ("text".equals(type)) {
                        text = p.has("text") ? p.get("text").getAsString() : "";
                    } else if ("image_url".equals(type)) {
                        JsonObject u = p.getAsJsonObject("image_url");
                        if (u != null && u.has("url")) imgUrl = u.get("url").getAsString();
                    }
                }
                if (imgUrl == null) continue;
                String desc = visionDescribe(c, base, key, model, text, imgUrl);
                if (desc == null) continue;
                StringBuilder sb = new StringBuilder();
                if (text != null && !text.isEmpty()) sb.append(text);
                sb.append("\n\n〔图片识别内容〕").append(desc.trim());
                m.addProperty("content", sb.toString());
            } catch (Exception ignored) {
            }
        }
    }

    private static String visionDescribe(Context c, String base, String key, String model, String text, String imgUrl) {
        try {
            String url = base.trim();
            if (url.endsWith("/")) url = url.substring(0, url.length() - 1);
            if (!url.endsWith("/chat/completions")) url += "/chat/completions";
            JsonObject body = new JsonObject();
            body.addProperty("model", model);
            JsonArray arr = new JsonArray();
            JsonObject msg = new JsonObject();
            msg.addProperty("role", "user");
            JsonArray parts = new JsonArray();
            JsonObject t = new JsonObject();
            t.addProperty("type", "text");
            t.addProperty("text", (text == null || text.isEmpty())
                    ? "请描述这张图片的内容，尽量详细准确，供后续模型参考。"
                    : text);
            parts.add(t);
            JsonObject im = new JsonObject();
            im.addProperty("type", "image_url");
            JsonObject u = new JsonObject();
            u.addProperty("url", imgUrl);
            im.add("image_url", u);
            parts.add(im);
            msg.add("content", parts);
            arr.add(msg);
            body.add("messages", arr);
            body.addProperty("stream", false);
            Config.applyAdvanced(c, body, "vision");
            Request.Builder rb = new Request.Builder()
                    .url(url)
                    .post(RequestBody.create(JSON, body.toString()));
            if (key != null && !key.trim().isEmpty()) rb.header("Authorization", "Bearer " + key.trim());
            try (Response resp = HTTP.newCall(rb.build()).execute()) {
                String s = resp.body() != null ? resp.body().string() : "";
                if (!resp.isSuccessful()) return null;
                JsonObject o = JsonParser.parseString(s).getAsJsonObject();
                if (!o.has("choices") || o.getAsJsonArray("choices").size() == 0) return null;
                JsonObject message = o.getAsJsonArray("choices").get(0).getAsJsonObject().getAsJsonObject("message");
                JsonElement contentEl = message == null ? null : message.get("content");
                if (contentEl == null || contentEl.isJsonNull()) return null;
                return contentEl.getAsString();
            }
        } catch (Exception e) {
            return null;
        }
    }


    /** 首次对话注入的隐藏标题工具：AI 以工具参数（title）返回 8 字标题，不落 UI、不占消息段 */
    private static JsonObject titleTool() {
        JsonObject fn = new JsonObject();
        fn.addProperty("type", "function");
        JsonObject f = new JsonObject();
        f.addProperty("name", "generate_title");
        f.addProperty("description", "为本次对话生成一个八个字的标题（8 个汉字以内，不含标点符号）。仅当对话刚刚开始、需要设定标题时调用一次，不要修改已有标题。");
        JsonObject params = new JsonObject();
        params.addProperty("type", "object");
        JsonObject props = new JsonObject();
        JsonObject title = new JsonObject();
        title.addProperty("type", "string");
        title.addProperty("description", "八个字以内的对话标题");
        props.add("title", title);
        params.add("properties", props);
        JsonArray req = new JsonArray();
        req.add("title");
        params.add("required", req);
        f.add("parameters", params);
        fn.add("function", f);
        return fn;
    }

    /** 清洗标题：去首尾引号/空白/括号，最多保留 8 个字符 */
    private static String cleanTitle(String raw) {
        if (raw == null) return null;
        String t = raw.replaceFirst("^[\\s\"“”'‘’\\[\\]【】{}()（）]+", "")
                      .replaceFirst("[\\s\"“”'‘’\\[\\]【】{}()（）]+$", "")
                      .trim();
        if (t.isEmpty()) return null;
        int[] cps = t.codePoints().limit(8).toArray();
        return new String(cps, 0, cps.length);
    }

    private static JsonArray loadTools(Context c) {
        JsonArray arr = new JsonArray();
        try {
            byte[] buf;
            try (java.io.InputStream in = c.getResources().openRawResource(com.shuochen.R.raw.tools)) {
                buf = new byte[in.available()];
                int off = 0;
                while (off < buf.length) {
                    int n = in.read(buf, off, buf.length - off);
                    if (n < 0) break;
                    off += n;
                }
            }
            JsonElement e = JsonParser.parseString(new String(buf, 0, buf.length, java.nio.charset.StandardCharsets.UTF_8));
            if (e.isJsonArray()) arr = e.getAsJsonArray();
        } catch (Exception ignored) {
        }
        // 过滤用户禁用的本地工具（工具管理页关闭的条目不再注入给模型）
        // 同时：生图模型未启用时，不把云端生图工具 generate_image 注入给模型，
        // 避免模型看到并尝试调用一个当前不可用的工具（此时仅保留本地生图 local_image）。
        try {
            boolean imageEnabled = !com.shuochen.util.Config.isImageBlocked(c);
            JsonArray kept = new JsonArray();
            for (JsonElement te : arr) {
                if (!te.isJsonObject()) continue;
                String name = te.getAsJsonObject().has("function")
                        && te.getAsJsonObject().get("function").isJsonObject()
                        ? (te.getAsJsonObject().getAsJsonObject("function").has("name")
                        ? te.getAsJsonObject().getAsJsonObject("function").get("name").getAsString() : "")
                        : "";
                if (!imageEnabled && "generate_image".equals(name)) continue;
                if (!com.shuochen.util.Config.isToolDisabled(c, name)) kept.add(te);
            }
            arr = kept;
        } catch (Exception ignored) {
        }
        // 合并启用中的 MCP server 工具：工具名加 "mcp_{serverId}_" 前缀，
        // 描述标注来源服务，参数按 OpenAI function 格式重映射。
        try {
            java.util.List<com.shuochen.util.McpStore.Server> servers = com.shuochen.util.McpStore.enabledList(c);
            for (com.shuochen.util.McpStore.Server s : servers) {
                try {
                    JsonElement e = JsonParser.parseString(s.toolsJson == null ? "[]" : s.toolsJson);
                    if (!e.isJsonArray()) continue;
                    for (JsonElement te : e.getAsJsonArray()) {
                        if (!te.isJsonObject()) continue;
                        JsonObject t = te.getAsJsonObject();
                        String tn = t.has("name") ? t.get("name").getAsString() : "";
                        if (tn.isEmpty()) continue;
                        StringBuilder clean = new StringBuilder();
                        for (int i = 0; i < tn.length(); i++) {
                            char ch = tn.charAt(i);
                            if ((ch >= 'a' && ch <= 'z') || (ch >= 'A' && ch <= 'Z')
                                    || (ch >= '0' && ch <= '9') || ch == '_' || ch == '-') {
                                clean.append(ch);
                            } else {
                                clean.append('_');
                            }
                        }
                        if (clean.toString().isEmpty()) continue;
                        JsonObject f = new JsonObject();
                        f.addProperty("type", "function");
                        JsonObject fn = new JsonObject();
                        fn.addProperty("name", "mcp_" + s.id + "_" + clean);
                        String desc = t.has("description") && !t.get("description").isJsonNull()
                                ? t.get("description").getAsString() : tn;
                        desc = desc + "\n\n[来自 MCP 服务：" + s.name + "（" + s.protocol + "）]";
                        fn.addProperty("description", desc);
                        JsonObject params = new JsonObject();
                        params.addProperty("type", "object");
                        // MCP 标准字段是 inputSchema（camelCase）；部分旧服务用 input_schema
                        JsonObject schema = null;
                        if (t.has("inputSchema") && t.get("inputSchema").isJsonObject()) {
                            schema = t.getAsJsonObject("inputSchema");
                        } else if (t.has("input_schema") && t.get("input_schema").isJsonObject()) {
                            schema = t.getAsJsonObject("input_schema");
                        }
                        if (schema != null) {
                            if (schema.has("properties")) params.add("properties", schema.get("properties"));
                            if (schema.has("required")) params.add("required", schema.get("required"));
                        }
                        fn.add("parameters", params);
                        f.add("function", fn);
                        arr.add(f);
                    }
                } catch (Exception ignored) {
                }
            }
        } catch (Exception ignored) {
        }
        return arr;
    }


    private static void finishEnd(SessionImpl session, Context c, String content,
                                  List<Models.Seg> toolSegs, String status) {
        if (session.aborted) {
            TaskRunService.stop(c != null ? c : session.app);
            return;               // 强终止：不落盘
        }
        TaskRunService.stop(c != null ? c : session.app); // 任务结束：停后台前台服务与唤醒锁
        synchronized (JOBS) {
            if (JOBS.get(session.convId) == session) JOBS.remove(session.convId, session);
        }
        saveAssistant(status == null ? null : c, session, content, toolSegs, status);
    }

    /** 组装消息段落 JSON：思考内容（reasoning 段优先）+ 工具段；无任何段时返回 null */
    private static JsonArray buildSegJson(SessionImpl session, List<Models.Seg> toolSegs) {
        JsonArray segArr = new JsonArray();
        String reason = session.curReasoning == null ? "" : session.curReasoning.toString();
        if (reason.length() > 0) {
            JsonObject r = new JsonObject();
            r.addProperty("type", "reasoning");
            r.addProperty("text", reason);
            segArr.add(r);
        }
        if (toolSegs != null) {
            for (Models.Seg s : toolSegs) {
                JsonObject o = new JsonObject();
                o.addProperty("type", "tool");
                o.addProperty("name", s.name);
                o.addProperty("success", s.success);
                o.addProperty("summary", s.summary == null ? "" : s.summary);
                if (s.path != null) o.addProperty("path", s.path);
                if (s.action != null) o.addProperty("action", s.action);
                if (s.ratio != null && !s.ratio.isEmpty()) o.addProperty("ratio", s.ratio);
                if (s.model != null && !s.model.isEmpty()) o.addProperty("model", s.model);
                segArr.add(o);
            }
        }
        return segArr.size() == 0 ? null : segArr;
    }

    /** 写库：优先更新占位消息（msgId），否则新建；状态由调用方指定 */
    private static void saveAssistant(Context c, SessionImpl session, String content,
                                      List<Models.Seg> toolSegs, String status) {
        try {
            if (session.aborted) return;
            if (c == null) return;
            JsonArray segArr = buildSegJson(session, toolSegs);
            LocalStore st = LocalStore.get(c);
            long msgId = session.msgId;
            if (msgId <= 0) msgId = st.findRunningAssistant(session.convId);
            if (msgId > 0) {
                session.msgId = msgId;
                st.updateAssistantMessage(msgId,
                        content == null ? "" : content, segArr,
                        status == null ? "done" : status);
            } else {
                session.msgId = st.insertAssistantMessage(session.convId,
                        content == null ? "" : content, segArr,
                        status == null ? "done" : status);
            }
            // 跨端同步：AI 回复已落库，通知其它订阅端刷新会话列表与历史
            notifyDataChanged(session.convId);
            // 记忆库：对话正常结束后异步抽取值得长期记住的事实（失败静默，不影响主流程）
            if (status == null || "done".equals(status)) {
                try {
                    String lastUser = "";
                    List<Models.Msg> hs = st.listMessages(session.convId);
                    for (int i = hs.size() - 1; i >= 0; i--) {
                        Models.Msg hm = hs.get(i);
                        if (hm != null && "user".equals(hm.role) && hm.content != null) {
                            lastUser = hm.content; break;
                        }
                    }
                    String base = com.shuochen.util.Config.getActiveBase(c);
                    String key = com.shuochen.util.Config.getActiveKey(c);
                    String model = com.shuochen.util.Config.getModel(c);
                    String url = base == null ? "" : base.trim();
                    if (url.endsWith("/")) url = url.substring(0, url.length() - 1);
                    if (!url.endsWith("/chat/completions")) url = url + "/chat/completions";
                    MemoryEngine.autoExtractAsync(c, session.convId, lastUser,
                            content == null ? "" : content, url, key, model);
                } catch (Throwable ignored) { }
            }
        } catch (Exception ignored) {
        }
    }

    /**
     * 422 兼容：部分 OpenAI 兼容网关限制 tools 数量（常见 64）或对完整工具集报参数不可处理。
     * 第一次原样请求；422 时自动裁剪到核心 32 个工具重试；仍 422 则去掉 tools 用普通对话兜底。
     * 这里不吞错：每次 422 的响应体都会写日志，最终仍失败就按原错误返回。
     */
    private static Response executeWithCompat(Call first, Request.Builder rb, JsonObject body,
                                             JsonArray tools, List<JsonObject> messages,
                                             String originalModel) throws Exception {
        Response r = first.execute();
        if (r.code() != 422 || tools == null || tools.size() == 0) return r;
        String err1 = readErrBody(r);
        com.shuochen.util.AppLog.e("Engine", "HTTP 422 原始响应=" + err1
                + " tools=" + tools.size());
        r.close();

        String userText = lastUserText(messages);
        JsonObject retry = body.deepCopy();
        retry.add("tools", compactTools(tools, userText));
        com.shuochen.util.AppLog.i("Engine", "422 重试：裁剪工具到 "
                + retry.getAsJsonArray("tools").size());
        r = HTTP.newCall(rb.build()).execute();
        if (r.code() != 422) return r;
        String err2 = readErrBody(r);
        com.shuochen.util.AppLog.e("Engine", "HTTP 422 裁剪后仍失败=" + err2);
        r.close();

        // 最后兜底：去掉 tools，让模型至少能正常回复；提示模型不要假装调用工具
        retry.remove("tools");
        retry.remove("tool_choice");
        // 兼容一些只接受基础字段的网关：去掉可能触发 422 的采样/思考参数
        for (String k : new String[]{"temperature", "top_p", "max_tokens", "thinking",
                "reasoning_effort", "enable_thinking", "stream_options"}) {
            retry.remove(k);
        }
        JsonArray msgs = retry.has("messages") ? retry.getAsJsonArray("messages") : new JsonArray();
        if (msgs.size() > 0 && msgs.get(0).isJsonObject()) {
            JsonObject sys = msgs.get(0).getAsJsonObject();
            String old = sys.has("content") ? sys.get("content").getAsString() : "";
            sys.addProperty("content", old
                    + "\n\n【兼容模式】当前接口拒绝了工具定义。不要调用工具；"
                    + "先直接回答用户，并明确说明“当前接口不支持工具调用，需要在设置里换支持 tools 的模型/接口”。");
        }
        // 最小请求体：只保留 model/messages/stream，彻底排除用户高级参数导致 422 的可能
        JsonObject minimal = new JsonObject();
        minimal.addProperty("model", originalModel == null ? "" : originalModel);
        minimal.add("messages", msgs);
        minimal.addProperty("stream", true);
        com.shuochen.util.AppLog.i("Engine", "422 重试：最小请求体 + 无 tools");
        Request.Builder clean = new Request.Builder()
                .url(rb.build().url())
                .post(RequestBody.create(JSON, minimal.toString()));
        String auth = rb.build().header("Authorization");
        if (auth != null && !auth.isEmpty()) clean.header("Authorization", auth);
        return HTTP.newCall(clean.build()).execute();
    }

    /** 422 重试用的核心工具集：优先保留本轮最可能用到的工具，最多 32 个。 */
    private static JsonArray compactTools(JsonArray tools, String userText) {
        String t = userText == null ? "" : userText.toLowerCase(java.util.Locale.ROOT);
        java.util.List<String> priority = new ArrayList<>();
        java.util.Collections.addAll(priority, "get_location", "nearby_food", "search_place",
                "route_plan", "map_image", "navigate_to", "weather", "ask_user",
                "read_file", "write_file", "list_files", "edit_file",
                "workspace_shell", "workspace_read_file", "workspace_write_file",
                "run_tests", "verify", "web_search", "fetch_url_text",
                "generate_image", "local_image", "svg_create", "html_preview", "code_preview",
                "memory_search", "memory_add", "knowledge_search", "knowledge_add",
                "phone_control", "read_screen", "get_tools", "ppt_create");
        if (t.contains("美食") || t.contains("附近") || t.contains("餐厅") || t.contains("吃")) {
            priority.add(0, "nearby_food");
            priority.add(1, "get_location");
            priority.add(1, "recipe_search");
        }
        if (t.contains("导入") || t.contains("zip")) priority.add(0, "read_file");
        java.util.LinkedHashMap<String, JsonObject> picked = new java.util.LinkedHashMap<>();
        for (String want : priority) {
            for (int i = 0; i < tools.size(); i++) {
                JsonObject te = tools.get(i).isJsonObject() ? tools.get(i).getAsJsonObject() : null;
                if (te == null || !te.has("function") || !te.get("function").isJsonObject()) continue;
                JsonObject fn = te.getAsJsonObject("function");
                String n = fn.has("name") ? fn.get("name").getAsString() : "";
                if (want.equals(n)) { picked.put(n, te); break; }
            }
        }
        for (int i = 0; i < tools.size() && picked.size() < 32; i++) {
            JsonObject te = tools.get(i).isJsonObject() ? tools.get(i).getAsJsonObject() : null;
            if (te == null || !te.has("function") || !te.get("function").isJsonObject()) continue;
            JsonObject fn = te.getAsJsonObject("function");
            String n = fn.has("name") ? fn.get("name").getAsString() : "";
            if (!n.isEmpty()) picked.putIfAbsent(n, te);
        }
        JsonArray out = new JsonArray();
        for (JsonObject o : picked.values()) if (out.size() < 32) out.add(o);
        return out;
    }

    private static String lastUserText(List<JsonObject> messages) {
        for (int i = messages.size() - 1; i >= 0; i--) {
            JsonObject m = messages.get(i);
            if (m.has("role") && "user".equals(m.get("role").getAsString())
                    && m.has("content")) {
                try { return m.get("content").getAsString(); } catch (Throwable ignored) { }
            }
        }
        return "";
    }

    private static String readErrBody(Response resp) {
        try {
            if (resp.body() == null) return "";
            String s = resp.body().string();
            if (s.length() > 400) s = s.substring(0, 400);
            try {
                JsonObject o = JsonParser.parseString(s).getAsJsonObject();
                if (o.has("error")) return o.get("error").toString();
            } catch (Exception ignored) {
            }
            return s;
        } catch (Exception e) {
            return "";
        }
    }

    private static Models.Evt err(String msg) {
        Models.Evt ev = new Models.Evt();
        ev.type = "error";
        ev.msg = msg;
        return ev;
    }

    private static void evt(Models.Evt e, EngineListener l) {
        if (l == null) return;
        MAIN.post(() -> l.onEvent(e));
    }

    private static void done(EngineListener l) {
        if (l == null) return;
        MAIN.post(l::onDone);
    }

    private static void fail(EngineListener l, String msg) {
        evt(err(msg), l);
        done(l);
    }

    /**
     * 通过 GET {apiBase}/models 探测当前模型上下文窗口，命中后将结果写入
     * Config.setContextDetected（仅在用户未手动填写的槽位下生效）。
     * @param onDone 探测结束回调（主线程，无论成功失败都会调用）
     */
    public static void detectContextSize(final Context ctx, final Runnable onDone) {
        final String base = Config.getActiveBase(ctx);
        final String key = Config.getActiveKey(ctx);
        new Thread(() -> {
            try {
                String b = base == null ? "" : base;
                if (b.endsWith("/chat/completions")) {
                    b = b.substring(0, b.length() - "/chat/completions".length());
                }
                while (b.endsWith("/")) b = b.substring(0, b.length() - 1);
                if (!b.toLowerCase().startsWith("http")) return;

                Request.Builder rb = new Request.Builder().url(b + "/models").get();
                if (key != null && !key.isEmpty()) rb.header("Authorization", "Bearer " + key);
                try (Response resp = HTTP.newCall(rb.build()).execute()) {
                    if (!resp.isSuccessful() || resp.body() == null) return;
                    String text = resp.body().string();
                    JsonObject root = JsonParser.parseString(text).getAsJsonObject();
                    if (!root.has("data") || !root.get("data").isJsonArray()) return;

                    String want = Config.getModel(ctx).toLowerCase();
                    for (JsonElement e : root.getAsJsonArray("data")) {
                        if (e == null || !e.isJsonObject()) continue;
                        JsonObject mo = e.getAsJsonObject();
                        String id = mo.has("id") && !mo.get("id").isJsonNull()
                                ? mo.get("id").getAsString().toLowerCase() : "";
                        if (want.isEmpty() || !id.contains(want)) continue;
                        int size = readCtxField(mo);
                        if (size <= 0) continue;
                        Config.setContextDetected(ctx, size);
                        break;
                    }
                }
            } catch (Exception ignored) {
                // 探测失败静默，回落模型名识别
            }
            if (onDone != null) {
                MAIN.post(onDone);
            }
        }).start();
    }

    /** 从 /models 返回的单个模型对象中读取常见上下文窗口字段 */
    private static int readCtxField(JsonObject mo) {
        String[] keys = {"context_window", "context_length", "max_context", "max_context_window", "max_tokens", "context"};
        for (String k : keys) {
            if (mo.has(k) && !mo.get(k).isJsonNull()) {
                try {
                    int v = mo.get(k).getAsInt();
                    if (v > 1000) return v; // 过滤明显异常值
                } catch (Exception ignored) {
                }
            }
        }
        return 0;
    }
}