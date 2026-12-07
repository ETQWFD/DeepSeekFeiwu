package com.shuochen.util;

import android.content.Context;
import android.net.Uri;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.shuochen.local.LocalStore;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * DeepSeek 网页版「导出数据」ZIP 导入。
 *
 * 兼容多种导出结构（不同版本/不同入口导出的 JSON 字段并不统一）：
 * 1. 顶层数组 / {conversations:[...]} / {data:[...]} / {chats:[...]}
 * 2. 会话内 messages / chat_messages / history / records 数组
 * 3. ChatGPT 风格 mapping 节点树（DeepSeek 部分导出复用了该结构）
 * 4. 问答对结构 {question, answer}
 *
 * 只导入 user / assistant 文本消息；图片、附件、system 提示一律跳过。
 */
public final class DeepSeekImporter {

    /** 导入完成后通知 MainActivity 立刻刷新侧栏，而不是只在 onResume 时刷新 */
    public static final String ACTION_IMPORTED = "com.shuochen.DEEPSEEK_IMPORTED";

    public static final class Result {
        public int conversations;
        public int messages;
        public int files;
        public long lastConvId;
        public String error;
        public String toString() {
            if (error != null && !error.isEmpty()) return error;
            return "导入完成：新增 " + conversations + " 个对话、" + messages + " 条消息";
        }
    }

    public interface Cb {
        void done(Result r);
    }

    private DeepSeekImporter() {}

    public static void importZipAsync(final Context c, final Uri uri, final Cb cb) {
        new Thread(() -> {
            Result r = new Result();
            try {
                r = importZip(c, uri);
            } catch (Throwable t) {
                r.error = "导入失败：" + (t.getMessage() == null ? t.getClass().getSimpleName() : t.getMessage());
                AppLog.e("DeepSeekImport", "导入异常", t);
            }
            final Result out = r;
            try {
                android.content.Intent it = new android.content.Intent(ACTION_IMPORTED);
                it.setPackage(c.getPackageName());
                it.putExtra("conversations", out.conversations);
                it.putExtra("messages", out.messages);
                it.putExtra("conv_id", out.lastConvId);
                c.sendBroadcast(it);
            } catch (Throwable ignored) { }
            new android.os.Handler(android.os.Looper.getMainLooper()).post(() -> cb.done(out));
        }, "deepseek-import").start();
    }

    private static Result importZip(Context c, Uri uri) throws Exception {
        Result res = new Result();
        InputStream raw = c.getContentResolver().openInputStream(uri);
        if (raw == null) {
            res.error = "无法读取所选压缩包";
            return res;
        }
        byte[] zip;
        try {
            zip = readAll(raw, 320L * 1024 * 1024);
        } finally {
            try { raw.close(); } catch (Throwable ignored) { }
        }
        if (zip.length == 0) {
            res.error = "压缩包是空的";
            return res;
        }
        LocalStore store = LocalStore.get(c);
        long totalRead = 0;
        int scanned = 0;
        // 关键：不用 ZipInputStream。网页版导出的 zip 可能是 STORED + data descriptor，
        // Android 会直接抛 "only DEFLATED entries can have EXT descriptor"。
        // SimpleZip 按中央目录取真实大小，两种压缩方式都能读。
        java.util.List<SimpleZip.Entry> entries = SimpleZip.entries(zip);
        for (SimpleZip.Entry e : entries) {
            String name = e.name == null ? "" : e.name;
            String lower = name.toLowerCase();
            if (name.endsWith("/")) continue;
            if (!(lower.endsWith(".json") || lower.endsWith(".jsonl") || lower.endsWith(".txt"))) continue;
            if (e.uncompressedSize > 80L * 1024 * 1024) continue;
            byte[] content;
            try {
                content = SimpleZip.read(zip, e);
            } catch (Throwable t) {
                AppLog.w("DeepSeekImport", name + " 读取失败: " + t.getMessage());
                continue;
            }
            scanned++;
            totalRead += content.length;
            if (content.length == 0) continue;
            if (totalRead > 300L * 1024 * 1024) break;
            String text = new String(content, java.nio.charset.StandardCharsets.UTF_8);
            int beforeConv = res.conversations;
            try {
                importJsonText(c, store, text, res);
            } catch (Throwable t) {
                AppLog.w("DeepSeekImport", name + " 解析失败: " + t.getMessage());
            }
            if (res.conversations > beforeConv) res.files++;
        }
        if (res.conversations > 0) {
            try {
                java.util.List<com.shuochen.api.Models.Conversation> all = store.listConversations();
                if (all != null && !all.isEmpty()) res.lastConvId = all.get(0).id;
            } catch (Throwable ignored) { }
        }
        if (res.conversations == 0) {
            res.error = scanned == 0
                    ? "压缩包里没有 JSON/TXT 文件，请确认上传的是网页版「导出数据」ZIP"
                    : "压缩包里有 " + scanned + " 个文本文件，但没有识别到 DeepSeek 对话结构";
        }
        AppLog.i("DeepSeekImport", res.toString());
        return res;
    }

