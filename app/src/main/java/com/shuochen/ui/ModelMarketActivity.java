package com.shuochen.ui;

import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.core.content.ContextCompat;

import com.shuochen.R;
import com.shuochen.local.LocalGguf;
import com.shuochen.util.Config;
import com.shuochen.util.ToastUtil;
import com.shuochen.util.TopScrim;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;

/**
 * 模型市场：只列 <=1GB 的精简 GGUF 模型，支持魔搭/HuggingFace/镜像三源。
 * 下载完成后自动写入本地模型目录并加载（应用内置 llama.cpp GGUF 运行时，下载即用）。
 */
public class ModelMarketActivity extends Activity {
    private static final String TAG = "ModelMarket";
    private static final OkHttpClient HTTP = new OkHttpClient.Builder()
            .connectTimeout(20, java.util.concurrent.TimeUnit.SECONDS)
            .readTimeout(0, java.util.concurrent.TimeUnit.SECONDS)
            .build();

    private final Handler main = new Handler(Looper.getMainLooper());
    private LinearLayout list;
    private TextView hint;
    private boolean downloading;

    private static class Item {
        String provider, name, desc, url, file;
        long size;
        Item(String p, String n, String d, long s, String u, String f) {
            provider = p; name = n; desc = d; size = s; url = u; file = f;
        }
    }

