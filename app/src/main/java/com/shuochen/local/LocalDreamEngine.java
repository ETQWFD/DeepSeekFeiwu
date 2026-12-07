package com.shuochen.local;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.PowerManager;
import android.util.Base64;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.shuochen.util.AppLog;
import com.shuochen.util.Config;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.concurrent.TimeUnit;

import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;

/**
 * Local Dream / SD1.5 MNN 本地图片引擎。
 *
 * 复用 Local Dream 的 libstable_diffusion_core.so（MIT，同一个开发者 ET），
 * 以子进程方式启动 /generate HTTP 服务；模型目录使用 sd15cpu 六件套：
 * tokenizer.json / clip_v2.mnn / pos_emb.bin / token_emb.bin / unet.mnn /
 * vae_encoder.mnn / vae_decoder.mnn。
 *
 * 32 位设备内存紧张，默认 256×256；64 位 512×512。生成完成后关闭子进程释放内存。
 */
public final class LocalDreamEngine {
    private static final String TAG = "LocalDream";
    private static final MediaType JSON = MediaType.parse("application/json; charset=utf-8");
    private static final OkHttpClient HTTP = new OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(600, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .build();

    private LocalDreamEngine() {}

    /** Process.isAlive 是 API 26；Android 8.0/8.1 用 exitValue 判断。 */
    private static boolean alive(Process p) {
        try {
            p.exitValue();
            return false;
        } catch (IllegalThreadStateException e) {
            return true;
        }
    }

    public static boolean isReady(Context c) {
        return Config.isLocalImageMode(c);
    }

    public static synchronized ImageGenUtil.Out generate(Context c, String prompt, String ratio,
                                                          ImageGenUtil.Progress p) throws Exception {
        File dir = new File(Config.getLocalImageModelDir(c));
        if (!Config.isLocalImageMode(c)) throw new Exception("本地图片模型文件不完整");
        File exe = new File(c.getApplicationInfo().nativeLibraryDir, "libstable_diffusion_core.so");
        if (!exe.isFile()) throw new Exception("当前构建没有图片推理库");
        try { exe.setExecutable(true, false); } catch (Throwable ignored) { }

        boolean is64 = android.os.Process.is64Bit();
        int side = is64 ? 512 : 256;
        int port = freePort(18081);
        Process proc = null;
        Deque<String> logs = new ArrayDeque<>();
        PowerManager.WakeLock wake = null;
        try {
            PowerManager pm = (PowerManager) c.getSystemService(Context.POWER_SERVICE);
            if (pm != null) {
                wake = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "deepseek:localdream");
                wake.setReferenceCounted(false);
                wake.acquire(10 * 60 * 1000L);
            }
            if (p != null) p.on(4, "正在启动本地图片引擎");
            ProcessBuilder pb = new ProcessBuilder(
                    exe.getAbsolutePath(),
                    "--type", "sd15cpu",
                    "--model_dir", dir.getAbsolutePath(),
                    "--port", String.valueOf(port),
                    "--no_img2img");
            pb.directory(exe.getParentFile());
            pb.redirectErrorStream(true);
            String sysLib = is64 ? "lib64" : "lib";
            pb.environment().put("LD_LIBRARY_PATH",
                    exe.getParent() + ":/system/" + sysLib + ":/vendor/" + sysLib + ":/vendor/" + sysLib + "/egl");
            int cores = Runtime.getRuntime().availableProcessors();
            int threads = Math.max(2, Math.min(6, cores > 4 ? cores - 2 : cores));
            pb.environment().put("RAYON_NUM_THREADS", String.valueOf(threads));
            pb.environment().put("RAYON_RS_NUM_CPUS", String.valueOf(threads));
            pb.environment().put("OMP_NUM_THREADS", String.valueOf(threads));
            proc = pb.start();
            final Process fproc = proc;
            Thread logReader = new Thread(() -> {
                try (BufferedReader r = new BufferedReader(new InputStreamReader(
                        fproc.getInputStream(), StandardCharsets.UTF_8))) {
                    String line;
                    while ((line = r.readLine()) != null) {
                        synchronized (logs) {
                            logs.addLast(line);
                            while (logs.size() > 40) logs.removeFirst();
                        }
                        AppLog.i(TAG, line);
                    }
                } catch (Throwable ignored) { }
            }, "localdream-log");
            logReader.setDaemon(true);
            logReader.start();

            if (p != null) p.on(8, "正在加载 SD1.5（首次较慢）");
            long deadline = System.currentTimeMillis() + 180_000L;
            long lastTip = 0;
            boolean up = false;
            while (System.currentTimeMillis() < deadline) {
                long now = System.currentTimeMillis();
                if (p != null && now - lastTip > 15_000L) {
                    lastTip = now;
                    p.on(9, "正在加载本地图片模型，首次可能需要 1–3 分钟");
                }
                if (!alive(proc)) break;
                try (Socket s = new Socket()) {
                    s.connect(new InetSocketAddress("127.0.0.1", port), 800);
                    up = true;
                    break;
                } catch (Throwable ignored) {
                    Thread.sleep(500);
                }
            }
            if (!up) throw new Exception("图片引擎启动失败：" + tail(logs));

            JsonObject body = new JsonObject();
            body.addProperty("prompt", prompt);
            body.addProperty("negative_prompt", "lowres, bad anatomy, bad hands, text, error, worst quality, low quality, blurry, watermark");
            body.addProperty("steps", is64 ? 14 : 10);
            body.addProperty("cfg", 6.5f);
            body.addProperty("width", side);
            body.addProperty("height", side);
            body.addProperty("denoise_strength", 1.0f);
            body.addProperty("use_opencl", false);
            body.addProperty("scheduler", "euler_a");
            body.addProperty("seed", System.currentTimeMillis() % 2147483647L);
            body.addProperty("preview_format", "jpeg");
            body.addProperty("show_diffusion_process", false);
            body.addProperty("show_diffusion_stride", 4);

            if (p != null) p.on(14, "本地引擎已就绪，开始扩散");
            Request req = new Request.Builder()
                    .url("http://127.0.0.1:" + port + "/generate")
                    .header("Connection", "close")
                    .post(RequestBody.create(JSON, body.toString()))
                    .build();

            String b64 = null;
            String format = "raw";
            int rw = side, rh = side, channels = 3;
            try (Response resp = HTTP.newCall(req).execute()) {
                if (!resp.isSuccessful() || resp.body() == null) {
                    throw new Exception("引擎 HTTP " + resp.code() + " " + tail(logs));
                }
                BufferedReader reader = new BufferedReader(new InputStreamReader(
                        resp.body().byteStream(), StandardCharsets.UTF_8));
                String line;
                while ((line = reader.readLine()) != null) {
                    if (!line.startsWith("data:")) continue;
                    String data = line.substring(5).trim();
                    if (data.isEmpty() || "[DONE]".equals(data)) continue;
                    JsonObject msg;
                    try { msg = JsonParser.parseString(data).getAsJsonObject(); }
                    catch (Throwable ignored) { continue; }
                    String type = msg.has("type") ? msg.get("type").getAsString() : "";
                    if ("progress".equals(type)) {
                        int step = msg.has("step") ? msg.get("step").getAsInt() : 0;
                        int total = msg.has("total_steps") ? msg.get("total_steps").getAsInt() : 1;
                        int pct = 14 + (int) (Math.max(0, Math.min(1f, total <= 0 ? 0 : (float) step / total)) * 78);
                        if (p != null) p.on(pct, "本地扩散 " + step + "/" + total);
                    } else if ("complete".equals(type)) {
                        b64 = msg.has("image") ? msg.get("image").getAsString() : "";
                        format = msg.has("format") ? msg.get("format").getAsString() : "raw";
                        rw = msg.has("width") ? msg.get("width").getAsInt() : side;
                        rh = msg.has("height") ? msg.get("height").getAsInt() : side;
                        channels = msg.has("channels") ? msg.get("channels").getAsInt() : 3;
                        break;
                    } else if ("error".equals(type)) {
                        throw new Exception(msg.has("message") ? msg.get("message").getAsString() : tail(logs));
                    }
                }
            }
            if (b64 == null || b64.isEmpty()) throw new Exception("本地引擎没有返回图片：" + tail(logs));
            if (b64.startsWith("data:")) {
                int comma = b64.indexOf(',');
                if (comma > 0) b64 = b64.substring(comma + 1);
            }
            byte[] bytes = Base64.decode(b64, Base64.DEFAULT);
            Bitmap bmp;
            if ("raw".equals(format)) {
                if (channels != 3 && channels != 4) throw new Exception("不支持的图片通道数 " + channels);
                int[] pixels = new int[rw * rh];
                int idx = 0;
                for (int i = 0; i < pixels.length; i++) {
                    int r = bytes[idx++] & 0xFF;
                    int g = bytes[idx++] & 0xFF;
                    int b = bytes[idx++] & 0xFF;
                    int a = channels == 4 ? (bytes[idx++] & 0xFF) : 255;
                    pixels[i] = (a << 24) | (r << 16) | (g << 8) | b;
                }
                bmp = Bitmap.createBitmap(pixels, rw, rh, Bitmap.Config.ARGB_8888);
            } else {
                bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.length);
                if (bmp == null) throw new Exception("本地图片解码失败");
            }
            if (p != null) p.on(96, "正在保存图片");
            File dirOut = new File(c.getFilesDir(), "images");
            if (!dirOut.exists()) dirOut.mkdirs();
            File out = new File(dirOut, "localdream_" + System.currentTimeMillis() + ".png");
            try (FileOutputStream fos = new FileOutputStream(out)) {
                bmp.compress(Bitmap.CompressFormat.PNG, 100, fos);
            }
            ImageGenUtil.Out result = new ImageGenUtil.Out();
            result.file = out;
            result.engine = "localdream";
            result.model = Config.getLocalImageModelName(c).isEmpty()
                    ? "Local Dream SD1.5" : Config.getLocalImageModelName(c);
            result.ratio = ratio == null || ratio.isEmpty() ? "1:1" : ratio;
            result.width = bmp.getWidth();
            result.height = bmp.getHeight();
            result.eightK = false;
            result.note = "本地离线生成 · Local Dream SD1.5 · " + result.width + "×" + result.height;
            if (p != null) p.on(100, "本地生成完成");
            return result;
        } finally {
            if (proc != null) {
                try { proc.destroy(); } catch (Throwable ignored) { }
                long end = System.currentTimeMillis() + 3000L;
                while (alive(proc) && System.currentTimeMillis() < end) {
                    try { Thread.sleep(50); } catch (InterruptedException ie) {
                        Thread.currentThread().interrupt();
                        break;
                    }
                }
            }
            if (wake != null && wake.isHeld()) {
                try { wake.release(); } catch (Throwable ignored) { }
            }
        }
    }

    private static int freePort(int start) {
        for (int p = start; p < start + 30; p++) {
            try (Socket s = new Socket()) {
                s.bind(new InetSocketAddress("127.0.0.1", p));
                return p;
            } catch (Throwable ignored) { }
        }
        return start;
    }

    private static String tail(Deque<String> logs) {
        synchronized (logs) {
            if (logs.isEmpty()) return "无引擎日志";
            StringBuilder sb = new StringBuilder();
            int i = 0;
            for (String l : logs) {
                if (i++ > 0) sb.append(" | ");
                sb.append(l);
            }
            String s = sb.toString();
            return s.length() > 400 ? s.substring(s.length() - 400) : s;
        }
    }
}