    private static byte[] readAll(InputStream in, long max) throws Exception {
        java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        long total = 0;
        while ((n = in.read(buf)) > 0) {
            total += n;
            if (total > max) throw new Exception("压缩包超过 320MB，暂不支持");
            bos.write(buf, 0, n);
        }
        return bos.toByteArray();
    }

    private static void importJsonText(Context c, LocalStore store, String text, Result res) {
        String t = text == null ? "" : text.trim();
        if (t.isEmpty()) return;
        // 去掉可能的 BOM
        if (t.charAt(0) == '\uFEFF') t = t.substring(1);
        JsonElement root = null;
        try {
            root = JsonParser.parseString(t);
        } catch (Throwable ex) {
            // JSONL：DeepSeek/部分导出工具会一行一个会话对象
            for (String line : t.split("\\r?\\n")) {
                String l = line.trim();
                if (l.isEmpty() || l.charAt(0) != '{') continue;
                try {
                    JsonElement one = JsonParser.parseString(l);
                    List<JsonObject> lineConvs = new ArrayList<>();
                    collectConversations(one, lineConvs, 0);
                    for (JsonObject conv : lineConvs) {
                        try {
                            int added = importConversation(c, store, conv);
                            if (added > 0) { res.conversations++; res.messages += added; }
                        } catch (Throwable ignored) { }
                    }
                } catch (Throwable ignored) { }
            }
            return;
        }
        List<JsonObject> convs = new ArrayList<>();
        collectConversations(root, convs, 0);
        for (JsonObject conv : convs) {
            try {
                int added = importConversation(c, store, conv);
                if (added > 0) {
                    res.conversations++;
                    res.messages += added;
                }
            } catch (Throwable ignored) {}
        }
    }

    private static void collectConversations(JsonElement e, List<JsonObject> out, int depth) {
        if (e == null || depth > 5 || out.size() > 5000) return;
        if (e.isJsonArray()) {
            for (JsonElement x : e.getAsJsonArray()) {
                if (x.isJsonObject() && looksLikeConversation(x.getAsJsonObject())) {
                    out.add(x.getAsJsonObject());
                } else {
                    collectConversations(x, out, depth + 1);
                }
            }
            return;
        }
        if (!e.isJsonObject()) return;
        JsonObject o = e.getAsJsonObject();
        if (looksLikeConversation(o)) {
            out.add(o);
            return;
        }
        for (String key : new String[]{"conversations", "data", "chats", "history", "list", "items", "records",
                "chat_sessions", "chat_session", "conversation", "session", "chat"}) {
            if (o.has(key)) {
                JsonElement v = o.get(key);
                if (v != null && (v.isJsonArray() || v.isJsonObject())) {
                    collectConversations(v, out, depth + 1);
                    if (!out.isEmpty()) return;
                }
            }
        }
        // 兜底：扫描任意数组/对象字段（限制深度，避免误吞消息数组）
        for (java.util.Map.Entry<String, JsonElement> en : o.entrySet()) {
            JsonElement v = en.getValue();
            if (v == null || depth >= 2) continue;
            if (v.isJsonArray()) {
                collectConversations(v, out, depth + 1);
            } else if (v.isJsonObject()) {
                collectConversations(v, out, depth + 1);
            }
        }
    }

    private static boolean looksLikeConversation(JsonObject o) {
        if (o == null) return false;
        boolean hasMsgArray = (o.has("messages") && o.get("messages").isJsonArray())
                || (o.has("chat_messages") && o.get("chat_messages").isJsonArray())
                || (o.has("history") && o.get("history").isJsonArray())
                || (o.has("records") && o.get("records").isJsonArray());
        boolean hasMapping = o.has("mapping") && o.get("mapping").isJsonObject();
        boolean hasFragments = o.has("fragments") && o.get("fragments").isJsonArray();
        boolean hasConvMeta = o.has("title") || o.has("name") || o.has("conversation_title")
                || o.has("created_at") || o.has("inserted_at") || o.has("updated_at")
                || o.has("conversation_id") || o.has("chat_session_id");
        return (hasMsgArray || hasMapping || hasFragments) && hasConvMeta;
    }

