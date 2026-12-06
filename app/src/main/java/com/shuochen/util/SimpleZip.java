package com.shuochen.util;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.Inflater;

/**
 * 宽松 ZIP 读取器：只依赖中央目录，不依赖 ZipFile / ZipInputStream。
 *
 * Android 的 ZipInputStream 遇到「STORED + data descriptor（flag bit 3）」会抛
 * "only DEFLATED entries can have EXT descriptor"，而网页版 DeepSeek 导出的 ZIP
 * 恰好可能是这种写法。中央目录里保存了真实的 compressed/uncompressed size，
 * 因此直接按中央目录定位 local header 再解压即可，完全绕开数据描述符问题。
 *
 * 支持 store / deflate；不支持加密、ZIP64 超长条目（导出包不会用到）。
 */
public final class SimpleZip {

    public static final class Entry {
        public String name;
        public int method;
        public long compressedSize;
        public long uncompressedSize;
        public long localOffset;
    }

    private SimpleZip() {}

    public static List<Entry> entries(byte[] zip) throws IOException {
        if (zip == null || zip.length < 22) throw new IOException("压缩包为空或过短");
        int eocd = -1;
        int start = Math.max(0, zip.length - 65557);
        for (int i = zip.length - 22; i >= start; i--) {
            if (u32(zip, i) == 0x06054b50L) { eocd = i; break; }
        }
        if (eocd < 0) throw new IOException("不是有效的 ZIP：找不到中央目录");
        int count = u16(zip, eocd + 10);
        long cdSize = u32(zip, eocd + 12);
        long cdOffset = u32(zip, eocd + 16);
        if (count <= 0) return new ArrayList<>();
        if (cdOffset < 0 || cdOffset >= zip.length) throw new IOException("ZIP 中央目录偏移无效");
        int p = (int) cdOffset;
        List<Entry> out = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            if (p + 46 > zip.length || u32(zip, p) != 0x02014b50L) break;
            Entry e = new Entry();
            e.method = u16(zip, p + 10);
            e.compressedSize = u32(zip, p + 20);
            e.uncompressedSize = u32(zip, p + 24);
            int nameLen = u16(zip, p + 28);
            int extraLen = u16(zip, p + 30);
            int commentLen = u16(zip, p + 32);
            e.localOffset = u32(zip, p + 42);
            if (p + 46 + nameLen > zip.length) break;
            e.name = new String(zip, p + 46, nameLen, StandardCharsets.UTF_8);
            // ZIP64 暂不处理；遇到 0xFFFFFFFF 的条目跳过，避免读错
            if (e.compressedSize == 0xFFFFFFFFL || e.uncompressedSize == 0xFFFFFFFFL
                    || e.localOffset == 0xFFFFFFFFL) {
                p += 46 + nameLen + extraLen + commentLen;
                continue;
            }
            out.add(e);
            p += 46 + nameLen + extraLen + commentLen;
        }
        if (out.isEmpty()) throw new IOException("ZIP 里没有可读取的文件");
        return out;
    }

    public static byte[] read(byte[] zip, Entry e) throws IOException {
        int p = (int) e.localOffset;
        if (p < 0 || p + 30 > zip.length || u32(zip, p) != 0x04034b50L) {
            throw new IOException("ZIP 条目头无效：" + e.name);
        }
        int nameLen = u16(zip, p + 26);
        int extraLen = u16(zip, p + 28);
        int data = p + 30 + nameLen + extraLen;
        long len = e.compressedSize;
        if (len < 0 || data < 0 || data + len > zip.length) {
            // 某些导出器的中央目录大小不可信：退化为 local header 大小
            len = Math.min(zip.length - data, Math.max(0, e.compressedSize));
        }
        if (len <= 0) return new byte[0];
        if (e.method == 0) {
            byte[] out = new byte[(int) len];
            System.arraycopy(zip, data, out, 0, out.length);
            return out;
        }
        if (e.method != 8) throw new IOException("不支持的 ZIP 压缩方式：" + e.method);
        Inflater inf = new Inflater(true);
        try {
            inf.setInput(zip, data, (int) len);
            ByteArrayOutputStream bos = new ByteArrayOutputStream(
                    (int) Math.min(Math.max(e.uncompressedSize, 4096), 8L * 1024 * 1024));
            byte[] buf = new byte[8192];
            while (!inf.finished()) {
                int n = inf.inflate(buf);
                if (n == 0) {
                    if (inf.needsInput() || inf.needsDictionary()) break;
                } else {
                    bos.write(buf, 0, n);
                    if (bos.size() > 100L * 1024 * 1024) throw new IOException("ZIP 条目过大");
                }
            }
            return bos.toByteArray();
        } catch (java.util.zip.DataFormatException ex) {
            throw new IOException("ZIP 解压失败：" + ex.getMessage());
        } finally {
            inf.end();
        }
    }

    private static int u16(byte[] b, int p) {
        if (p < 0 || p + 2 > b.length) return 0;
        return (b[p] & 0xFF) | ((b[p + 1] & 0xFF) << 8);
    }

    private static long u32(byte[] b, int p) {
        if (p < 0 || p + 4 > b.length) return -1;
        return (b[p] & 0xFFL)
                | ((b[p + 1] & 0xFFL) << 8)
                | ((b[p + 2] & 0xFFL) << 16)
                | ((b[p + 3] & 0xFFL) << 24);
    }
}