    private int dp(int v) { return Math.round(getResources().getDisplayMetrics().density * v); }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        setContentView(build());
        fill();
    }

    private View build() {
        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(ContextCompat.getColor(this, R.color.settings_bg));
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(18), dp(18), dp(18), dp(28));
        sv.addView(root, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView back = new TextView(this);
        back.setText("‹");
        back.setTextSize(28);
        back.setTextColor(ContextCompat.getColor(this, R.color.text_primary));
        back.setGravity(Gravity.CENTER);
        back.setPadding(dp(8), 0, dp(14), dp(2));
        back.setOnClickListener(v -> finish());
        head.addView(back);
        TextView title = new TextView(this);
        title.setText("模型市场");
        title.setTextSize(20);
        title.setTypeface(null, Typeface.BOLD);
        title.setTextColor(ContextCompat.getColor(this, R.color.text_primary));
        head.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        root.addView(head);

        hint = new TextView(this);
        hint.setText("精选不超过 1GB 的精简模型，支持魔搭 / HuggingFace / 镜像。点下载后自动保存并导入本地 AI；GGUF 由内置运行时直接加载，不需要再手动转换。");
        hint.setTextSize(13);
        hint.setTextColor(ContextCompat.getColor(this, R.color.text_secondary));
        hint.setLineSpacing(dp(4), 1f);
        hint.setPadding(dp(2), dp(12), dp(2), dp(12));
        root.addView(hint);

        list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        root.addView(list, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        TopScrim.apply(this, sv);
        return sv;
    }

    private void fill() {
        List<Item> items = new ArrayList<>();
        items.add(new Item("魔搭 ModelScope", "Qwen2.5-0.5B-Instruct · Q4",
                "中文对话 / 轻量问答 · 约 469MB",
                491400032L,
                "https://modelscope.cn/models/Qwen/Qwen2.5-0.5B-Instruct-GGUF/resolve/master/qwen2.5-0.5b-instruct-q4_k_m.gguf",
                "qwen2.5-0.5b-instruct-q4_k_m.gguf"));
        items.add(new Item("HuggingFace", "Qwen2.5-0.5B-Instruct · Q4",
                "中文对话 / 通用 · 约 469MB",
                491400032L,
                "https://huggingface.co/Qwen/Qwen2.5-0.5B-Instruct-GGUF/resolve/main/qwen2.5-0.5b-instruct-q4_k_m.gguf",
                "qwen2.5-0.5b-instruct-q4_k_m.gguf"));
        items.add(new Item("HF 镜像", "Qwen2.5-Coder-0.5B · Q4",
                "代码补全 / 轻量编程 · 约 469MB",
                491400064L,
                "https://hf-mirror.com/Qwen/Qwen2.5-Coder-0.5B-Instruct-GGUF/resolve/main/qwen2.5-coder-0.5b-instruct-q4_k_m.gguf",
                "qwen2.5-coder-0.5b-instruct-q4_k_m.gguf"));
        items.add(new Item("HF 镜像", "Qwen2.5-0.5B-Instruct · Q4",
                "国内镜像加速 · 约 469MB",
                491400032L,
                "https://hf-mirror.com/Qwen/Qwen2.5-0.5B-Instruct-GGUF/resolve/main/qwen2.5-0.5b-instruct-q4_k_m.gguf",
                "qwen2.5-0.5b-instruct-q4_k_m.gguf"));

        for (Item it : items) list.addView(card(it));
    }

    private View card(Item it) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(16), dp(14), dp(16), dp(14));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.WHITE);
        bg.setCornerRadius(dp(16));
        card.setBackground(bg);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(10);
        card.setLayoutParams(lp);

        TextView provider = new TextView(this);
        provider.setText(it.provider);
        provider.setTextSize(11);
        provider.setTextColor(0xFF2E7CF6);
        provider.setTypeface(null, Typeface.BOLD);
        card.addView(provider);

        TextView name = new TextView(this);
        name.setText(it.name);
        name.setTextSize(16);
        name.setTextColor(0xFF17171A);
        name.setTypeface(null, Typeface.BOLD);
        name.setPadding(0, dp(5), 0, dp(3));
        card.addView(name);

        TextView desc = new TextView(this);
        desc.setText(it.desc);
        desc.setTextSize(12.5f);
        desc.setTextColor(0xFF6B7280);
        card.addView(desc);

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(10), 0, 0);
        ProgressBar bar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        bar.setMax(100);
        bar.setProgress(0);
        bar.setVisibility(View.GONE);
        row.addView(bar, new LinearLayout.LayoutParams(0, dp(6), 1f));

        TextView btn = new TextView(this);
        btn.setText("下载");
        btn.setTextSize(14);
        btn.setTypeface(null, Typeface.BOLD);
        btn.setTextColor(Color.WHITE);
        btn.setGravity(Gravity.CENTER);
        btn.setPadding(dp(18), dp(9), dp(18), dp(9));
        GradientDrawable bb = new GradientDrawable();
        bb.setColor(0xFF17171A);
        bb.setCornerRadius(dp(18));
        btn.setBackground(bb);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        blp.leftMargin = dp(10);
        row.addView(btn, blp);
        card.addView(row);

        btn.setOnClickListener(v -> {
            File target = new File(new File(getFilesDir(), "models"), it.file);
            if (target.isFile() && target.length() > 50L * 1024 * 1024) {
                importLocal(target);
                return;
            }
            if (downloading) {
                ToastUtil.show(this, "已有模型正在下载，请稍候");
                return;
            }
            downloading = true;
            btn.setEnabled(false);
            btn.setAlpha(0.5f);
            bar.setVisibility(View.VISIBLE);
            download(it, target, bar, btn);
        });
        return card;
    }

    private void download(Item it, File target, ProgressBar bar, TextView btn) {
        new Thread(() -> {
            File tmp = new File(target.getAbsolutePath() + ".part");
            try {
                File dir = target.getParentFile();
                if (dir != null && !dir.exists()) dir.mkdirs();
                Request req = new Request.Builder().url(it.url)
                        .header("User-Agent", "DeepSeekFeiwu-Android").get().build();
                try (Response resp = HTTP.newCall(req).execute()) {
                    if (!resp.isSuccessful() || resp.body() == null) {
                        throw new Exception("HTTP " + resp.code());
                    }
                    long total = resp.body().contentLength();
                    if (total <= 0) total = it.size;
                    InputStream in = resp.body().byteStream();
                    try (FileOutputStream out = new FileOutputStream(tmp)) {
                        byte[] buf = new byte[64 * 1024];
                        long got = 0;
                        int n, last = -1;
                        while ((n = in.read(buf)) != -1) {
                            out.write(buf, 0, n);
                            got += n;
                            int pct = total > 0 ? (int) Math.min(99, got * 100 / total) : 0;
                            if (pct != last) {
                                last = pct;
                                final int fp = pct;
                                main.post(() -> {
                                    bar.setProgress(fp);
                                    btn.setText(fp + "%");
                                });
                            }
                        }
                    }
                }
                if (target.exists()) target.delete();
                if (!tmp.renameTo(target)) throw new Exception("保存模型失败");
                main.post(() -> {
                    bar.setProgress(100);
                    btn.setText("已下载");
                    downloading = false;
                    importLocal(target);
                });
            } catch (Throwable t) {
                try { tmp.delete(); } catch (Throwable ignored) { }
                main.post(() -> {
                    downloading = false;
                    btn.setEnabled(true);
                    btn.setAlpha(1f);
                    btn.setText("重试");
                    ToastUtil.show(this, "下载失败：" + (t.getMessage() == null
                            ? t.getClass().getSimpleName() : t.getMessage()));
                });
            }
        }, "model-download").start();
    }

    /** 下载完成自动弹窗并加载；加载失败只提示，不影响已下载文件。 */
    private void importLocal(File f) {
        Dialog d = new Dialog(this);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(22), dp(20), dp(22), dp(18));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.WHITE);
        bg.setCornerRadius(dp(20));
        box.setBackground(bg);
        TextView t = new TextView(this);
        t.setText("正在导入本地模型");
        t.setTextSize(17);
        t.setTypeface(null, Typeface.BOLD);
        t.setTextColor(0xFF17171A);
        box.addView(t);
        TextView m = new TextView(this);
        m.setText("已下载到本地，正在加载到 AI 引擎。首次加载需要几秒。\n" + f.getName());
        m.setTextSize(13);
        m.setTextColor(0xFF6B7280);
        m.setPadding(0, dp(10), 0, 0);
        box.addView(m);
        d.setContentView(box);
        Window w = d.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            w.setDimAmount(0.32f);
            w.addFlags(android.view.WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            w.setLayout(Math.min(dp(330), Math.round(getResources().getDisplayMetrics().widthPixels * 0.86f)),
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            w.setGravity(Gravity.CENTER);
        }
        d.show();

        Config.setLocalModelPath(this, f.getAbsolutePath());
        Config.setLocalModelEnabled(this, true);
        LocalGguf.loadAsync(getApplicationContext(), f.getAbsolutePath(),
                Math.max(512, Config.getLocalCtx(this)), 4, (ok, msg) -> main.post(() -> {
                    try { d.dismiss(); } catch (Throwable ignored) { }
                    if (ok) {
                        ToastUtil.show(this, "模型已加载，可在设置里开启本地 AI");
                    } else {
                        ToastUtil.show(this, "模型已保存，加载失败：" + msg);
                    }
                    hint.setText(ok ? "已加载：" + f.getName() : "已下载但加载失败：" + msg);
                }));
    }
}