    private static int importConversation(Context c, LocalStore store, JsonObject conv) {
        String title = optString(conv, "title");
        if (title.isEmpty()) title = optString(conv, "name");
        if (title.isEmpty()) title = optString(conv, "conversation_title");
        if (title.isEmpty()) title = "DeepSeek 对话";
        title = title.replaceAll("\\s+", " ").trim();
        if (title.length() > 30) title = title.substring(0, 30);

        List<String[]> msgs = new ArrayList<>();   // {role, content}

        JsonArray arr = null;
        for (String k : new String[]{"messages", "chat_messages", "history", "records"}) {
            if (conv.has(k) && conv.get(k).isJsonArray()) { arr = conv.getAsJsonArray(k); break; }
        }
        if (arr != null) {
            for (JsonObject me : activeMessageBranch(arr, conv)) {
                parseMessage(me, msgs);
            }
        }
        if (msgs.isEmpty() && conv.has("mapping") && conv.get("mapping").isJsonObject()) {
            parseMapping(conv.getAsJsonObject("mapping"), optString(conv, "current_node"), msgs);
        }
        if (msgs.isEmpty()) {
            // 单条问答对
            String q = optString(conv, "question");
            String a = optString(conv, "answer");
            if (!q.isEmpty()) msgs.add(new String[]{"user", q});
            if (!a.isEmpty()) msgs.add(new String[]{"assistant", a});
        }
        if (msgs.isEmpty()) return 0;

        long convId = store.createConversation();
        store.renameConversation(convId, title);
        int added = 0;
        for (String[] m : msgs) {
            String role = "assistant".equals(m[0]) ? "assistant" : "user";
            String content = m[1] == null ? "" : m[1].trim();
            String image = null;
            int mark = content.indexOf("[[DWIMG:");
            if (mark >= 0) {
                int end = content.indexOf("]]", mark);
                if (end > mark) {
                    image = content.substring(mark + 8, end).trim();
                    content = (content.substring(0, mark) + content.substring(end + 2)).trim();
                }
            }
            if (content.isEmpty() && (image == null || image.isEmpty())) continue;
            // 图片也写入 image 字段：新版导出里的图片会随 chats.enc 一起上云，
            // 换设备后不再只剩一句“图片”却看不到图。
            store.addMessage(convId, role, content, image, null,
                    "assistant".equals(role) ? "done" : "ok");
            added++;
        }
        if (added == 0) {
            store.deleteConversation(convId);
            return 0;
        }
        return added;
    }

    /** DeepSeek 新版导出是扁平 messages 数组 + parent_id/current_message_id，只取当前最终分支 */
    private static List<JsonObject> activeMessageBranch(JsonArray arr, JsonObject conv) {
        List<JsonObject> ordered = new ArrayList<>();
        java.util.Map<String, JsonObject> byId = new java.util.HashMap<>();
        for (JsonElement e : arr) {
            if (!e.isJsonObject()) continue;
            JsonObject m = e.getAsJsonObject();
            ordered.add(m);
            String id = optString(m, "id");
            if (!id.isEmpty()) byId.put(id, m);
        }
        String cur = optString(conv, "current_message_id");
        if (cur.isEmpty() || !byId.containsKey(cur)) return ordered;
        List<JsonObject> branch = new ArrayList<>();
        java.util.Set<String> seen = new java.util.HashSet<>();
        while (!cur.isEmpty() && seen.add(cur) && byId.containsKey(cur)) {
            JsonObject m = byId.get(cur);
            branch.add(0, m);
            String parent = optString(m, "parent_id");
            if (parent.isEmpty()) parent = optString(m, "parent");
            cur = parent;
        }
        return branch.isEmpty() ? ordered : branch;
    }

