package com.shuochen.util;

import android.content.Context;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.zip.GZIPInputStream;

/**
 * 本地终端管理（运行在手机本地，非服务端）：
 * - 直接解压 APK 内置 rootfs 镜像到应用私有目录（全程离线，无任何网络下载）。
 * - 通过 proot 在本地 rootfs 内执行命令（无需 root）。
 * - rootfs 内文件的读/写/编辑/列目录、导出到本地，全部本地操作。
 */
public final class TerminalManager {

    /** 当前正在执行的命令进程：供终端“停止 / Ctrl-C”立即终止 */
    private static volatile Process sCurrentProcess;
    private static volatile boolean sCancelRequested;
    private static final String PREF_TERM = "terminal_state";
    private static final String KEY_CWD = "cwd";

    private TerminalManager() {}

    /** 终端当前工作目录（每条命令结束后由 shell 回写，下一条命令从这里继续） */
    public static String getCwd(Context c) {
        try {
            String v = c.getSharedPreferences(PREF_TERM, Context.MODE_PRIVATE)
                    .getString(KEY_CWD, "/root");
            if (v == null || !v.startsWith("/")) return "/root";
            return v;
        } catch (Throwable e) {
            return "/root";
        }
    }

    public static void setCwd(Context c, String cwd) {
        if (c == null || cwd == null || !cwd.startsWith("/")) return;
        try {
            c.getSharedPreferences(PREF_TERM, Context.MODE_PRIVATE).edit()
                    .putString(KEY_CWD, cwd).apply();
        } catch (Throwable ignored) {}
    }

    /** 是否有命令在跑 */
    public static boolean isRunning() { return sCurrentProcess != null; }

    /** 终止当前命令（等同于终端里的 Ctrl-C） */
    public static boolean cancelCurrent() {
        sCancelRequested = true;
        Process p = sCurrentProcess;
        if (p == null) return false;
        kill(p);
        return true;
    }

    public interface ProgressCb {
        void onProgress(int percent, String status);
        void onError(String msg);
    }

    /** 便捷构建 HashMap（兼容低版本 Android，避免使用 Java9 的 Map.of） */
    private static Map<String, Object> hmap(Object... kvs) {
        Map<String, Object> m = new HashMap<>();
        for (int i = 0; i < kvs.length; i += 2) m.put((String) kvs[i], kvs[i + 1]);
        return m;
    }

    // ==================== 目录与安装状态 ====================

    /**
     * 终端根目录：rootfs 放在应用内部私有目录（/data/data/包名/files/terminal）。
     * 免 root、免存储权限。proot 本体不在此处，而是走 APK 原生库目录（见 nativeDir）。
     */
    public static File baseDir(Context c) {
        return new File(c.getFilesDir(), "terminal");
    }

    public static File rootfsDir(Context c) {
        return new File(baseDir(c), "rootfs");
    }

    /**
     * proot 及依赖库目录：APK 原生库目录（nativeLibraryDir）。
     * 这是唯一 Android 允许应用执行的目录（apk_data_file 标签），在 app_data 里写文件 exec 会被 SELinux 拒绝(error=13)。
     * proot/loader/依赖库随包以 .so 形式打进 lib/arm64-v8a/，由系统解压到此处且带可执行权限。
     */
    public static File nativeDir(Context c) {
        return new File(c.getApplicationInfo().nativeLibraryDir);
    }

    public static File prootFile(Context c) {
        return new File(nativeDir(c), "libproot.so");
    }

    /**
     * 内置 rootfs 版本号。每次镜像内容有更新（新增工具/修复配置）就 +1，
     * 老版本 rootfs 会被判定为"需重装"，确保 APK 升级后能自动换上最新系统。
     */
    private static final String ROOTFS_VERSION = "6";

    /** 版本标记文件（记录已解压 rootfs 的版本） */
    private static File versionFile(Context c) { return new File(baseDir(c), "rootfs.version"); }

    /** 写入当前版本标记 */
    private static void writeVersion(Context c) {
        try {
            File f = versionFile(c);
            f.getParentFile().mkdirs();
            java.io.FileWriter w = new java.io.FileWriter(f);
            w.write(ROOTFS_VERSION);
            w.close();
        } catch (Throwable ignore) { }
    }

    /** 读取已安装 rootfs 的版本标记 */
    private static String readVersion(Context c) {
        try {
            File f = versionFile(c);
            if (!f.exists()) return "";
            java.io.BufferedReader r = new java.io.BufferedReader(new java.io.FileReader(f));
            String v = r.readLine();
            r.close();
            return v == null ? "" : v.trim();
        } catch (Throwable e) { return ""; }
    }

