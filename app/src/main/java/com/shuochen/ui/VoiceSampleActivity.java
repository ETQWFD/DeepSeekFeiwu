package com.shuochen.ui;

import android.Manifest;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.MediaRecorder;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;

import com.shuochen.R;
import com.shuochen.util.Config;
import com.shuochen.util.ToastUtil;
import com.shuochen.util.TopScrim;
import com.shuochen.util.VoiceSampleUtil;

import java.io.File;

/** 本机声音样本：录 6 秒或导入音频，试听并按样本估算朗读音调。 */
public class VoiceSampleActivity extends AppCompatActivity {
    private TextView state;
    private TextView pitchText;
    private MediaRecorder recorder;
    private File recordFile;
    private final Handler handler = new Handler(Looper.getMainLooper());

    private final ActivityResultLauncher<String> micPerm =
            registerForActivityResult(new ActivityResultContracts.RequestPermission(), ok -> {
                if (ok) startRecord(); else ToastUtil.show(this, "没有麦克风权限，无法录音");
            });

    private final ActivityResultLauncher<String[]> pickAudio =
            registerForActivityResult(new ActivityResultContracts.OpenDocument(), uri -> {
                if (uri == null) return;
                importAudio(uri);
            });

    private int dp(int v) { return Math.round(getResources().getDisplayMetrics().density * v); }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        setContentView(build());
        refresh();
    }

    @Override protected void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        stopRecord(false);
        VoiceSampleUtil.stop();
        super.onDestroy();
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
        back.setTextColor(0xFF17171A);
        back.setGravity(Gravity.CENTER);
        back.setPadding(dp(8), 0, dp(14), dp(2));
        back.setOnClickListener(v -> finish());
        head.addView(back);
        TextView title = new TextView(this);
        title.setText("声音样本");
        title.setTextSize(20);
        title.setTypeface(null, Typeface.BOLD);
        title.setTextColor(0xFF17171A);
        head.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        root.addView(head);

        TextView desc = new TextView(this);
        desc.setText("录一段 6 秒的声音，或导入本地音频。样本只保存在本机，不上传云端；估算出的音调会用于系统朗读。真正的声纹克隆需要外部训练服务，本机不做。");
        desc.setTextSize(13);
        desc.setTextColor(0xFF6B7280);
        desc.setLineSpacing(dp(4), 1f);
        desc.setPadding(dp(2), dp(12), dp(2), dp(12));
        root.addView(desc);

        LinearLayout statusCard = card();
        state = new TextView(this);
        state.setTextSize(15);
        state.setTypeface(null, Typeface.BOLD);
        state.setTextColor(0xFF17171A);
        statusCard.addView(state);
        pitchText = new TextView(this);
        pitchText.setTextSize(12);
        pitchText.setTextColor(0xFF6B7280);
        pitchText.setPadding(0, dp(6), 0, 0);
        statusCard.addView(pitchText);
        root.addView(statusCard, cardLp());

        LinearLayout acts = new LinearLayout(this);
        acts.setOrientation(LinearLayout.VERTICAL);
        acts.addView(button("录制 6 秒样本", true, this::askMic), buttonLp());
        acts.addView(button("导入本地音频", false, () -> pickAudio.launch(new String[]{"audio/*"})), buttonLp());
        acts.addView(button("试听样本", false, this::playSample), buttonLp());
        acts.addView(button("按样本估算朗读音调", false, this::estimate), buttonLp());
        acts.addView(button("删除样本", false, this::deleteSample), buttonLp());
        root.addView(acts);

        TextView tip = new TextView(this);
        tip.setText("建议在安静环境、距离麦克风 10~20 厘米，用平常说话的音量录。样本越干净，估算越准。");
        tip.setTextSize(12);
        tip.setTextColor(0xFF9CA3AF);
        tip.setLineSpacing(dp(3), 1f);
        tip.setPadding(dp(4), dp(14), dp(4), 0);
        root.addView(tip);
        TopScrim.apply(this, sv);
        return sv;
    }

    private LinearLayout card() {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setPadding(dp(16), dp(14), dp(16), dp(14));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.WHITE);
        bg.setCornerRadius(dp(16));
        c.setBackground(bg);
        return c;
    }

    private LinearLayout.LayoutParams cardLp() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(4);
        return lp;
    }

    private LinearLayout.LayoutParams buttonLp() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(10);
        return lp;
    }

    private TextView button(String text, boolean primary, Runnable action) {
        TextView b = new TextView(this);
        b.setText(text);
        b.setTextSize(15);
        b.setTypeface(null, Typeface.BOLD);
        b.setGravity(Gravity.CENTER);
        b.setPadding(dp(18), dp(13), dp(18), dp(13));
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(16));
        bg.setColor(primary ? 0xFF17171A : Color.WHITE);
        b.setBackground(bg);
        b.setTextColor(primary ? Color.WHITE : 0xFF17171A);
        b.setOnClickListener(v -> action.run());
        return b;
    }

    private void refresh() {
        File f = VoiceSampleUtil.current(this);
        if (f == null) {
            state.setText("未添加声音样本");
            pitchText.setText("当前朗读音调：" + String.format(java.util.Locale.US, "%.2fx", Config.getVoicePitch(this)));
        } else {
            String name = Config.getVoiceSampleName(this);
            state.setText("已添加：" + (name == null || name.isEmpty() ? f.getName() : name));
            pitchText.setText(String.format(java.util.Locale.US,
                    "文件 %.2f MB · 当前朗读音调 %.2fx", f.length() / 1048576f, Config.getVoicePitch(this)));
        }
    }

    private void askMic() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
                == PackageManager.PERMISSION_GRANTED) {
            startRecord();
        } else {
            micPerm.launch(Manifest.permission.RECORD_AUDIO);
        }
    }

    private void startRecord() {
        stopRecord(false);
        try {
            recordFile = new File(VoiceSampleUtil.dir(this), "record_" + System.currentTimeMillis() + ".m4a");
            recorder = new MediaRecorder();
            recorder.setAudioSource(MediaRecorder.AudioSource.MIC);
            recorder.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4);
            recorder.setAudioEncoder(MediaRecorder.AudioEncoder.AAC);
            recorder.setAudioSamplingRate(16000);
            recorder.setAudioChannels(1);
            recorder.setAudioEncodingBitRate(64000);
            recorder.setOutputFile(recordFile.getAbsolutePath());
            recorder.prepare();
            recorder.start();
            state.setText("正在录音… 请说话");
            handler.postDelayed(() -> stopRecord(true), 6000);
        } catch (Throwable t) {
            stopRecord(false);
            ToastUtil.show(this, "录音失败：" + (t.getMessage() == null ? t.getClass().getSimpleName() : t.getMessage()));
        }
    }

    private void stopRecord(boolean save) {
        if (recorder == null) return;
        try { recorder.stop(); } catch (Throwable ignored) { save = false; }
        try { recorder.release(); } catch (Throwable ignored) { }
        recorder = null;
        if (save && recordFile != null && recordFile.length() > 1024) {
            Config.setVoiceSamplePath(this, recordFile.getAbsolutePath());
            Config.setVoiceSampleName(this, "我的录音.m4a");
            ToastUtil.show(this, "已保存录音，可试听或估算音调");
        } else if (recordFile != null) {
            recordFile.delete();
        }
        refresh();
    }

    private void importAudio(Uri uri) {
        new Thread(() -> {
            try {
                File f = VoiceSampleUtil.copyFromUri(this, uri);
                runOnUiThread(() -> {
                    ToastUtil.show(this, "已导入：" + f.getName());
                    refresh();
                });
            } catch (Throwable t) {
                runOnUiThread(() -> ToastUtil.show(this, "导入失败：" + (t.getMessage() == null ? "未知错误" : t.getMessage())));
            }
        }, "voice-import").start();
    }

    private void playSample() {
        File f = VoiceSampleUtil.current(this);
        if (f == null) { ToastUtil.show(this, "先录制或导入一个样本"); return; }
        VoiceSampleUtil.play(this, f);
        ToastUtil.show(this, "正在试听样本");
    }

    private void estimate() {
        File f = VoiceSampleUtil.current(this);
        if (f == null) { ToastUtil.show(this, "先录制或导入一个样本"); return; }
        state.setText("正在分析样本音调…");
        new Thread(() -> {
            try {
                float pitch = VoiceSampleUtil.estimatePitch(f);
                Config.setVoicePitch(this, pitch);
                runOnUiThread(() -> {
                    refresh();
                    ToastUtil.show(this, String.format(java.util.Locale.US,
                            "已按样本把朗读音调调到 %.2fx，可在语音设置里试听", pitch));
                });
            } catch (Throwable t) {
                runOnUiThread(() -> {
                    refresh();
                    ToastUtil.show(this, "分析失败：" + (t.getMessage() == null ? "换一段更清晰的录音" : t.getMessage()));
                });
            }
        }, "voice-pitch").start();
    }

    private void deleteSample() {
        File f = VoiceSampleUtil.current(this);
        if (f != null) f.delete();
        Config.setVoiceSamplePath(this, "");
        Config.setVoiceSampleName(this, "");
        refresh();
        ToastUtil.show(this, "已删除本地样本");
    }
}