    private static void parseMessage(JsonObject m, List<String[]> out) {
        // DeepSeek 网页版新版导出：message.fragments = [{type:REQUEST/RESPONSE/THINK/SEARCH, content:...}]
        if (m.has("fragments") && m.get("fragments").isJsonArray()) {
            int before = out.size();
            for (JsonElement fe : m.getAsJsonArray("fragments")) {
                if (!fe.isJsonObject()) continue;
                JsonObject f = fe.getAsJsonObject();
                String type = optString(f, "type").toUpperCase(java.util.Locale.ROOT);
                String norm = null;
                if (type.contains("REQUEST") || type.contains("USER")) norm = "user";
                else if (type.contains("RESPONSE") || type.contains("ASSISTANT") || type.contains("MODEL")) norm = "assistant";
                // THINK / SEARCH / TOOL_SEARCH 不是正文，跳过
                if (norm == null) continue;
                String c = contentOf(f.get("content"));
                if (c.isEmpty()) c = contentOf(f.get("text"));
                c = appendImageMarker(f, c);
                if (!c.trim().isEmpty()) out.add(new String[]{norm, c});
            }
            if (out.size() > before) return;
        }
        String role = optString(m, "role");
        if (role.isEmpty()) role = optString(m, "from");
        if (role.isEmpty() && m.has("author") && m.get("author").isJsonObject()) {
            role = optString(m.getAsJsonObject("author"), "role");
        }
        if (role.isEmpty()) role = optString(m, "sender");
        role = role.toLowerCase();
        if (!role.contains("user") && !role.contains("assistant") && !role.contains("ai")
                && !role.contains("human") && !role.contains("bot")) {
            if (m.has("question") || m.has("answer")) {
                String q = contentOf(m.get("question"));
                String a = contentOf(m.get("answer"));
                if (!q.isEmpty()) out.add(new String[]{"user", q});
                if (!a.isEmpty()) out.add(new String[]{"assistant", a});
            }
            return;
        }
        String norm = (role.contains("user") || role.contains("human")) ? "user" : "assistant";
        String content = contentOf(m.has("content") ? m.get("content") : m.get("text"));
        if (content.isEmpty() && m.has("message")) content = contentOf(m.get("message"));
        content = appendImageMarker(m, content);
        if (!content.isEmpty()) out.add(new String[]{norm, content});
    }

    /** ChatGPT/DeepSeek mapping 结构：按父子链还原成线性对话 */
    private static void parseMapping(JsonObject mapping, String currentNode, List<String[]> out) {
        // 有 current_node 时优先沿 parent 链还原“当前最终分支”，避免导到被重新生成掉的旧分支
        if (currentNode != null && !currentNode.isEmpty() && mapping.has(currentNode)) {
            List<String> path = new ArrayList<>();
            java.util.Set<String> seen = new java.util.HashSet<>();
            String cur = currentNode;
            while (cur != null && !cur.isEmpty() && seen.add(cur) && mapping.has(cur)) {
                path.add(0, cur);
                JsonObject n = mapping.getAsJsonObject(cur);
                cur = optString(n, "parent");
            }
            for (String id : path) {
                if (!mapping.has(id)) continue;
                JsonObject n = mapping.getAsJsonObject(id);
                if (n.has("message") && n.get("message").isJsonObject()) {
                    parseMessage(n.getAsJsonObject("message"), out);
                }
            }
            if (!out.isEmpty()) return;
        }
        // 找根：parent 为空的节点；找不到就把所有节点按 create_time 排序
        String rootId = null;
        List<JsonObject> nodes = new ArrayList<>();
        for (java.util.Map.Entry<String, JsonElement> en : mapping.entrySet()) {
            if (!en.getValue().isJsonObject()) continue;
            JsonObject n = en.getValue().getAsJsonObject();
            nodes.add(n);
            String parent = optString(n, "parent");
            if (rootId == null && parent.isEmpty()) rootId = optString(n, "id");
        }
        if (rootId != null && mapping.has(rootId)) {
            String cur = rootId;
            java.util.Set<String> seen = new java.util.HashSet<>();
            while (cur != null && !cur.isEmpty() && seen.add(cur) && mapping.has(cur)) {
                JsonObject n = mapping.getAsJsonObject(cur);
                if (n.has("message") && n.get("message").isJsonObject()) {
                    parseMessage(n.getAsJsonObject("message"), out);
                }
                String next = null;
                if (n.has("children") && n.get("children").isJsonArray()) {
                    for (JsonElement ce : n.getAsJsonArray("children")) {
                        try {
                            String id = ce.getAsString();
                            if (mapping.has(id)) { next = id; break; }
                        } catch (Throwable ignored) {}
                    }
                }
                cur = next;
            }
            if (!out.isEmpty()) return;
        }
        // 排序兜底
        nodes.sort((a, b) -> Double.compare(optDouble(a, "create_time"), optDouble(b, "create_time")));
        for (JsonObject n : nodes) {
            if (n.has("message") && n.get("message").isJsonObject()) {
                parseMessage(n.getAsJsonObject("message"), out);
            }
        }
    }


