package com.shuochen.local;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import com.shuochen.api.Models;
import com.shuochen.util.AppLog;
import com.shuochen.util.Config;

import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * 本地 GGUF 模型（llama.cpp）桥接。
 *
 * 启动时在后台自动加载用户在设置页选定的 .gguf 文件；加载完成后对话不再走网络接口。
 * 只做纯文本对话（本地小模型不具备稳定的函数调用能力，工具调用仍由在线接口完成）。
 */
public final class LocalGguf {

    public interface Stream {
        void onText(String text);

        /** native 侧按“完整 UTF-8 字符”切块后回调，避免半个汉字被解码成乱码 */
        default void onBytes(byte[] data) {
            if (data != null && data.length > 0) {
                onText(new String(data, java.nio.charset.StandardCharsets.UTF_8));
            }
        }
    }

    public interface LoadCb {
        void onDone(boolean ok, String msg);
    }

    private static volatile boolean loaded = false;
    private static volatile boolean loading = false;
    private static volatile String status = "未加载";
    private static volatile String loadedPath = "";
    private static volatile int loadedCtx = 0;

    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    static {
        try {
            System.loadLibrary("ggml-base");
            System.loadLibrary("ggml-cpu");
            System.loadLibrary("ggml");
            System.loadLibrary("llama");
            System.loadLibrary("localgguf");
        } catch (Throwable t) {
            status = "本地引擎不可用（" + t.getClass().getSimpleName() + "）";
            AppLog.e("LocalGguf", status, t);
        }
    }

    private LocalGguf() {}

    private static native boolean nativeLoad(String path, int nCtx, int nThreads);
    private static native void nativeUnload();
    private static native int nativeGenerate(String[] roles, String[] contents,
                                             int maxTokens, float temp, float topP, Stream cb);
    private static native String nativeLastError();

    public static boolean isLoaded() { return loaded; }
    public static boolean isLoading() { return loading; }
    public static String getStatus() { return status; }
    public static String getLoadedPath() { return loadedPath; }
    public static int getLoadedCtx() { return loadedCtx; }

    /** 启动时自动加载（有配置才加载；失败只记日志，不打扰用户） */
    public static void autoLoad(Context c) {
        if (!Config.isLocalModelEnabled(c)) return;
        String p = Config.getLocalModelPath(c);
        if (p == null || p.isEmpty()) return;
        if (loaded && p.equals(loadedPath)) return;
        loadAsync(c.getApplicationContext(), p, Config.getLocalCtx(c), Config.getLocalThreads(c), null);
    }

    public static void loadAsync(final Context c, final String path, final int nCtx,
                                 final int nThreads, final LoadCb cb) {
        if (loading) {
            if (cb != null) MAIN.post(() -> cb.onDone(false, "模型正在加载中，请稍候"));
            return;
        }
        loading = true;
        status = "正在加载 " + new java.io.File(path).getName() + "…";
        AppLog.i("LocalGguf", "开始加载 " + path + " ctx=" + nCtx + " threads=" + nThreads);
        new Thread(() -> {
            boolean ok = false;
            String msg;
            try {
                ok = nativeLoad(path, nCtx, nThreads);
                msg = ok ? "已加载：" + new java.io.File(path).getName() + "（ctx " + nCtx + "）"
                        : "加载失败：" + nativeLastError();
            } catch (Throwable t) {
                msg = "加载失败：" + (t.getMessage() == null ? t.getClass().getSimpleName() : t.getMessage());
                AppLog.e("LocalGguf", msg, t);
            }
            loaded = ok;
            loading = false;
            if (ok) {
                loadedPath = path;
                loadedCtx = nCtx;
            }
            status = msg;
            AppLog.i("LocalGguf", msg);
            final boolean fok = ok;
            final String fmsg = msg;
            if (cb != null) MAIN.post(() -> cb.onDone(fok, fmsg));
        }, "gguf-load").start();
    }

    public static void reloadFromConfig(Context c, LoadCb cb) {
        String p = Config.getLocalModelPath(c);
        if (p == null || p.isEmpty()) {
            if (cb != null) cb.onDone(false, "尚未选择 GGUF 模型文件");
            return;
        }
        loadAsync(c.getApplicationContext(), p, Config.getLocalCtx(c), Config.getLocalThreads(c), cb);
    }

