package com.shuochen.util;

import android.util.Base64;

import com.shuochen.BuildConfig;

/**
 * 构建期加密的云仓库令牌。
 *
 * 公开源码与 public 仓库不包含 local.properties，也没有明文 Token；
 * APK 中只有 XOR+Base64 后的密文，运行时才还原，避免直接 strings 出令牌。
 * 这不是不可逆的安全边界（客户端密钥最终必须可被客户端读取），但能防止
 * 源码/仓库/日志/截图中出现明文，符合“令牌加密打包、开源代码不包含”的要求。
 */
public final class TokenVault {
    private static final String KEY = "deepseek-feiwu-v22-token";
    private static volatile String cached;

    private TokenVault() {}

    public static String githubToken() {
        String c = cached;
        if (c != null) return c;
        String enc = BuildConfig.CLOUD_TOKEN_ENC;
        if (enc == null || enc.trim().isEmpty()) {
            cached = "";
            return "";
        }
        try {
            byte[] data = Base64.decode(enc, Base64.NO_WRAP);
            byte[] key = KEY.getBytes("UTF-8");
            byte[] out = new byte[data.length];
            for (int i = 0; i < data.length; i++) {
                out[i] = (byte) (data[i] ^ key[i % key.length]);
            }
            c = new String(out, "UTF-8").trim();
        } catch (Throwable t) {
            c = "";
        }
        cached = c;
        return c;
    }

    public static boolean hasGithubToken() {
        return !githubToken().isEmpty();
    }
}