    /** 从消息里提取图片字段/markdown 图片，作为内部标记交给写库阶段拆到 image 列。 */
    private static String appendImageMarker(JsonObject o, String content) {
        String c = content == null ? "" : content;
        String img = "";
        for (String k : new String[]{"image", "image_url", "imageUrl", "img", "picture", "photo"}) {
            if (o != null && o.has(k)) {
                String v = contentOf(o.get(k)).trim();
                if (v.startsWith("http") || v.startsWith("data:image/") || v.startsWith("file:")) {
                    img = v;
                    break;
                }
            }
        }
        if (img.isEmpty() && o != null) {
            for (String key : new String[]{"images", "files", "attachments", "uploaded_files"}) {
                if (img.isEmpty() && o.has(key) && o.get(key).isJsonArray()) {
                    for (JsonElement x : o.getAsJsonArray(key)) {
                        if (x == null || x.isJsonNull()) continue;
                        if (x.isJsonObject()) {
                            JsonObject fo = x.getAsJsonObject();
                            String mime = optString(fo, "mime_type");
                            if (mime.isEmpty()) mime = optString(fo, "mimeType");
                            String v = contentOf(fo.get("image_url"));
                            if (v.isEmpty()) v = contentOf(fo.get("url"));
                            if (v.isEmpty()) v = contentOf(fo.get("src"));
                            if (v.startsWith("http") || v.startsWith("data:image/")) {
                                if (mime.isEmpty() || mime.startsWith("image/")) { img = v; break; }
                            }
                        } else {
                            String v = contentOf(x).trim();
                            if (v.startsWith("http") || v.startsWith("data:image/")) { img = v; break; }
                        }
                    }
                }
            }
        }
        // 新版 DeepSeek 导出把图片放在 content 的 image_url 块里：{"type":"image_url","image_url":{"url":"..."}}
        if (img.isEmpty() && o != null && o.has("content") && o.get("content").isJsonArray()) {
            for (JsonElement x : o.getAsJsonArray("content")) {
                if (!x.isJsonObject()) continue;
                JsonObject part = x.getAsJsonObject();
                String v = contentOf(part.get("image_url"));
                if (v.isEmpty()) v = contentOf(part.get("url"));
                if (v.startsWith("http") || v.startsWith("data:image/")) { img = v; break; }
            }
        }
        if (img.isEmpty()) {
            java.util.regex.Matcher mm = java.util.regex.Pattern
                    .compile("!\\[[^\\]]*]\\((https?://[^)\\s]+)\\)").matcher(c);
            if (mm.find()) img = mm.group(1);
        }
        if (!img.isEmpty() && !c.contains(img)) c = c + "\n[[DWIMG:" + img + "]]";
        return c;
    }

    private static String contentOf(JsonElement e) {
        if (e == null || e.isJsonNull()) return "";
        if (e.isJsonPrimitive()) return e.getAsString();
        if (e.isJsonObject()) {
            JsonObject o = e.getAsJsonObject();
            if (o.has("parts") && o.get("parts").isJsonArray()) return contentOf(o.get("parts"));
            for (String k : new String[]{"text", "content", "value", "answer", "message", "url", "src"}) {
                if (o.has(k)) {
                    String s = contentOf(o.get(k));
                    if (!s.isEmpty()) return s;
                }
            }
            return "";
        }
        if (e.isJsonArray()) {
            StringBuilder sb = new StringBuilder();
            for (JsonElement x : e.getAsJsonArray()) {
                String s = contentOf(x);
                if (!s.isEmpty()) {
                    if (sb.length() > 0) sb.append('\n');
                    sb.append(s);
                }
            }
            return sb.toString();
        }
        return "";
    }

    private static String optString(JsonObject o, String k) {
        try {
            if (o == null || !o.has(k) || o.get(k).isJsonNull()) return "";
            return o.get(k).getAsString();
        } catch (Throwable t) {
            return "";
        }
    }

    private static double optDouble(JsonObject o, String k) {
        try {
            if (o == null || !o.has(k) || o.get(k).isJsonNull()) return 0;
            return o.get(k).getAsDouble();
        } catch (Throwable t) {
            return 0;
        }
    }
}
