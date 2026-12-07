package com.shuochen.ui;

import android.animation.ValueAnimator;
import android.app.Dialog;
import android.content.Intent;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.animation.LinearInterpolator;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;

import com.shuochen.R;
import com.shuochen.util.AppDialog;
import com.shuochen.util.CloudSync;
import com.shuochen.util.ToastUtil;

/**
 * 登录 / 注册页。
 *
 * 交互约束（V5.22）：
 *  - 首次进入不再显示任何加密说明、状态小字、返回箭头；
 *  - 顶部品牌居中，邮箱 + 密码 + 黑色登录/注册按钮；
 *  - 点击后不把“登录中…”写在页面里，而是弹 iOS 风白色卡片，卡片内蓝色环形转圈；
 *  - 已存在账号标题“登录中”，新账号自动切换为“注册中”；
 *  - 网络请求有明确超时与错误提示，不再出现按钮永久禁用。
 */
public class LoginActivity extends AppCompatActivity {

    private EditText etEmail, etPassword;
    private TextView btnMain;
    private boolean busy;
    private Dialog progressDialog;
    private int loginSeq;
    private final android.os.Handler ui = new android.os.Handler(android.os.Looper.getMainLooper());

    private int dp(int v) {
        return Math.round(getResources().getDisplayMetrics().density * v);
    }

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (!com.shuochen.util.LicenseStore.isAccepted(this)) {
            startActivity(new Intent(this, LicenseActivity.class));
            finish();
            return;
        }
        if (CloudSync.isLoggedIn(this)) {
            startActivity(new Intent(this, MainActivity.class));
            finish();
            return;
        }
        setContentView(buildView());
    }

    private View buildView() {
        ScrollView sv = new ScrollView(this);
        sv.setFillViewport(true);
        sv.setVerticalScrollBarEnabled(false);
        sv.setBackgroundColor(ContextCompat.getColor(this, R.color.settings_bg));

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setGravity(Gravity.CENTER_HORIZONTAL);
        root.setPadding(dp(30), dp(72), dp(30), dp(36));
        root.setMinimumHeight(getResources().getDisplayMetrics().heightPixels);
        sv.addView(root, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        BrandMarkView mark = new BrandMarkView(this);
        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(dp(86), dp(86));
        mlp.topMargin = dp(34);
        root.addView(mark, mlp);

        TextView title = new TextView(this);
        title.setText("deepseek_废物");
        title.setTextColor(ContextCompat.getColor(this, R.color.text_primary));
        title.setTextSize(30);
        title.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        title.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tlp.topMargin = dp(20);
        root.addView(title, tlp);

        TextView sub = new TextView(this);
        sub.setText("登录后即可开始对话");
        sub.setTextColor(ContextCompat.getColor(this, R.color.text_secondary));
        sub.setTextSize(15);
        sub.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.topMargin = dp(10);
        root.addView(sub, slp);

        etEmail = input("请输入邮箱", InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS);
        etEmail.setText(CloudSync.email(this));
        LinearLayout.LayoutParams elp = fieldLp();
        elp.topMargin = dp(46);
        root.addView(etEmail, elp);

        etPassword = input("请输入密码（至少 6 位）", InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        root.addView(etPassword, fieldLp());

        btnMain = new TextView(this);
        btnMain.setText("登录 / 注册");
        btnMain.setTextSize(16);
        btnMain.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        btnMain.setGravity(Gravity.CENTER);
        btnMain.setTextColor(Color.WHITE);
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(28));
        bg.setColor(0xFF17171A);
        btnMain.setBackground(bg);
        btnMain.setPadding(dp(18), dp(16), dp(18), dp(16));
        btnMain.setOnClickListener(v -> doLogin());
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(56));
        blp.topMargin = dp(18);
        root.addView(btnMain, blp);

        com.shuochen.util.TopScrim.apply(this, sv);
        return sv;
    }

    private EditText input(String hint, int type) {
        EditText e = new EditText(this);
        e.setHint(hint);
        e.setTextSize(15);
        e.setSingleLine(true);
        e.setInputType(type);
        e.setHintTextColor(0xFF9AA0A6);
        e.setTextColor(ContextCompat.getColor(this, R.color.text_primary));
        e.setPadding(dp(22), 0, dp(22), 0);
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(28));
        bg.setColor(0xFFF4F4F6);
        e.setBackground(bg);
        return e;
    }

    private LinearLayout.LayoutParams fieldLp() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(56));
        lp.bottomMargin = dp(12);
        return lp;
    }

    private void doLogin() {
        if (busy) return;
        String email = etEmail.getText().toString().trim();
        String pwd = etPassword.getText().toString();
        if (!email.contains("@") || email.startsWith("@") || email.endsWith("@")) {
            ToastUtil.show(this, "请输入正确邮箱");
            return;
        }
        if (pwd.length() < 6) {
            ToastUtil.show(this, "密码至少 6 位");
            return;
        }
        showProgress("登录中");
        final int seq = ++loginSeq;
        // 登录总闸：无论 GitHub 多慢，55 秒内必须给用户结果，不能永远转圈。
        ui.postDelayed(() -> {
            if (busy && seq == loginSeq) {
                loginSeq++;
                busy = false;
                dismissProgress();
                if (btnMain != null) { btnMain.setEnabled(true); btnMain.setAlpha(1f); }
                AppDialog.confirm(LoginActivity.this, "登录超时",
                        "网络连接超时，账号数据没有丢失。请检查 Wi-Fi/移动网络后重试。",
                        "取消", "重试", false, this::doLogin);
            }
        }, 55000);
        new Thread(() -> {
            try {
                CloudSync.Result r = CloudSync.loginOrRegister(this, email, pwd,
                        isNew -> runOnUiThread(() -> {
                            if (seq == loginSeq) updateProgressTitle(isNew ? "注册中" : "登录中");
                        }));
                if (seq != loginSeq) return;
                sendBroadcast(new Intent("com.shuochen.CLOUD_RELOADED"));
                runOnUiThread(() -> {
                    if (seq != loginSeq) return;
                    dismissProgress();
                    ToastUtil.show(this, (r.isNew ? "注册成功" : "登录成功")
                            + "，已恢复 " + r.conversations + " 个对话");
                    Intent main = new Intent(this, MainActivity.class);
                    main.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TASK | Intent.FLAG_ACTIVITY_NEW_TASK);
                    startActivity(main);
                    finish();
                });
            } catch (Throwable t) {
                if (seq != loginSeq) return;
                runOnUiThread(() -> {
                    if (seq != loginSeq) return;
                    dismissProgress();
                    AppDialog.confirm(LoginActivity.this, "登录失败",
                            friendly(t), "取消", "重试", false, this::doLogin);
                });
            }
        }, "cloud-login").start();
    }

    private static String friendly(Throwable t) {
        String m = t == null ? "" : t.getMessage();
        if (m == null || m.trim().isEmpty()) m = "网络连接失败，请检查网络后重试";
        if (m.contains("密码不正确")) return "密码不正确。若这是你的账号，请输入原密码；忘记密码暂不支持找回。";
        if (m.contains("已注册") || m.contains("稍后重试")) return m;
        if (m.contains("超时") || m.contains("timeout") || m.contains("Failed to connect")
                || m.contains("Unable to resolve host")) {
            return "网络连接超时。请检查 Wi-Fi/移动网络后重试，账号数据不会丢失。";
        }
        return m.length() > 220 ? m.substring(0, 220) : m;
    }

    private void showProgress(String title) {
        busy = true;
        btnMain.setEnabled(false);
        btnMain.setAlpha(0.55f);

        Dialog d = new Dialog(this);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        d.setCanceledOnTouchOutside(false);
        d.setCancelable(false);

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setGravity(Gravity.CENTER_HORIZONTAL);
        card.setPadding(dp(28), dp(24), dp(28), dp(22));
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(22));
        bg.setColor(Color.WHITE);
        card.setBackground(bg);

        RingSpinnerView spinner = new RingSpinnerView(this);
        card.addView(spinner, new LinearLayout.LayoutParams(dp(46), dp(46)));

        TextView tv = new TextView(this);
        tv.setText(title);
        tv.setTextColor(0xFF1C1C1E);
        tv.setTextSize(15);
        tv.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        tv.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tlp.topMargin = dp(14);
        card.addView(tv, tlp);
        card.setTag(tv);

        d.setContentView(card);
        Window w = d.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            w.setDimAmount(0.32f);
            w.addFlags(android.view.WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            w.setLayout(dp(188), ViewGroup.LayoutParams.WRAP_CONTENT);
            w.setGravity(Gravity.CENTER);
        }
        progressDialog = d;
        d.show();
        spinner.start();
    }

    private void updateProgressTitle(String title) {
        if (progressDialog == null || !progressDialog.isShowing()) return;
        try {
            View v = progressDialog.findViewById(android.R.id.content);
            if (v instanceof ViewGroup) {
                View card = ((ViewGroup) v).getChildAt(0);
                if (card != null && card.getTag() instanceof TextView) {
                    ((TextView) card.getTag()).setText(title);
                }
            }
        } catch (Throwable ignored) { }
    }

    private void dismissProgress() {
        busy = false;
        btnMain.setEnabled(true);
        btnMain.setAlpha(1f);
        try {
            if (progressDialog != null && progressDialog.isShowing()) progressDialog.dismiss();
        } catch (Throwable ignored) { }
        progressDialog = null;
    }

    @Override protected void onDestroy() {
        dismissProgress();
        super.onDestroy();
    }

    /** 与桌面图标一致的鲸鱼品牌标记（不沿用参考项目的原子图标）。 */
    static class BrandMarkView extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);

        BrandMarkView(android.content.Context c) { super(c); }

        @Override protected void onDraw(Canvas c) {
            super.onDraw(c);
            float w = getWidth(), h = getHeight();
            p.setColor(0xFF111111);
            p.setStyle(Paint.Style.FILL);
            // 身体
            RectF body = new RectF(w * 0.12f, h * 0.30f, w * 0.76f, h * 0.72f);
            c.drawOval(body, p);
            // 尾巴
            Path tail = new Path();
            tail.moveTo(w * 0.70f, h * 0.50f);
            tail.lineTo(w * 0.94f, h * 0.26f);
            tail.lineTo(w * 0.88f, h * 0.52f);
            tail.lineTo(w * 0.94f, h * 0.74f);
            tail.close();
            c.drawPath(tail, p);
            // 背鳍
            Path fin = new Path();
            fin.moveTo(w * 0.42f, h * 0.33f);
            fin.lineTo(w * 0.52f, h * 0.16f);
            fin.lineTo(w * 0.61f, h * 0.34f);
            fin.close();
            c.drawPath(fin, p);
            // 眼睛与腹部留白
            p.setColor(0xFFFFFFFF);
            c.drawCircle(w * 0.30f, h * 0.48f, w * 0.045f, p);
            p.setColor(0xFF111111);
            c.drawCircle(w * 0.305f, h * 0.48f, w * 0.020f, p);
            Path belly = new Path();
            belly.moveTo(w * 0.17f, h * 0.58f);
            belly.quadTo(w * 0.42f, h * 0.82f, w * 0.66f, h * 0.58f);
            belly.quadTo(w * 0.42f, h * 0.68f, w * 0.17f, h * 0.58f);
            belly.close();
            p.setColor(0xFFFFFFFF);
            c.drawPath(belly, p);
        }
    }

    /** Windows 11 风格的蓝色圆环：缺口弧匀速旋转。 */
    static class RingSpinnerView extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF oval = new RectF();
        private ValueAnimator anim;
        private float angle;

        RingSpinnerView(android.content.Context c) {
            super(c);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeCap(Paint.Cap.ROUND);
            p.setColor(0xFF2E7CF6);
        }

        void start() {
            if (anim != null) return;
            anim = ValueAnimator.ofFloat(0f, 360f);
            anim.setDuration(900);
            anim.setRepeatCount(ValueAnimator.INFINITE);
            anim.setInterpolator(new LinearInterpolator());
            anim.addUpdateListener(a -> {
                angle = (float) a.getAnimatedValue();
                invalidate();
            });
            anim.start();
        }

        @Override protected void onDetachedFromWindow() {
            if (anim != null) { anim.cancel(); anim = null; }
            super.onDetachedFromWindow();
        }

        @Override protected void onDraw(Canvas c) {
            super.onDraw(c);
            float w = getWidth(), h = getHeight();
            float pad = Math.max(3f, w * 0.12f);
            oval.set(pad, pad, w - pad, h - pad);
            p.setStrokeWidth(Math.max(3f, w * 0.10f));
            p.setAlpha(48);
            c.drawArc(oval, 0, 360, false, p);
            p.setAlpha(255);
            c.save();
            c.rotate(angle, w / 2f, h / 2f);
            c.drawArc(oval, -90, 92, false, p);
            c.restore();
        }
    }
}
