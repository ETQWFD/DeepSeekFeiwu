package com.shuochen.util;

import android.content.Context;
import android.os.Build;
import android.os.Environment;

import java.io.File;

/**
 * AI 本地文件统一存放根目录：/storage/emulated/0/deepseek_feiwu_v1
 * <p>
 * 结构：
 *   deepseek_feiwu_v1/Workspace/conv_<对话ID>/   对话项目文件（每个对话一个文件夹，分类清晰）
 *   deepseek_feiwu_v1/PNG/                       AI 生成图片存放位置
 * <p>
 * 目录不存在时自动创建。Android 11+ 需要“所有文件访问”权限（MANAGE_EXTERNAL_STORAGE），
 * 否则 File 写入系统公共目录会失败；旧版本走 WRITE_EXTERNAL_STORAGE 运行时授权。
 */
public final class StoragePaths {
    private StoragePaths() {}

    /** 新品牌目录名 */
    public static final String DIR_NAME = "deepseek_feiwu_v1";
    /** 旧版目录名（升级时自动迁移） */
    private static final String LEGACY_DIR_NAME = "StRCode";

    /** /storage/emulated/0/deepseek_feiwu_v1（首次升级时把旧 StRCode 目录整体改名迁移） */
    public static File root() {
        File dir = new File(Environment.getExternalStorageDirectory(), DIR_NAME);
        File legacy = new File(Environment.getExternalStorageDirectory(), LEGACY_DIR_NAME);
        if (!dir.exists() && legacy.isDirectory()) {
            try { legacy.renameTo(dir); } catch (Throwable ignored) { }
        }
        if (dir.exists()) return dir;
        // 改名失败（跨分区/被占用）时继续用旧目录，保证功能不丢
        return legacy.isDirectory() ? legacy : dir;
    }

    /** deepseek_feiwu_v1/Workspace */
    public static File workspaceRoot() {
        return new File(root(), "Workspace");
    }

    /** 指定对话的项目工作区（Workspace/conv_<id>） */
    public static File convWorkspace(long convId) {
        return new File(workspaceRoot(), "conv_" + convId);
    }

    /** 生成图片目录（deepseek_feiwu_v1/PNG） */
    public static File pngDir() {
        return new File(root(), "PNG");
    }

    /** 创建全部根目录（deepseek_feiwu_v1 / Workspace / PNG），返回是否成功 */
    public static boolean ensureRoots() {
        try {
            File r = root();
            if (!r.exists() && !r.mkdirs()) return false;
            File w = workspaceRoot();
            if (!w.exists() && !w.mkdirs()) return false;
            // 空工作区放一份说明：终端 ls 不再是一片空白，也告诉用户 AI 与终端共享此目录
            try {
                File[] existing = w.listFiles();
                if (existing == null || existing.length == 0) {
                    File readme = new File(w, "README_工作区说明.txt");
                    java.io.FileOutputStream fo = new java.io.FileOutputStream(readme);
                    fo.write(("这是 deepseek_feiwu_v1 的共享工作区。\n"
                            + "AI 创建的文件会出现在这里；终端里对应路径是 /root/Workspace。\n"
                            + "终端也可以直接访问 /storage/emulated/0/Download 等手机目录。\n")
                            .getBytes(java.nio.charset.StandardCharsets.UTF_8));
                    fo.close();
                }
            } catch (Throwable ignored) { }
            File p = pngDir();
            if (!p.exists() && !p.mkdirs()) return false;
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    /** 是否拥有公共存储写入权限：Android 11+ 看“所有文件访问”，旧版看 WRITE_EXTERNAL_STORAGE */
    public static boolean hasFullAccess(Context c) {
        if (Build.VERSION.SDK_INT >= 30) {
            return Environment.isExternalStorageManager();
        }
        return android.content.pm.PackageManager.PERMISSION_GRANTED ==
                c.checkSelfPermission(android.Manifest.permission.WRITE_EXTERNAL_STORAGE);
    }
}