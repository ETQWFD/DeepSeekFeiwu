package com.shuochen.util;

import android.content.Context;
import android.media.MediaCodec;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.media.MediaPlayer;
import android.net.Uri;
import android.provider.OpenableColumns;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.List;

/** 本机声音样本：导入/录制、试听、按样本估算朗读音调。样本不上传云端。 */
public final class VoiceSampleUtil {
    private static MediaPlayer player;

    private VoiceSampleUtil() {}

    public static File dir(Context c) {
        File d = new File(c.getFilesDir(), "voice");
        if (!d.exists()) d.mkdirs();
        return d;
    }

    public static File current(Context c) {
        String p = Config.getVoiceSamplePath(c);
        if (p.isEmpty()) return null;
        File f = new File(p);
        return f.exists() ? f : null;
    }

    public static File copyFromUri(Context c, Uri uri) throws Exception {
        String name = "voice_sample.m4a";
        try (android.database.Cursor cur = c.getContentResolver().query(uri, null, null, null, null)) {
            if (cur != null && cur.moveToFirst()) {
                int i = cur.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                if (i >= 0) {
                    String n = cur.getString(i);
                    if (n != null && !n.isEmpty()) name = n;
                }
            }
        }
        String ext = "";
        int dot = name.lastIndexOf('.');
        if (dot >= 0) ext = name.substring(dot).replaceAll("[^A-Za-z0-9.]", "");
        File out = new File(dir(c), "sample_" + System.currentTimeMillis() + ext);
        try (InputStream in = c.getContentResolver().openInputStream(uri);
             FileOutputStream fos = new FileOutputStream(out)) {
            if (in == null) throw new Exception("无法读取音频");
            byte[] buf = new byte[32 * 1024];
            long total = 0;
            int n;
            while ((n = in.read(buf)) != -1) {
                total += n;
                if (total > 20L * 1024 * 1024) throw new Exception("音频超过 20MB");
                fos.write(buf, 0, n);
            }
        }
        if (out.length() < 512) { out.delete(); throw new Exception("音频为空"); }
        Config.setVoiceSamplePath(c, out.getAbsolutePath());
        Config.setVoiceSampleName(c, name);
        return out;
    }

    public static void play(Context c, File f) {
        stop();
        try {
            player = new MediaPlayer();
            player.setDataSource(f.getAbsolutePath());
            player.setOnCompletionListener(mp -> stop());
            player.prepare();
            player.start();
        } catch (Throwable t) {
            stop();
        }
    }

    public static void stop() {
        try { if (player != null) { player.stop(); player.release(); } } catch (Throwable ignored) { }
        player = null;
    }

    /**
     * 解码前几秒音频，用自相关估算基频，再折算成系统 TTS 的 pitch。
     * 不是声纹克隆，只让朗读音调更接近样本，样本不离开本机。
     */
    public static float estimatePitch(File f) throws Exception {
        short[] pcm = decodePcm(f, 6);
        if (pcm == null || pcm.length < 4000) throw new Exception("音频太短，录 3 秒以上");
        double rms = 0;
        for (short s : pcm) rms += (double) s * s;
        rms = Math.sqrt(rms / pcm.length);
        if (rms < 150) throw new Exception("音量太小，靠近麦克风重录");
        int sr = decodeSampleRate;
        if (sr <= 0) sr = 16000;
        int minLag = Math.max(2, sr / 400);
        int maxLag = Math.min(pcm.length / 3, sr / 65);
        int window = Math.min(4096, pcm.length / 2);
        int bestLag = -1;
        double best = 0;
        for (int lag = minLag; lag <= maxLag; lag++) {
            double xy = 0, xx = 0, yy = 0;
            for (int i = 0; i < window; i++) {
                double a = pcm[i];
                double b = pcm[i + lag];
                xy += a * b;
                xx += a * a;
                yy += b * b;
            }
            double corr = (xx <= 0 || yy <= 0) ? 0 : xy / Math.sqrt(xx * yy);
            if (corr > best) { best = corr; bestLag = lag; }
        }
        if (bestLag <= 0 || best < 0.25) throw new Exception("没听清，换个安静环境重录");
        double f0 = (double) sr / bestLag;
        if (f0 < 65 || f0 > 400) throw new Exception("样本音高超出范围");
        double ratio = f0 / 180.0;
        if (ratio < 0.7) ratio = 0.7;
        if (ratio > 1.35) ratio = 1.35;
        return (float) ratio;
    }

