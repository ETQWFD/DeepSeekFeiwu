package com.shuochen.ui;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.core.content.ContextCompat;

import com.shuochen.R;
import com.shuochen.util.AppLog;
import com.shuochen.util.TopScrim;

/** 权限中心：相机、相册、通知、定位（天气/附近）集中申请；应用日志无需系统权限。 */
public class PermissionCenterActivity extends Activity {
    private LinearLayout list;

    private int dp(int v) { return Math.round(getResources().getDisplayMetrics().density * v); }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        setContentView(build());
    }

    @Override protected void onResume() {
        super.onResume();
        refresh();
    }

    @Override public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        refresh();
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
        title.setText("权限中心");
        title.setTextSize(20);
        title.setTypeface(null, Typeface.BOLD);
        title.setTextColor(0xFF17171A);
        head.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        root.addView(head);

        TextView tip = new TextView(this);
        tip.setText("只申请实际用到的权限。文件通过系统选择器读取，不需要存储权限；应用日志在本机，不需要系统权限。");
        tip.setTextSize(13);
        tip.setTextColor(0xFF6B7280);
        tip.setLineSpacing(dp(4), 1f);
        tip.setPadding(dp(2), dp(12), dp(2), dp(12));
        root.addView(tip);

        list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        root.addView(list, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        TopScrim.apply(this, sv);
        return sv;
    }

    private void refresh() {
        if (list == null) return;
        list.removeAllViews();
        list.addView(row("相机", "拍照发给 AI；只在点“拍照”时申请", Manifest.permission.CAMERA,
                () -> requestPermissions(new String[]{Manifest.permission.CAMERA}, 10)));
        String media = Build.VERSION.SDK_INT >= 33
                ? Manifest.permission.READ_MEDIA_IMAGES : Manifest.permission.READ_EXTERNAL_STORAGE;
        list.addView(row("相册", "从相册选图；Android 13+ 只读图片", media,
                () -> requestPermissions(new String[]{media}, 11)));
        if (Build.VERSION.SDK_INT >= 33) {
            list.addView(row("通知", "后台任务、下载、QQ 机器人状态", Manifest.permission.POST_NOTIFICATIONS,
                    () -> requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 12)));
        } else {
            list.addView(row("通知", "系统通知已默认允许（Android 12 及以下）", null, null));
        }
        list.addView(row("定位", "查附近、路线、天气；可拒绝，拒绝后按城市查", Manifest.permission.ACCESS_FINE_LOCATION,
                () -> requestPermissions(new String[]{Manifest.permission.ACCESS_FINE_LOCATION,
                        Manifest.permission.ACCESS_COARSE_LOCATION}, 13)));
        list.addView(row("应用日志", "崩溃与运行日志只在本机，无需系统权限", null,
                this::showLogs));
        list.addView(row("电池优化", "允许后台长任务/下载；部分 ROM 还会弹二次确认", null,
                this::openBatterySettings));
    }

    private View row(String title, String desc, String permission, Runnable action) {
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

        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        TextView t = new TextView(this);
        t.setText(title);
        t.setTextSize(16);
        t.setTypeface(null, Typeface.BOLD);
        t.setTextColor(0xFF17171A);
        top.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        boolean granted = permission == null || ContextCompat.checkSelfPermission(this, permission)
                == PackageManager.PERMISSION_GRANTED;
        TextView state = new TextView(this);
        state.setText(permission == null ? "无需权限" : (granted ? "已允许" : "未允许"));
        state.setTextSize(12);
        state.setTextColor(granted ? 0xFF18A058 : 0xFFE5484D);
        top.addView(state);
        card.addView(top);

        TextView d = new TextView(this);
        d.setText(desc);
        d.setTextSize(12);
        d.setTextColor(0xFF6B7280);
        d.setPadding(0, dp(6), 0, dp(10));
        card.addView(d);

        TextView btn = new TextView(this);
        btn.setText(action == null ? "无需设置" : (permission == null ? "打开" : (granted ? "重新授权" : "去授权")));
        btn.setTextSize(13);
        btn.setTypeface(null, Typeface.BOLD);
        btn.setTextColor(action == null ? 0xFF9CA3AF : 0xFF2E7CF6);
        btn.setGravity(Gravity.END);
        btn.setPadding(0, dp(2), 0, 0);
        btn.setEnabled(action != null);
        if (action != null) btn.setOnClickListener(v -> action.run());
        card.addView(btn);
        return card;
    }

    private void showLogs() {
        String log = AppLog.dump(this);
        TextView tv = new TextView(this);
        tv.setText(log == null || log.isEmpty() ? "暂无日志" : log);
        tv.setTextSize(11);
        tv.setTextColor(0xFF17171A);
        tv.setTextIsSelectable(true);
        tv.setPadding(dp(14), dp(12), dp(14), dp(12));
        ScrollView sv = new ScrollView(this);
        sv.addView(tv);
        new AlertDialog.Builder(this)
                .setTitle("应用日志")
                .setView(sv)
                .setPositiveButton("关闭", null)
                .show();
    }

    private void openBatterySettings() {
        try {
            Intent i = new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS);
            startActivity(i);
        } catch (Throwable t) {
            try {
                startActivity(new Intent(Settings.ACTION_SETTINGS));
            } catch (Throwable ignored) { }
        }
    }
}