    /**
     * 是否已安装：rootfs 存在可执行 shell 且版本标记与当前内置镜像一致。
     * APK 升级后内置镜像版本更高，旧 rootfs 会被判定未安装，触发重装换上最新系统。
     */
    public static boolean isInstalled(Context c) {
        File root = rootfsDir(c);
        // 注意：Alpine 精简 rootfs 的 bin/sh 是指向 /bin/busybox 的符号链接，
        // 宿主视角下链接目标不存在，isFile() 恒为 false，须用 busybox 真实文件兜底
        boolean hasShell = new File(root, "bin/bash").isFile()
                || new File(root, "bin/sh").isFile()
                || new File(root, "bin/busybox").isFile();
        return hasShell && ROOTFS_VERSION.equals(readVersion(c));
    }

    /** 是否"有旧版 rootfs 但版本不符"（用于提示升级而非首次安装） */
    public static boolean needsUpgrade(Context c) {
        File root = rootfsDir(c);
        boolean hasShell = new File(root, "bin/bash").isFile()
                || new File(root, "bin/sh").isFile()
                || new File(root, "bin/busybox").isFile();
        return hasShell && !ROOTFS_VERSION.equals(readVersion(c));
    }

    // ==================== 安装 / 卸载 ====================

    /** 同一时刻最多一个解压任务：首次后台安装与用户主动安装共用这把锁，避免重复解压/互相踩踏 */
    private static volatile boolean sInstalling = false;

    /** 当前是否正在安装（UI 据此判断该显示九宫格动画还是"安装"按钮） */
    public static boolean isInstalling() { return sInstalling; }

    /**
     * 首次使用：后台静默安装，无任何界面、无提示、无进度上报。
     * 已安装或已有安装任务正在进行时直接返回；失败也静默吞掉，仅忽略不影响启动。
     */
    public static void installInBackground(Context c) {
        if (c == null) return;
        Context app = c.getApplicationContext();
        if (isInstalled(app) || sInstalling) return;
        install(app, null); // cb 为 null => 全程静默
    }

    /** 开始安装（异步）：直接解压 APK 内置离线 rootfs 包（gzip 压缩），全程离线不下载。cb 为 null 表示静默安装。 */
    public static void install(Context c, ProgressCb cb) {
        synchronized (TerminalManager.class) {
            if (sInstalling) return; // 已有安装在进行，忽略重复请求
            sInstalling = true;
        }
        doInstall(c, cb);
    }

    /** 64 位进程用 arm64 rootfs，32 位进程用 armhf rootfs */
    private static String rootfsAsset() {
        try {
            if (!android.os.Process.is64Bit()) return "terminal/rootfs32.img";
        } catch (Throwable ignored) { }
        return "terminal/rootfs.img";
    }

    /** 当前进程是否为 32 位（决定内置 proot/rootfs 版本） */
    public static boolean is32BitProcess() {
        try { return !android.os.Process.is64Bit(); } catch (Throwable t) { return false; }
    }

    /** 真正执行解压（调用方须已持有 sInstalling 标记） */
    private static void doInstall(final Context c, final ProgressCb cb) {
        new Thread(() -> {
            try {
                baseDir(c).mkdirs();
                File root = rootfsDir(c);
                if (cb != null) cb.onProgress(0, T.get(c, "tm_install_start"));
                // 唯一安装来源：APK 内置离线 rootfs 包（纯本地，无任何网络下载）
                // 优先 gzip 压缩包（体积小）；兼容旧版未压缩 tar
                InputStream off = null;
                boolean gz = false;
                try {
                    // rootfs.img 实为 gzip 压缩的 tar（用 .img 后缀避免 aapt 自动解压）
                    off = c.getAssets().open(rootfsAsset());
                    gz = true;
                } catch (Exception missing) {
                    try { off = c.getAssets().open("terminal/rootfs.tar"); }
                    catch (Exception missing2) { off = null; }
                }
                if (off == null) throw new IOException(T.get(c, "tm_install_extract_fail"));
                try (InputStream raw = off; InputStream in = gz ? new GZIPInputStream(raw) : raw) {
                    deleteRecursively(root);
                    root.mkdirs();
                    if (cb != null) cb.onProgress(30, T.get(c, "tm_install_extract"));
                    boolean ok = extractTarPlain(in, root, c, cb);
                    if (!ok) throw new IOException(T.get(c, "tm_install_extract_fail"));
                }
                ensureCompatScripts(rootfsDir(c));
                writeVersion(c); // 解压成功写入版本标记，供 isInstalled 判断是否需升级重装
                if (cb != null) cb.onProgress(100, T.get(c, "tm_install_done"));
            } catch (Exception e) {
                if (cb != null) cb.onError(e.getMessage() == null ? T.get(c, "tm_install_fail_plain") : e.getMessage());
            } finally {
                sInstalling = false;
            }
        }, "strcode-rootfs-install").start();
    }