    /** 同步加载（聊天线程用：未预加载时现场加载，阻塞直到完成） */
    public static synchronized boolean loadSync(Context c, String path, int nCtx, int nThreads) {
        // 启动时的自动加载可能还在进行，先等它结束，避免两个 nativeLoad 并发互相覆盖
        long deadline = System.currentTimeMillis() + 180_000L;
        while (loading && System.currentTimeMillis() < deadline) {
            try { Thread.sleep(150); } catch (InterruptedException ie) { Thread.currentThread().interrupt(); break; }
        }
        if (loaded && path != null && path.equals(loadedPath)) return true;
        if (path == null || path.isEmpty()) { status = "未选择模型文件"; return false; }
        loading = true;
        status = "正在加载 " + new java.io.File(path).getName() + "…";
        boolean ok = false;
        String msg;
        try {
            ok = nativeLoad(path, nCtx, nThreads);
            msg = ok ? "已加载：" + new java.io.File(path).getName() + "（ctx " + nCtx + "）"
                    : "加载失败：" + nativeLastError();
        } catch (Throwable t) {
            msg = "加载失败：" + (t.getMessage() == null ? t.getClass().getSimpleName() : t.getMessage());
            AppLog.e("LocalGguf", msg, t);
        }
        loaded = ok;
        loading = false;
        if (ok) { loadedPath = path; loadedCtx = nCtx; }
        status = msg;
        AppLog.i("LocalGguf", msg);
        return ok;
    }

    public static synchronized void unload() {
        try { nativeUnload(); } catch (Throwable ignored) {}
        loaded = false;
        loadedPath = "";
        loadedCtx = 0;
        status = "未加载";
    }

    /**
     * 生成回复（阻塞，必须放在后台线程）。返回完整文本；失败返回 null，原因见 lastError。
     */
    public static String generate(Context c, List<Models.Msg> history, String systemPrompt,
                                  int maxTokens, float temp, float topP, Stream stream) {
        if (!loaded) {
            lastError = "本地模型尚未加载";
            return null;
        }
        List<String> roles = new ArrayList<>();
        List<String> contents = new ArrayList<>();
        if (systemPrompt != null && !systemPrompt.trim().isEmpty()) {
            roles.add("system");
            contents.add(systemPrompt);
        }
        // 只保留最近的消息，避免超出上下文；具体 token 截断由 native 侧兜底
        int start = Math.max(0, history.size() - 40);
        for (int i = start; i < history.size(); i++) {
            Models.Msg m = history.get(i);
            if (m == null || m.content == null || m.content.trim().isEmpty()) continue;
            if (!"user".equals(m.role) && !"assistant".equals(m.role)) continue;
            if ("assistant".equals(m.role) && "running".equals(m.status)) continue;
            roles.add(m.role);
            contents.add(m.content);
        }
        if (contents.isEmpty()) {
            lastError = "没有可发送的消息";
            return null;
        }

        final StringBuilder out = new StringBuilder();
        cancelFlag = false;
        int rc;
        try {
            rc = nativeGenerate(roles.toArray(new String[0]), contents.toArray(new String[0]),
                    maxTokens, temp, topP, new Stream() {
                        @Override public void onText(String text) {
                            // 不在 JNI 回调里抛异常：部分 ABI 会把它变成 native 崩溃。
                            // 停止后仅丢弃后续 token，native 生成结束后由 LocalEngine 丢弃结果。
                            if (cancelFlag) return;
                            if (text == null || text.isEmpty()) return;
                            out.append(text);
                            if (stream != null) stream.onText(text);
                        }
                    });
        } catch (Throwable t) {
            lastError = t.getMessage() == null ? t.getClass().getSimpleName() : t.getMessage();
            AppLog.e("LocalGguf", "推理异常", t);
            return null;
        }
        if (rc != 0) {
            lastError = nativeLastError();
            if (lastError == null || lastError.isEmpty()) lastError = "本地推理失败（错误码 " + rc + "）";
            return null;
        }
        return out.toString();
    }

    private static volatile boolean cancelFlag = false;

    /** 取消当前本地推理：流式回调会立刻抛异常打断 native 生成，已生成 token 保留。 */
    public static void cancel() {
        cancelFlag = true;
    }

    private static volatile String lastError = "";

    public static String lastError() { return lastError; }
}