    private static int decodeSampleRate;

    private static short[] decodePcm(File f, int seconds) throws Exception {
        MediaExtractor ex = new MediaExtractor();
        MediaCodec codec = null;
        try {
            ex.setDataSource(f.getAbsolutePath());
            int track = -1;
            MediaFormat fmt = null;
            for (int i = 0; i < ex.getTrackCount(); i++) {
                MediaFormat mf = ex.getTrackFormat(i);
                String mime = mf.getString(MediaFormat.KEY_MIME);
                if (mime != null && mime.startsWith("audio/")) { track = i; fmt = mf; break; }
            }
            if (track < 0 || fmt == null) throw new Exception("不是音频文件");
            ex.selectTrack(track);
            String mime = fmt.getString(MediaFormat.KEY_MIME);
            codec = MediaCodec.createDecoderByType(mime);
            codec.configure(fmt, null, null, 0);
            codec.start();

            int sr = fmt.containsKey(MediaFormat.KEY_SAMPLE_RATE) ? fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE) : 16000;
            int channels = fmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT) ? fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT) : 1;
            decodeSampleRate = sr;
            int maxSamples = sr * seconds;
            List<Short> out = new ArrayList<>(Math.min(maxSamples, 48000 * 6));
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            boolean inputDone = false;
            boolean outputDone = false;
            long deadline = System.currentTimeMillis() + 15000;
            while (!outputDone && System.currentTimeMillis() < deadline && out.size() < maxSamples) {
                if (!inputDone) {
                    int in = codec.dequeueInputBuffer(10000);
                    if (in >= 0) {
                        ByteBuffer ib = codec.getInputBuffer(in);
                        int sz = ib == null ? -1 : ex.readSampleData(ib, 0);
                        if (sz < 0) {
                            codec.queueInputBuffer(in, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                            inputDone = true;
                        } else {
                            codec.queueInputBuffer(in, 0, sz, ex.getSampleTime(), 0);
                            ex.advance();
                        }
                    }
                }
                int idx = codec.dequeueOutputBuffer(info, 10000);
                if (idx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    MediaFormat of = codec.getOutputFormat();
                    if (of.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                        sr = of.getInteger(MediaFormat.KEY_SAMPLE_RATE);
                        decodeSampleRate = sr;
                    }
                    if (of.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) channels = of.getInteger(MediaFormat.KEY_CHANNEL_COUNT);
                } else if (idx >= 0) {
                    ByteBuffer ob = codec.getOutputBuffer(idx);
                    if (ob != null && info.size > 0) {
                        ob.position(info.offset);
                        ob.limit(info.offset + info.size);
                        ByteBuffer le = ob.order(ByteOrder.LITTLE_ENDIAN);
                        while (le.remaining() >= 2 && out.size() < maxSamples) {
                            short s = le.getShort();
                            if (channels <= 1) {
                                out.add(s);
                            } else {
                                // 多声道只取第一声道
                                out.add(s);
                                for (int ch = 1; ch < channels && le.remaining() >= 2; ch++) le.getShort();
                            }
                        }
                    }
                    codec.releaseOutputBuffer(idx, false);
                    if ((info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) outputDone = true;
                }
            }
            short[] arr = new short[out.size()];
            for (int i = 0; i < arr.length; i++) arr[i] = out.get(i);
            return arr;
        } finally {
            try { if (codec != null) { codec.stop(); codec.release(); } } catch (Throwable ignored) { }
            try { ex.release(); } catch (Throwable ignored) { }
        }
    }
}
