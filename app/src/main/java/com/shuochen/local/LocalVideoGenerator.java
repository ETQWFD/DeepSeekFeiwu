package com.shuochen.local;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaCodecList;
import android.media.MediaFormat;
import android.media.MediaMuxer;

import java.io.File;
import java.nio.ByteBuffer;

/**
 * 无密钥视频兜底：先用内置免费 Flux 生成一张关键画面，再用本地 MediaCodec 做
 * 5 秒缓慢推镜（Ken Burns）编码成 H.264 MP4。
 *
 * 不依赖任何不稳定的“免费视频 API”，离线也能完成编码；如果用户配置了视频接口，
 * 后续可在同一入口优先走用户接口。输出为静音 MP4，避免引入额外音频编码复杂度。
 */
public final class LocalVideoGenerator {
    public interface Progress { void on(int percent, String stage); }

    public static final class Result {
        public File file;
        public String note;
    }

    private LocalVideoGenerator() {}

    public static Result generate(Context c, String prompt, Progress p) throws Exception {
        if (p != null) p.on(3, "正在生成关键画面");
        ImageGenUtil.Out img = ImageGenUtil.generateFree(c, prompt, "16:9",
                (percent, stage) -> { if (p != null) p.on(5 + percent / 4, stage); });
        if (img == null || img.file == null || !img.file.isFile()) {
            throw new Exception("关键画面生成失败");
        }
        if (p != null) p.on(32, "正在准备视频编码");
        Bitmap src = android.graphics.BitmapFactory.decodeFile(img.file.getAbsolutePath());
        if (src == null) throw new Exception("关键画面解码失败");

        int w = 960, h = 540, fps = 15, seconds = 5;
        File dir = new File(c.getFilesDir(), "videos");
        if (!dir.exists()) dir.mkdirs();
        File out = new File(dir, "dw_video_" + System.currentTimeMillis() + ".mp4");

        MediaCodec codec = null;
        MediaMuxer muxer = null;
        try {
            MediaFormat fmt = MediaFormat.createVideoFormat("video/avc", w, h);
            fmt.setInteger(MediaFormat.KEY_BIT_RATE, 3_500_000);
            fmt.setInteger(MediaFormat.KEY_FRAME_RATE, fps);
            fmt.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1);
            fmt.setInteger(MediaFormat.KEY_COLOR_FORMAT,
                    MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420SemiPlanar);
            codec = createYuvEncoder();
            codec.configure(fmt, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
            codec.start();

            muxer = new MediaMuxer(out.getAbsolutePath(), MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
            int track = -1;
            boolean muxerStarted = false;
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            int frames = fps * seconds;
            long frameUs = 1_000_000L / fps;
            Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);
            Bitmap canvasBmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            int[] argb = new int[w * h];

            for (int i = 0; i < frames; i++) {
                float t = i / (float) Math.max(1, frames - 1);
                float zoom = 1.0f + 0.16f * t;
                Canvas canvas = new Canvas(canvasBmp);
                canvas.drawColor(0xFF000000);
                float sw = src.getWidth() / zoom, sh = src.getHeight() / zoom;
                float left = (src.getWidth() - sw) * (0.35f + 0.3f * t);
                float top = (src.getHeight() - sh) * 0.5f;
                Rect srcRect = new Rect((int) left, (int) top,
                        (int) (left + sw), (int) (top + sh));
                canvas.drawBitmap(src, srcRect, new Rect(0, 0, w, h), paint);
                canvasBmp.getPixels(argb, 0, w, 0, 0, w, h);
                byte[] yuv = argbToNv12(argb, w, h);

                int in = codec.dequeueInputBuffer(20_000);
                if (in >= 0) {
                    ByteBuffer buf = codec.getInputBuffer(in);
                    if (buf != null) {
                        buf.clear();
                        buf.put(yuv);
                        codec.queueInputBuffer(in, 0, yuv.length, i * frameUs, 0);
                    }
                }
                while (true) {
                    int oi = codec.dequeueOutputBuffer(info, 0);
                    if (oi == MediaCodec.INFO_TRY_AGAIN_LATER) break;
                    if (oi == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        if (!muxerStarted) {
                            track = muxer.addTrack(codec.getOutputFormat());
                            muxer.start();
                            muxerStarted = true;
                        }
                        continue;
                    }
                    if (oi < 0) continue;
                    ByteBuffer ob = codec.getOutputBuffer(oi);
                    if (ob != null && info.size > 0 && (info.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0
                            && muxerStarted) {
                        ob.position(info.offset);
                        ob.limit(info.offset + info.size);
                        muxer.writeSampleData(track, ob, info);
                    }
                    codec.releaseOutputBuffer(oi, false);
                    if ((info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) break;
                }
                if (p != null) p.on(35 + (int) (60f * (i + 1) / frames), "正在编码视频");
            }

            int in = codec.dequeueInputBuffer(120_000);
            if (in >= 0) codec.queueInputBuffer(in, 0, 0, frames * frameUs,
                    MediaCodec.BUFFER_FLAG_END_OF_STREAM);
            long deadline = System.currentTimeMillis() + 20_000;
            while (System.currentTimeMillis() < deadline) {
                int oi = codec.dequeueOutputBuffer(info, 10_000);
                if (oi == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED && !muxerStarted) {
                    track = muxer.addTrack(codec.getOutputFormat());
                    muxer.start();
                    muxerStarted = true;
                    continue;
                }
                if (oi < 0) continue;
                ByteBuffer ob = codec.getOutputBuffer(oi);
                if (ob != null && info.size > 0 && muxerStarted
                        && (info.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0) {
                    ob.position(info.offset);
                    ob.limit(info.offset + info.size);
                    muxer.writeSampleData(track, ob, info);
                }
                codec.releaseOutputBuffer(oi, false);
                if ((info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) break;
            }
            if (!muxerStarted) throw new Exception("编码器没有产出视频轨道");
            if (p != null) p.on(98, "正在收尾");
            Result r = new Result();
            r.file = out;
            r.note = "内置免费通道（Flux 关键画面 + 本地推镜编码）";
            src.recycle();
            canvasBmp.recycle();
            return r;
        } finally {
            try { if (codec != null) { codec.stop(); codec.release(); } } catch (Throwable ignored) { }
            try { if (muxer != null) muxer.stop(); } catch (Throwable ignored) { }
            try { if (muxer != null) muxer.release(); } catch (Throwable ignored) { }
        }
    }


    /** 优先挑支持 YUV420SemiPlanar 输入的 H.264 编码器，避免部分硬件编码器只吃 Surface。 */
    private static MediaCodec createYuvEncoder() throws Exception {
        MediaCodecList list = new MediaCodecList(MediaCodecList.REGULAR_CODECS);
        for (MediaCodecInfo info : list.getCodecInfos()) {
            if (info == null || !info.isEncoder()) continue;
            for (String type : info.getSupportedTypes()) {
                if (!"video/avc".equalsIgnoreCase(type)) continue;
                try {
                    MediaCodecInfo.CodecCapabilities caps = info.getCapabilitiesForType(type);
                    for (int color : caps.colorFormats) {
                        if (color == MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420SemiPlanar) {
                            return MediaCodec.createByCodecName(info.getName());
                        }
                    }
                } catch (Throwable ignored) { }
            }
        }
        return MediaCodec.createEncoderByType("video/avc");
    }

    /** ARGB -> NV12（YUV420SemiPlanar）：Y 平面逐像素，UV 平面 2x2 取样。 */
    private static byte[] argbToNv12(int[] argb, int w, int h) {
        byte[] out = new byte[w * h * 3 / 2];
        // Y 平面：必须逐像素写入，不能按 2x2 块连写 4 个，否则行与行错位出现条纹。
        for (int j = 0; j < h; j++) {
            int row = j * w;
            for (int i = 0; i < w; i++) {
                int p = argb[row + i];
                int r = (p >> 16) & 255;
                int g = (p >> 8) & 255;
                int b = p & 255;
                out[row + i] = (byte) ((66 * r + 129 * g + 25 * b + 128) / 256 + 16);
            }
        }
        int uvIndex = w * h;
        for (int j = 0; j < h; j += 2) {
            for (int i = 0; i < w; i += 2) {
                int p0 = argb[j * w + i];
                int p1 = argb[j * w + Math.min(i + 1, w - 1)];
                int p2 = argb[Math.min(j + 1, h - 1) * w + i];
                int p3 = argb[Math.min(j + 1, h - 1) * w + Math.min(i + 1, w - 1)];
                int r = (((p0 >> 16) & 255) + ((p1 >> 16) & 255) + ((p2 >> 16) & 255) + ((p3 >> 16) & 255)) / 4;
                int g = (((p0 >> 8) & 255) + ((p1 >> 8) & 255) + ((p2 >> 8) & 255) + ((p3 >> 8) & 255)) / 4;
                int b = ((p0 & 255) + (p1 & 255) + (p2 & 255) + (p3 & 255)) / 4;
                out[uvIndex++] = (byte) ((-38 * r - 74 * g + 112 * b + 128) / 256 + 128);
                out[uvIndex++] = (byte) ((112 * r - 94 * g - 18 * b + 128) / 256 + 128);
            }
        }
        return out;
    }

}
