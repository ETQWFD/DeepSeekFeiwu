package com.shuochen.ui;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.VideoView;

import androidx.core.content.ContextCompat;

import com.shuochen.R;
import com.shuochen.local.LocalVideoGenerator;
import com.shuochen.local.RemoteVideoGenerator;
import com.shuochen.util.Config;
import com.shuochen.util.ToastUtil;
import com.shuochen.util.TopScrim;

/** 视频生成：内置免费关键画面 + 本地 H.264 编码，不依赖不稳定的免费视频 API。 */
public class VideoActivity extends Activity {
    private EditText prompt;
    private TextView status;
    private TextView generate;
    private VideoView player;
    private boolean busy;

    private int dp(int v) { return Math.round(getResources().getDisplayMetrics().density * v); }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        setContentView(build());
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
        title.setText("视频生成");
        title.setTextSize(20);
        title.setTypeface(null, Typeface.BOLD);
        title.setTextColor(ContextCompat.getColor(this, R.color.text_primary));
        head.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        root.addView(head);

        TextView desc = new TextView(this);
        desc.setText("输入画面描述。未配置视频接口时，软件会用内置免费通道生成关键画面，再在本地编码成 5 秒 MP4；不扣额度、不需要 Key。");
        desc.setTextSize(13);
        desc.setTextColor(ContextCompat.getColor(this, R.color.text_secondary));
        desc.setLineSpacing(dp(4), 1f);
        desc.setPadding(dp(2), dp(14), dp(2), dp(12));
        root.addView(desc);

        prompt = new EditText(this);
        prompt.setHint("例如：一只橘猫在雨夜的霓虹街头慢慢回头，电影感");
        prompt.setTextSize(15);
        prompt.setMinLines(3);
        prompt.setGravity(Gravity.TOP);
        prompt.setPadding(dp(14), dp(12), dp(14), dp(12));
        GradientDrawable pbg = new GradientDrawable();
        pbg.setColor(Color.WHITE);
        pbg.setCornerRadius(dp(16));
        prompt.setBackground(pbg);
        root.addView(prompt, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(110)));

        generate = new TextView(this);
        generate.setText("生成视频");
        generate.setTextSize(16);
        generate.setTypeface(null, Typeface.BOLD);
        generate.setTextColor(Color.WHITE);
        generate.setGravity(Gravity.CENTER);
        GradientDrawable gb = new GradientDrawable();
        gb.setColor(0xFF17171A);
        gb.setCornerRadius(dp(26));
        generate.setBackground(gb);
        LinearLayout.LayoutParams glp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(52));
        glp.topMargin = dp(14);
        root.addView(generate, glp);
        generate.setOnClickListener(v -> start());

        status = new TextView(this);
        status.setTextColor(ContextCompat.getColor(this, R.color.text_secondary));
        status.setTextSize(13);
        status.setPadding(dp(4), dp(12), dp(4), dp(6));
        root.addView(status);

        player = new VideoView(this);
        player.setVisibility(View.GONE);
        LinearLayout.LayoutParams vlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(210));
        vlp.topMargin = dp(8);
        root.addView(player, vlp);

        TextView saveTip = new TextView(this);
        saveTip.setText("生成完成后可直接播放；视频保存在应用私有目录，不会上传。");
        saveTip.setTextSize(12);
        saveTip.setTextColor(ContextCompat.getColor(this, R.color.text_secondary));
        saveTip.setPadding(dp(4), dp(8), dp(4), 0);
        root.addView(saveTip);
        TopScrim.apply(this, sv);
        return sv;
    }

    private void start() {
        if (busy) return;
        final String p = prompt.getText().toString().trim();
        if (p.isEmpty()) { ToastUtil.show(this, "先写一下画面描述"); return; }
        busy = true;
        generate.setEnabled(false);
        generate.setAlpha(0.55f);
        status.setText(Config.hasVideoApi(this) ? "正在调用你配置的视频接口…" : "正在生成…");
        new Thread(() -> {
            try {
                LocalVideoGenerator.Result r;
                if (Config.hasVideoApi(this)) {
                    try {
                        RemoteVideoGenerator.Result rr = RemoteVideoGenerator.generate(this, p,
                                (percent, stage) -> runOnUiThread(() ->
                                        status.setText(stage + " · " + percent + "%")));
                        r = new LocalVideoGenerator.Result();
                        r.file = rr.file;
                        r.note = rr.note;
                    } catch (Throwable remote) {
                        runOnUiThread(() -> status.setText("自定义接口失败，改用内置免费通道…"));
                        r = LocalVideoGenerator.generate(this, p,
                                (percent, stage) -> runOnUiThread(() ->
                                        status.setText("内置兜底 · " + stage + " · " + percent + "%")));
                        r.note = r.note + "（自定义接口失败：" + shortMsg(remote) + "）";
                    }
                } else {
                    r = LocalVideoGenerator.generate(this, p,
                            (percent, stage) -> runOnUiThread(() ->
                                    status.setText(stage + " · " + percent + "%")));
                }
                final LocalVideoGenerator.Result done = r;
                runOnUiThread(() -> {
                    busy = false;
                    generate.setEnabled(true);
                    generate.setAlpha(1f);
                    status.setText("完成：" + done.note + "\n" + done.file.getAbsolutePath());
                    player.setVisibility(View.VISIBLE);
                    player.setVideoPath(done.file.getAbsolutePath());
                    player.setOnPreparedListener(mp -> {
                        mp.setLooping(true);
                        player.start();
                    });
                });
            } catch (Throwable t) {
                runOnUiThread(() -> {
                    busy = false;
                    generate.setEnabled(true);
                    generate.setAlpha(1f);
                    status.setText("生成失败：" + (t.getMessage() == null ? t.getClass().getSimpleName() : t.getMessage()));
                });
            }
        }, "local-video").start();
    }

    private static String shortMsg(Throwable t) {
        String m = t == null ? "" : t.getMessage();
        if (m == null || m.trim().isEmpty()) m = t == null ? "未知错误" : t.getClass().getSimpleName();
        return m.length() > 80 ? m.substring(0, 80) : m;
    }
}