    /** 重装：删除后重新安装。若已有安装任务在进行，则复用进行中的安装（其本身即全新安装）。 */
    public static void reinstall(Context c, ProgressCb cb) {
        synchronized (TerminalManager.class) {
            if (sInstalling) {
                if (cb != null) cb.onProgress(0, T.get(c, "tm_install_start"));
                return;
            }
            sInstalling = true; // 抢占标记，随后删除+解压共用同一安装窗口
        }
        new Thread(() -> {
            try {
                if (cb != null) cb.onProgress(0, T.get(c, "tm_reinstall_clean"));
                deleteRecursively(rootfsDir(c));
                doInstall(c, cb); // 不重复抢锁，直接执行解压
            } catch (Exception e) {
                sInstalling = false;
                if (cb != null) cb.onError(e.getMessage() == null ? T.get(c, "tm_reinstall_fail_plain") : e.getMessage());
            }
        }, "strcode-rootfs-reinstall").start();
    }

    /** 卸载：删除 rootfs。 */
    public static void uninstall(Context c) {
        try {
            deleteRecursively(rootfsDir(c));
        } catch (Exception ignored) {}
        try { versionFile(c).delete(); } catch (Exception ignored) {}
    }

    /** 解压未压缩 tar（APK 内置离线 rootfs 包），复用同一套健壮解压逻辑。 */
    private static boolean extractTarPlain(InputStream in, File dest, Context c, ProgressCb cb) {
        try {
            extractTarJava(in, dest, c, cb);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    /** 健壮的 tar 解压：支持 ustar 前缀、GNU/PAX 长名、符号链接，补位用读取而非 skip。 */
    private static void extractTarJava(InputStream in, File dest, Context c, ProgressCb cb) throws IOException {
        byte[] block = new byte[512];
        String longName = null; // GNU 长文件名
        while (true) {
            int got = readFully(in, block);
            if (got == -1) break;
            if (got < 512) throw new IOException("tar 头损坏");
            if (isZeroBlock(block)) break;
            // 不再逐文件上报“正在解压 N 个文件”：安装过程统一只显示九宫格扫光 + “正在安装中”，无进度数字
            String name = readCString(block, 0, 100);
            long size = parseOctalLong(block, 124, 12);
            int type = block[156];
            int mode = parseOctal(block, 100, 8);   // 文件权限
            String prefix = readCString(block, 345, 155);
            String magic = readCString(block, 257, 6);
            boolean hasPrefix = prefix.length() > 0 && "ustar".equals(magic);

            if (type == 'L') {            // GNU 长文件名：数据即名字
                byte[] nb = new byte[(int) Math.min(size, 65536)];
                readExact(in, nb);
                longName = new String(nb, StandardCharsets.UTF_8).trim();
                drain(in, size - nb.length);                      // 剩余数据
                drain(in, (size + 511) / 512 * 512 - size);       // 补位
                continue;
            }
            if (type == 'K') {            // GNU 长链接名：跳过
                drain(in, size);
                drain(in, (size + 511) / 512 * 512 - size);       // 补位
                continue;
            }
            if (type == 'x' || type == 'g') { // PAX 扩展头：跳过
                drain(in, size);
                drain(in, (size + 511) / 512 * 512 - size);       // 补位
                continue;
            }
            if (longName != null) {
                name = longName;
                longName = null;
            }
            if (hasPrefix && !prefix.isEmpty() && !name.startsWith("/")) name = prefix + "/" + name;
            while (name.startsWith("/")) name = name.substring(1);

            File f = new File(dest, name);
            if (type == '5' || name.endsWith("/")) {
                f.mkdirs();
                applyMode(f, mode, true);
            } else if (type == '2') {     // 符号链接
                String link = readCString(block, 157, 100);
                if (f.getParentFile() != null) f.getParentFile().mkdirs();
                if (!link.isEmpty() && !f.exists()) {
                    try { // 用 ln 创建符号链接（兼容 minSdk 24，避免 java.nio.file）
                        new ProcessBuilder("ln", "-sf", link, f.getAbsolutePath()).start().waitFor();
                    } catch (Exception ignored) {}
                }
            } else if (type == '0' || type == 0) { // 普通文件
                if (f.getParentFile() != null) f.getParentFile().mkdirs();
                try (OutputStream out = new FileOutputStream(f)) {
                    copyBytes(in, out, size);
                }
                applyMode(f, mode, false);
            } else {
                // 其它类型（硬链接/设备/FIFO）：跳过数据
                drain(in, size);
            }
            drain(in, (size + 511) / 512 * 512 - size);
        }
    }

    /**
     * 应用文件权限。
     * 可执行文件：只读+可执行，去掉写权限（满足 Android W^X，否则 exec 被拒）。
     * 数据文件：可读写、不可执行；目录：可读写可执行。
     */
    private static void applyMode(File f, int mode, boolean isDir) {
        try {
            if (isDir) {
                f.setReadable(true, false);
                f.setWritable(true, false);
                f.setExecutable(true, false);
                return;
            }
            boolean anyExec = (mode & 0111) != 0;
            if (anyExec) {
                f.setReadable(true, false);
                f.setExecutable(true, false);
                f.setWritable(false, false); // W^X：可执行文件必须不可写
            } else {
                f.setReadable(true, false);
                f.setWritable(true, false);
                f.setExecutable(false, false);
            }
        } catch (Exception ignored) {}
    }

    private static void copyBytes(InputStream in, OutputStream out, long len) throws IOException {
        byte[] buf = new byte[8192];
        long remaining = len;
        while (remaining > 0) {
            int want = (int) Math.min(buf.length, remaining);
            int n = in.read(buf, 0, want);
            if (n < 0) throw new IOException("tar 数据不足");
            out.write(buf, 0, n);
            remaining -= n;
        }
    }

    private static void readExact(InputStream in, byte[] b) throws IOException {
        int off = 0;
        while (off < b.length) {
            int n = in.read(b, off, b.length - off);
            if (n < 0) throw new IOException("tar 数据不足");
            off += n;
        }
    }

    /** 读取并丢弃 len 字节（skip 不可靠，改用 read） */
    private static void drain(InputStream in, long len) throws IOException {
        byte[] buf = new byte[8192];
        long remaining = len;
        while (remaining > 0) {
            int want = (int) Math.min(buf.length, remaining);
            int n = in.read(buf, 0, want);
            if (n < 0) return;
            remaining -= n;
        }
    }

    private static int readFully(InputStream in, byte[] b) throws IOException {
        int off = 0;
        while (off < b.length) {
            int n = in.read(b, off, b.length - off);
            if (n < 0) return off == 0 ? -1 : off;
            off += n;
        }
        return b.length;
    }

    private static boolean isZeroBlock(byte[] b) {
        for (byte x : b) if (x != 0) return false;
        return true;
    }

    private static String readCString(byte[] b, int off, int len) {
        int end = off;
        int max = off + len;
        while (end < max && b[end] != 0) end++;
        return new String(b, off, end - off, StandardCharsets.UTF_8);
    }

    private static int parseOctal(byte[] b, int off, int len) {
        return (int) parseOctalLong(b, off, len);
    }

    private static long parseOctalLong(byte[] b, int off, int len) {
        long v = 0;
        for (int i = off; i < off + len && i < b.length; i++) {
            int ch = b[i];
            if (ch == ' ') continue;
            if (ch == 0) break;
            if (ch < '0' || ch > '7') continue;
            v = v * 8 + (ch - '0');
        }
        return v;
    }

    private static void deleteRecursively(File f) throws IOException {
        if (f == null || !f.exists()) return;
        // 用 rm -rf：正确删除含符号链接的目录，不跟随链接进入目标（File.isDirectory 会跟随链接导致删除失败）
        try {
            Process p = new ProcessBuilder("rm", "-rf", f.getAbsolutePath()).redirectErrorStream(true).start();
            drain(p.getInputStream());
            waitFor(p, 120);
        } catch (Throwable ignored) {}
        if (f.exists()) {
            javaDelete(f);
        }
    }

    /** 结束进程（兼容 minSdk 24：destroyForcibly 是 API 26）。 */
    private static void kill(Process p) {
        if (p == null) return;
        try {
            if (android.os.Build.VERSION.SDK_INT >= 26) p.destroyForcibly();
            else p.destroy();
        } catch (Throwable ignored) { }
    }

    /** 等待进程结束（兼容 minSdk 24，避免 Process.waitFor(timeout) 的 API 26 限制）。 */
    private static boolean waitFor(Process p, int seconds) {
        if (p == null) return false;
        long deadline = System.currentTimeMillis() + seconds * 1000L;
        while (System.currentTimeMillis() < deadline) {
            try {
                p.exitValue();
                return true;
            } catch (IllegalThreadStateException running) {
                try { Thread.sleep(60); } catch (InterruptedException e) { Thread.currentThread().interrupt(); return false; }
            } catch (Throwable ignored) {
                return false;
            }
        }
        return false;
    }

    /** 读空进程输出，兼容 Android 10 等没有 InputStream.readAllBytes() 的系统。 */
    private static void drain(java.io.InputStream in) {
        if (in == null) return;
        try {
            byte[] buf = new byte[8192];
            while (in.read(buf) != -1) { /* discard */ }
        } catch (Throwable ignored) { }
        try { in.close(); } catch (Throwable ignored) { }
    }

    /** 纯 Java 回退删除（避免跟随符号链接：用 lstat 判断是否符号链接） */
    private static void javaDelete(File f) {
        if (f == null || !f.exists()) return;
        if (f.isDirectory() && !isSymlink(f)) {
            File[] children = f.listFiles();
            if (children != null) for (File ch : children) javaDelete(ch);
        }
        f.delete();
    }

    /** 是否为符号链接（用 File.canRead + compare canonical，粗略判断，仅用于回退路径） */
    private static boolean isSymlink(File f) {
        try {
            return !f.getCanonicalPath().equals(f.getAbsolutePath());
        } catch (Exception e) {
            return false;
        }
    }

    // ==================== 命令执行（proot） ====================

    /** 在本地 rootfs 内执行命令。result: {ok, output, exit, msg} */
    public static void execCommand(Context c, String command, Consumer<Map<String, Object>> cb) {
        new Thread(() -> {
            Map<String, Object> result;
            sCancelRequested = false;
            try {
                if (!ensureReady(c)) {
                    result = hmap("ok", false, "msg", T.get(c, "tm_not_installed"));
                } else {
                    ensureCompatScripts(rootfsDir(c));
                    result = doExec(c, command, null);
                }
            } catch (Exception e) {
                result = hmap("ok", false, "msg", T.fmt(c, "tm_exec_fail_with_msg", e.getMessage()));
            }
            if (cb != null) cb.accept(result);
        }).start();
    }

    /** 流式执行：chunk 回调实时收到输出片段，done 回调收到最终结果。用于长命令的进度/日志上报。 */
    public static void execCommandStream(Context c, String command,
                                         Consumer<String> chunkCb, Consumer<Map<String, Object>> doneCb) {
        new Thread(() -> {
            Map<String, Object> result;
            sCancelRequested = false;
            try {
                if (!ensureReady(c)) {
                    result = hmap("ok", false, "msg", T.get(c, "tm_not_installed"));
                } else {
                    ensureCompatScripts(rootfsDir(c));
                    result = doExec(c, command, chunkCb);
                }
            } catch (Exception e) {
                result = hmap("ok", false, "msg", T.fmt(c, "tm_exec_fail_with_msg", e.getMessage()));
            }
            if (doneCb != null) doneCb.accept(result);
        }).start();
    }

    /**
     * 把 AI 工作区挂载进终端：宿主 /storage/emulated/0/deepseek_feiwu_v1/Workspace -> 终端内 /root/Workspace。
     * 两者是同一个目录（bind mount），任一侧写入另一侧立刻可见，实现双向打通。
     * 宿主目录不存在会尝试创建；任何异常都静默跳过，保证终端仍能启动。
     */
    private static void addWorkspaceBind(Context c, List<String> argv, File root) {
        try {
            File host = com.shuochen.util.StoragePaths.workspaceRoot();
            if (!host.exists() && !host.mkdirs()) return;
            if (!host.isDirectory()) return;
            // 确保终端内挂载点存在（proot 会把宿主目录覆盖绑定到此处）
            File mountPoint = new File(root, "root/Workspace");
            if (!mountPoint.exists()) mountPoint.mkdirs();
            argv.add("-b");
            argv.add(host.getAbsolutePath() + ":/root/Workspace");
        } catch (Throwable ignore) {
            // 无存储权限 / 目录不可写时跳过挂载，终端照常可用
        }
    }

    /**
     * 首次调用（尤其是 AI 直接调用终端工具）时自动安装/升级 rootfs，并等待完成。
     * 避免“AI 第一次调用就报终端未安装”，用户必须先手动打开终端页才行。
     */
    private static boolean ensureReady(Context c) {
        if (isInstalled(c)) return true;
        try {
            if (!sInstalling) install(c, null);
            long deadline = System.currentTimeMillis() + 100_000L;
            while (System.currentTimeMillis() < deadline) {
                if (isInstalled(c)) return true;
                Thread.sleep(400);
            }
        } catch (Throwable ignored) { }
        return isInstalled(c);
    }

    /**
     * 给 Alpine rootfs 补一个 apt 兼容入口：用户习惯 apt update/install 时自动映射到 apk，
     * 避免截图里那种 “apt: command not found”。同时补常用目录说明。
     */
    private static void ensureCompatScripts(File root) {
        try {
            File bin = new File(root, "usr/local/bin");
            if (!bin.exists()) bin.mkdirs();
            File apt = new File(bin, "apt");
            String script = "#!/bin/sh\n"
                    + "if ! command -v apk >/dev/null 2>&1; then echo 'apt: 当前 rootfs 没有 apk 包管理器'; exit 1; fi\n"
                    + "cmd=\"$1\"\n"
                    + "case \"$cmd\" in\n"
                    + "  update) shift; exec apk update \"$@\" ;;\n"
                    + "  upgrade) shift; exec apk upgrade \"$@\" ;;\n"
                    + "  install) shift\n"
                    + "    __args=\"\"\n"
                    + "    for __a in \"$@\"; do\n"
                    + "      case \"$__a\" in\n"
                    + "        python|python2) __a=python3 ;;\n"
                    + "        pip) __a=py3-pip ;;\n"
                    + "        node) __a=nodejs ;;\n"
                    + "        npm) __a=nodejs npm ;;\n"
                    + "      esac\n"
                    + "      __args=\"$__args $__a\"\n"
                    + "    done\n"
                    + "    exec apk add $__args ;;\n"
                    + "  remove|purge) shift; exec apk del \"$@\" ;;\n"
                    + "  search) shift; exec apk search \"$@\" ;;\n"
                    + "  list) shift; exec apk list \"$@\" ;;\n"
                    + "  *) exec apk \"$@\" ;;\n"
                    + "esac\n";
            writeScript(apt, script);
            // pkg 是 Termux 用户的习惯命令；内容与 apt 完全一致，避免 pkg: command not found
            writeScript(new File(bin, "pkg"), script);
            // Alpine 只提供 python3，补一个 python 入口；未安装时给出明确提示而不是 command not found
            writeScript(new File(bin, "python"),
                    "#!/bin/sh\n"
                            + "if command -v python3 >/dev/null 2>&1; then exec python3 \"$@\"; fi\n"
                            + "echo 'python 未安装，请先执行：apk add python3' >&2\n"
                            + "exit 127\n");
        } catch (Throwable ignored) { }
    }

    private static void writeScript(File f, String text) {
        try {
            if (f.isFile() && f.length() == text.length()) return;
            java.io.FileOutputStream fo = new java.io.FileOutputStream(f);
            fo.write(text.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            fo.close();
            f.setExecutable(true, false);
        } catch (Throwable ignored) {}
    }

    private static Map<String, Object> doExec(Context c, String command, Consumer<String> chunkCb) throws Exception {
        File proot = findProot(c);
        if (proot == null) {
            return hmap("ok", false, "msg", T.get(c, "tm_no_proot"));
        }
        List<String> argv = new ArrayList<>();
        argv.add(proot.getAbsolutePath());
        argv.add("-R"); argv.add(rootfsDir(c).getAbsolutePath());
        argv.add("-b"); argv.add("/proc");
        argv.add("-b"); argv.add("/dev");
        argv.add("-b"); argv.add("/sys");
        // 绑定宿主公共存储：终端里可直接 cd /storage/emulated/0/Download 等真实目录
        try {
            File shared = android.os.Environment.getExternalStorageDirectory();
            if (shared != null && shared.isDirectory() && shared.canRead()) {
                try {
                    new File(rootfsDir(c), "storage/emulated/0").mkdirs();
                    new File(rootfsDir(c), "sdcard").mkdirs();
                } catch (Throwable ignored) { }
                argv.add("-b");
                argv.add(shared.getAbsolutePath());
                argv.add("-b");
                argv.add(shared.getAbsolutePath() + ":/sdcard");
            }
        } catch (Throwable ignored) { }
        // 打通 AI 工作区：宿主 /storage/emulated/0/deepseek_feiwu_v1/Workspace -> 终端内 /root/Workspace
        // 同一目录双向实时同步：终端写入本地立刻可见，AI 工具写入终端立刻可见。失败则跳过，不影响终端。
        addWorkspaceBind(c, argv, rootfsDir(c));
        argv.add("/usr/bin/env");
        argv.add("-i");
        argv.add("HOME=/root");
        argv.add("PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin");
        argv.add("TERM=xterm");
        argv.add("LANG=C.UTF-8");
        // rootfs 可能为精简系统（如内置离线 Alpine）无 bash，动态选择 shell
        File root = rootfsDir(c);
        String shell = new File(root, "bin/bash").isFile() ? "/bin/bash" : "/bin/sh";
        argv.add(shell);
        argv.add("-lc");
        // 每条命令在同一个工作目录里启动；命令结束后把最终 pwd 写回 rootfs，
        // 下一条命令读取它，解决 `cd root` 后 `ls` 又回到 /root 的问题。
        String cwd = getCwd(c);
        String wrapped = "cd " + shellQuote(cwd) + " 2>/dev/null || cd /root\n"
                + command + "\n"
                + "__deepseek_status=$?\n"
                + "pwd > /root/.deepseek_cwd 2>/dev/null\n"
                + "exit $__deepseek_status\n";
        argv.add(wrapped);

        ProcessBuilder pb = new ProcessBuilder(argv);
        pb.redirectErrorStream(true);
        File ndir = nativeDir(c);
        File bdir = baseDir(c);
        bdir.mkdirs();
        // 告知 proot 内置 loader 与依赖库位置（APK 原生库目录）
        pb.environment().put("PROOT_LOADER", new File(ndir, "libproot_loader.so").getAbsolutePath());
        pb.environment().put("LD_LIBRARY_PATH", ndir.getAbsolutePath());
        // termux 版 proot 默认临时目录不存在，需指定一个可写的宿主目录
        pb.environment().put("PROOT_TMP_DIR", bdir.getAbsolutePath());
        Process p = pb.start();
        // 关键：交互式程序（python REPL / node / npm 询问）会等待 stdin。
        // 立即关闭子进程输入流，程序读到 EOF 就退出，不会把 UI 卡在“执行中”。
        try { p.getOutputStream().close(); } catch (Throwable ignored) {}
        sCurrentProcess = p;
        if (sCancelRequested) kill(p);
        // 关键：按字符流读取，不能按字节块 new String(...)。
        // apt/pip 输出中文或 emoji 时，一个 UTF-8 汉字常被 8192 字节边界切断，
        // 旧实现会在分块处生成 �，终端看起来“输出有问题/乱码”。
        char[] cbuf = new char[4096];
        StringBuilder captured = new StringBuilder();
        try (java.io.InputStreamReader reader = new java.io.InputStreamReader(
                p.getInputStream(), StandardCharsets.UTF_8)) {
            int n;
            while ((n = reader.read(cbuf)) != -1) {
                String part = new String(cbuf, 0, n);
                captured.append(part);
                if (chunkCb != null) chunkCb.accept(part);
                if (captured.length() > 200_000) {
                    kill(p);
                    break;
                }
            }
        }
        boolean finished = waitFor(p, 300);
        if (!finished) {
            kill(p);
            // destroyForcibly 后进程可能尚未真正退出，立即 exitValue() 会抛 IllegalThreadStateException
            waitFor(p, 5);
        }
        // 回写工作目录：即使是 cd /sdcard 这种命令，下一条命令也会从新目录开始
        try {
            File cwdFile = new File(rootfsDir(c), "root/.deepseek_cwd");
            if (cwdFile.isFile()) {
                String nw = new String(FileIo.readAllBytes(cwdFile), StandardCharsets.UTF_8).trim();
                if (nw.startsWith("/")) setCwd(c, nw);
            }
        } catch (Throwable ignored) {}
        String output = captured.toString();
        if (output.length() > 200_000) output = output.substring(0, 200_000) + T.get(c, "tm_output_cut");
        int exitCode = -1;
        try { exitCode = p.exitValue(); } catch (Exception ignored) { }
        if (sCurrentProcess == p) sCurrentProcess = null;
        boolean cancelled = sCancelRequested;
        sCancelRequested = false;
        return hmap("ok", true, "output", output, "exit", exitCode, "cancelled", cancelled);
    }

    private static String shellQuote(String s) {
        if (s == null || s.isEmpty()) return "''";
        return "'" + s.replace("'", "'\\''") + "'";
    }

    private static File findProot(Context c) {
        File bundled = prootFile(c);
        if (bundled.isFile()) {
            if (bundled.canExecute()) return bundled;
            // 文件在但执行位丢失（部分加固/系统解压场景）：补上执行位后重试
            try {
                if (bundled.setExecutable(true, false) && bundled.canExecute()) return bundled;
            } catch (Throwable ignored) {}
        }
        // 兜底：从 assets 释放内置 proot 到私有目录。加固工具可能加密/搬走 nativeLibraryDir 里的 so，
        // assets 里的这份是原始未加固二进制；rootfs 内的 busybox 也放私有目录且能执行，故此路径可行。
        File released = releaseAssetProot(c);
        if (released != null && released.isFile() && released.canExecute()) return released;
        // 尝试系统 proot
        try {
            Process p = new ProcessBuilder("proot", "--version").redirectErrorStream(true).start();
            drain(p.getInputStream());
            if (waitFor(p, 5) && p.exitValue() == 0) {
                return new File("proot");
            }
        } catch (Exception ignored) {}
        return null;
    }

    private static File releaseAssetProot(Context c) {
        try {
            File dir = new File(baseDir(c), "bin");
            File out = new File(dir, "proot");
            if (out.isFile() && out.canExecute()) return out;
            dir.mkdirs();
            if (out.exists() && !out.delete()) return null;
            InputStream in = null;
            try {
                in = c.getAssets().open(is32BitProcess() ? "terminal/proot32" : "terminal/proot");
                try (OutputStream os = new FileOutputStream(out)) {
                    byte[] buf = new byte[8192];
                    int n;
                    while ((n = in.read(buf)) != -1) os.write(buf, 0, n);
                }
            } finally {
                if (in != null) try { in.close(); } catch (Throwable ignored) {}
            }
            out.setReadable(true, false);
            out.setExecutable(true, false);
            out.setWritable(false, false);
            return out.isFile() && out.canExecute() ? out : null;
        } catch (Throwable t) {
            return null;
        }
    }

    // ==================== 文件操作（rootfs 内，本地） ====================

    private static File safeResolve(Context c, String path) {
        File base = rootfsDir(c).getAbsoluteFile();
        String p = path == null ? "" : path.trim();
        while (p.startsWith("/")) p = p.substring(1);
        // /root/Workspace 映射到宿主 AI 工作区（与 proot -b 保持一致，App 文件浏览器也能看到同一份文件）
        String wsPrefix = "root/Workspace";
        if (p.equals(wsPrefix) || p.startsWith(wsPrefix + "/")) {
            try {
                File host = com.shuochen.util.StoragePaths.workspaceRoot();
                if (!host.exists()) host.mkdirs();
                String rest = p.length() > wsPrefix.length() ? p.substring(wsPrefix.length() + 1) : "";
                File target = rest.isEmpty() ? host : new File(host, rest);
                String hp = host.getCanonicalPath();
                String tp = target.getCanonicalPath();
                if (!tp.equals(hp) && !tp.startsWith(hp + File.separator)) return null; // 防穿越
                return target;
            } catch (Exception e) {
                return null;
            }
        }
        File f = new File(base, p);
        try {
            String bp = base.getCanonicalPath();
            String fp = f.getCanonicalPath();
            if (!fp.equals(bp) && !fp.startsWith(bp + File.separator)) return null;
        } catch (IOException e) {
            return null;
        }
        return f;
    }

    /** 列出 rootfs 内某目录的直接子项 */
    public static List<Map<String, Object>> listFiles(Context c, String path) {
        List<Map<String, Object>> out = new ArrayList<>();
        File dir = safeResolve(c, path == null || path.trim().isEmpty() ? "/" : path);
        if (dir == null || !dir.isDirectory()) return out;
        File[] children = dir.listFiles();
        if (children == null) return out;
        java.util.Arrays.sort(children, java.util.Comparator.comparing(File::getName));
        for (File f : children) {
            Map<String, Object> m = new HashMap<>();
            m.put("name", f.getName());
            m.put("dir", f.isDirectory());
            m.put("size", f.isDirectory() ? 0 : f.length());
            m.put("path", relative(rootfsDir(c), f));
            out.add(m);
        }
        return out;
    }

    private static String relative(File base, File f) {
        try {
            String fPath = f.getCanonicalPath();
            // 宿主工作区内的文件：回写成终端内 /root/Workspace 路径，保证再次解析一致
            String hostWs = com.shuochen.util.StoragePaths.workspaceRoot().getCanonicalPath();
            if (fPath.equals(hostWs)) return "root/Workspace";
            if (fPath.startsWith(hostWs + File.separator)) {
                String rest = fPath.substring(hostWs.length());
                while (rest.startsWith("/") || rest.startsWith(File.separator)) rest = rest.substring(1);
                return "root/Workspace/" + rest;
            }
            String basePath = base.getCanonicalPath();
            if (fPath.startsWith(basePath)) {
                String rel = fPath.substring(basePath.length());
                while (rel.startsWith("/") || rel.startsWith(File.separator)) rel = rel.substring(1);
                return rel;
            }
            return f.getName();
        } catch (Exception e) {
            return f.getName();
        }
    }

    /** 读取 rootfs 内文本文件 */
    public static Map<String, Object> readFile(Context c, String path) {
        File f = safeResolve(c, path);
        if (f == null || !f.isFile()) return hmap("ok", false, "msg", T.get(c, "tm_file_absent"));
        try {
            return hmap("ok", true, "content", new String(readBytes(f), StandardCharsets.UTF_8));
        } catch (IOException e) {
            return hmap("ok", false, "msg", T.get(c, "common_read_fail"));
        }
    }

    /** 写入 rootfs 内文件 */
    public static Map<String, Object> writeFile(Context c, String path, String content) {
        File f = safeResolve(c, path);
        if (f == null) return hmap("ok", false, "msg", T.get(c, "tm_bad_path"));
        try {
            if (f.getParentFile() != null) f.getParentFile().mkdirs();
            writeBytes(f, (content == null ? "" : content).getBytes(StandardCharsets.UTF_8));
            return hmap("ok", true, "size", f.length());
        } catch (IOException e) {
            return hmap("ok", false, "msg", T.fmt(c, "tm_write_fail_with_msg", e.getMessage()));
        }
    }

    /** 编辑 rootfs 内文件（查找替换） */
    public static Map<String, Object> editFile(Context c, String path, String find, String replace) {
        File f = safeResolve(c, path);
        if (f == null || !f.isFile()) return hmap("ok", false, "msg", T.get(c, "tm_file_absent"));
        if (find == null || find.isEmpty()) return hmap("ok", false, "msg", T.get(c, "tm_find_empty"));
        try {
            String content = new String(readBytes(f), StandardCharsets.UTF_8);
            if (!content.contains(find)) return hmap("ok", false, "msg", T.get(c, "tm_find_not_found"));
            writeBytes(f, content.replace(find, replace == null ? "" : replace).getBytes(StandardCharsets.UTF_8));
            return hmap("ok", true);
        } catch (IOException e) {
            return hmap("ok", false, "msg", T.get(c, "tm_replace_fail"));
        }
    }

    /** 读取 rootfs 内文件原始字节（用于导出到本地） */
    public static byte[] readBinary(Context c, String path) {
        File f = safeResolve(c, path);
        if (f == null || !f.isFile()) return null;
        try {
            return readBytes(f);
        } catch (IOException e) {
            return null;
        }
    }

    private static byte[] readBytes(File f) throws IOException {
        try (InputStream in = new FileInputStream(f)) {
            java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) != -1) bos.write(buf, 0, n);
            return bos.toByteArray();
        }
    }

    private static void writeBytes(File f, byte[] data) throws IOException {
        try (OutputStream out = new FileOutputStream(f)) {
            out.write(data);
        }
    }
}
