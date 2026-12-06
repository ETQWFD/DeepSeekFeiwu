package com.shuochen.ui;

import android.app.Dialog;
import android.content.Context;
import android.content.Intent;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;

import com.shuochen.R;
import com.shuochen.util.CloudSync;
import com.shuochen.util.Motion;
import com.shuochen.util.ToastUtil;

/** 邮箱 + 密码登录/自动注册；提交前必须先完成滑块验证。 */
public class LoginActivity extends AppCompatActivity {

    private EditText etEmail, etPassword;
    private TextView btnMain, btnSync, btnLogout, status;
    private boolean busy;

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
        root.setPadding(dp(20), dp(14), dp(20), dp(28));
        sv.addView(root);

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(0, dp(8), 0, dp(8));
        ImageButton back = new ImageButton(this);
        back.setImageResource(R.drawable.ic_back);
        back.setBackground(ContextCompat.getDrawable(this, R.drawable.icon_bg_solid));
        back.setOnClickListener(v -> finish());
        header.addView(back);
        TextView title = new TextView(this);
        title.setText("云同步账户");
        title.setTextColor(ContextCompat.getColor(this, R.color.text_primary));
        title.setTextSize(17);
        title.setTypeface(null, Typeface.BOLD);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tlp.setMargins(dp(10), 0, 0, 0);
        header.addView(title, tlp);
        root.addView(header);

        TextView hint = new TextView(this);
        hint.setText("账号、聊天、AI 配置会加密后存进私有仓库；换手机登录同一邮箱即可恢复。");
        hint.setTextColor(ContextCompat.getColor(this, R.color.text_secondary));
        hint.setTextSize(13);
        hint.setLineSpacing(dp(4), 1f);
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hlp.setMargins(dp(2), dp(2), dp(2), dp(18));
        root.addView(hint, hlp);

        status = new TextView(this);
        status.setText("状态：" + CloudSync.status(this) + " · " + CloudSync.lastSyncText(this));
        status.setTextColor(ContextCompat.getColor(this, R.color.text_secondary));
        status.setTextSize(12);
        status.setPadding(dp(4), 0, dp(4), dp(12));
        root.addView(status);

        boolean isLogged = CloudSync.isLoggedIn(this);
        if (isLogged) {
            TextView card = new TextView(this);
            card.setText("已登录\n" + CloudSync.email(this) + "\n" + CloudSync.deleteStatusText(this));
            card.setTextColor(ContextCompat.getColor(this, R.color.text_primary));
            card.setTextSize(15);
            card.setLineSpacing(dp(8), 1f);
            card.setPadding(dp(18), dp(18), dp(18), dp(18));
            GradientDrawable cbg = new GradientDrawable();
            cbg.setCornerRadius(dp(18));
            cbg.setColor(ContextCompat.getColor(this, R.color.settings_card));
            cbg.setStroke(dp(1), ContextCompat.getColor(this, R.color.border));
            card.setBackground(cbg);
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            clp.bottomMargin = dp(14);
            root.addView(card, clp);

            TextView backBtn = action("返回", true);
            backBtn.setOnClickListener(v -> finish());
            root.addView(backBtn, actionLp());

            TextView tip = new TextView(this);
            tip.setText("聊天和头像会在消息完成后自动同步；退出登录、注销账号请到「设置 → 账户与云同步」。");
            tip.setTextColor(ContextCompat.getColor(this, R.color.text_secondary));
            tip.setTextSize(12);
            tip.setLineSpacing(dp(4), 1f);
            tip.setPadding(dp(4), dp(6), dp(4), 0);
            root.addView(tip);
            com.shuochen.util.TopScrim.apply(this, sv);
            return sv;
        }

        etEmail = input("QQ 邮箱 / 邮箱", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS);
        etPassword = input("密码（至少 6 位）", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        etEmail.setText(CloudSync.email(this));
        root.addView(etEmail, fieldLp());
        root.addView(etPassword, fieldLp());

        btnMain = action("登录 / 注册", true);
        btnMain.setOnClickListener(v -> beginCaptcha());
        root.addView(btnMain, actionLp());

        btnSync = action("立即同步", false);
        btnSync.setOnClickListener(v -> {
            if (!CloudSync.isLoggedIn(this)) {
                ToastUtil.show(this, "请先登录");
                return;
            }
            setBusy(true, "同步中…");
            new Thread(() -> {
                try {
                    CloudSync.syncNow(this);
                    runOnUiThread(() -> {
                        setBusy(false, "");
                        status.setText("状态：已登录 · " + CloudSync.lastSyncText(this));
                        ToastUtil.show(this, "同步完成");
                    });
                } catch (Throwable t) {
                    runOnUiThread(() -> {
                        setBusy(false, "");
                        ToastUtil.show(this, "同步失败：" + brief(t));
                    });
                }
            }, "cloud-manual-sync").start();
        });
        root.addView(btnSync, actionLp());

        btnLogout = action("退出登录", false);
        btnLogout.setTextColor(ContextCompat.getColor(this, R.color.err));
        btnLogout.setOnClickListener(v -> {
            CloudSync.logout(this);
            ToastUtil.show(this, "已退出");
            recreate();
        });
        root.addView(btnLogout, actionLp());

        TextView note = new TextView(this);
        note.setText("加密说明：密码只在本机用于 PBKDF2 派生密钥，云端只保存 salt 与校验值；聊天内容用 AES-GCM 加密。仓库 Token 泄露时可删除数据，但无法读取聊天内容。");
        note.setTextColor(ContextCompat.getColor(this, R.color.text_secondary));
        note.setTextSize(11);
        note.setLineSpacing(dp(4), 1f);
        LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        nlp.setMargins(dp(4), dp(18), dp(4), 0);
        root.addView(note, nlp);

        boolean logged = CloudSync.isLoggedIn(this);
        etEmail.setEnabled(!logged);
        etPassword.setEnabled(!logged);
        btnMain.setVisibility(logged ? View.GONE : View.VISIBLE);
        btnSync.setVisibility(logged ? View.VISIBLE : View.GONE);
        btnLogout.setVisibility(logged ? View.VISIBLE : View.GONE);

        com.shuochen.util.TopScrim.apply(this, sv);
        return sv;
    }

    private EditText input(String hint, int type) {
        EditText e = new EditText(this);
        e.setHint(hint);
        e.setTextSize(15);
        e.setSingleLine(true);
        e.setInputType(type);
        e.setHintTextColor(ContextCompat.getColor(this, R.color.text_secondary));
        e.setTextColor(ContextCompat.getColor(this, R.color.text_primary));
        e.setPadding(dp(16), dp(12), dp(16), dp(12));
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(16));
        bg.setColor(ContextCompat.getColor(this, R.color.settings_card));
        bg.setStroke(dp(1), ContextCompat.getColor(this, R.color.border));
        e.setBackground(bg);
        return e;
    }

    private LinearLayout.LayoutParams fieldLp() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(10);
        return lp;
    }

    private TextView action(String text, boolean primary) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(15);
        t.setTypeface(null, Typeface.BOLD);
        t.setGravity(Gravity.CENTER);
        t.setTextColor(primary ? Color.WHITE : ContextCompat.getColor(this, R.color.text_primary));
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(24));
        bg.setColor(primary ? ContextCompat.getColor(this, R.color.primary)
                : ContextCompat.getColor(this, R.color.settings_card));
        if (!primary) bg.setStroke(dp(1), ContextCompat.getColor(this, R.color.border));
        t.setBackground(bg);
        t.setPadding(dp(18), dp(13), dp(18), dp(13));
        return t;
    }

    private LinearLayout.LayoutParams actionLp() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(10);
        return lp;
    }

    private void beginCaptcha() {
        if (busy) return;
        String email = etEmail.getText().toString().trim();
        String pwd = etPassword.getText().toString();
        if (!email.contains("@")) { ToastUtil.show(this, "请输入正确邮箱"); return; }
        if (pwd.length() < 6) { ToastUtil.show(this, "密码至少 6 位"); return; }

        final Dialog d = new Dialog(this);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), dp(18), dp(20), dp(16));
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(22));
        bg.setColor(Color.WHITE);
        box.setBackground(bg);

        TextView t = new TextView(this);
        t.setText("安全验证");
        t.setTextSize(17);
        t.setTypeface(null, Typeface.BOLD);
        t.setTextColor(Color.BLACK);
        box.addView(t);
        TextView s = new TextView(this);
        s.setText("拖动滑块到缺口位置");
        s.setTextSize(13);
        s.setTextColor(Color.parseColor("#6B7280"));
        s.setPadding(0, dp(6), 0, dp(12));
        box.addView(s);

        SliderCaptchaView slider = new SliderCaptchaView(this);
        box.addView(slider, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(64)));

        d.setContentView(box);
        d.setCanceledOnTouchOutside(false);
        Window w = d.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            w.setLayout(Math.min(dp(310), Math.round(getResources().getDisplayMetrics().widthPixels * 0.86f)),
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            w.setGravity(Gravity.CENTER);
        }
        slider.onResult = ok -> {
            if (ok) {
                d.dismiss();
                doLogin(email, pwd);
            } else {
                slider.reset();
                ToastUtil.show(this, "验证失败，请重试");
            }
        };
        Motion.enterDialog(d, this);
        d.show();
    }

    private void doLogin(String email, String pwd) {
        setBusy(true, "登录中…");
        new Thread(() -> {
            try {
                CloudSync.Result r = CloudSync.loginOrRegister(this, email, pwd);
                sendBroadcast(new Intent("com.shuochen.CLOUD_RELOADED"));
                runOnUiThread(() -> {
                    setBusy(false, "");
                    ToastUtil.show(this, (r.isNew ? "注册成功" : "登录成功")
                            + "，当前 " + r.conversations + " 个对话");
                    Intent main = new Intent(this, MainActivity.class);
                    main.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TASK | Intent.FLAG_ACTIVITY_NEW_TASK);
                    startActivity(main);
                    finish();
                });
            } catch (Throwable t) {
                runOnUiThread(() -> {
                    setBusy(false, "");
                    ToastUtil.show(this, "失败：" + brief(t));
                });
            }
        }, "cloud-login").start();
    }

    private void setBusy(boolean b, String text) {
        busy = b;
        btnMain.setEnabled(!b);
        btnSync.setEnabled(!b);
        btnLogout.setEnabled(!b);
        if (text != null && !text.isEmpty()) status.setText(text);
    }

    private static String brief(Throwable t) {
        String m = t.getMessage();
        if (m == null) m = t.getClass().getSimpleName();
        return m.length() > 160 ? m.substring(0, 160) : m;
    }

    /** 随机缺口滑块：拖到目标位置 12dp 内即成功。 */
    static class SliderCaptchaView extends View {
        interface OnResult { void on(boolean ok); }
        OnResult onResult;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private float thumbX = 0f, targetX = 0f, startX = 0f;
        private boolean dragging = false;
        private boolean done = false;
        private final float thumbR;

        SliderCaptchaView(Context c) {
            super(c);
            thumbR = dp(c, 17);
            p.setStrokeCap(Paint.Cap.ROUND);
            reset();
        }

        private static int dp(Context c, int v) {
            return Math.round(c.getResources().getDisplayMetrics().density * v);
        }

        void reset() {
            done = false;
            thumbX = thumbR + dp(getContext(), 4);
            targetX = thumbR + dp(getContext(), 30) + (float) Math.random()
                    * Math.max(1, getWidth() - thumbR * 2 - dp(getContext(), 70));
            invalidate();
        }

        @Override protected void onSizeChanged(int w, int h, int ow, int oh) {
            super.onSizeChanged(w, h, ow, oh);
            reset();
        }

        @Override protected void onDraw(Canvas c) {
            float cy = getHeight() / 2f;
            float left = thumbR + dp(getContext(), 4);
            float right = getWidth() - thumbR - dp(getContext(), 4);
            p.setStyle(Paint.Style.FILL);
            p.setColor(Color.parseColor("#F2F3F5"));
            c.drawRoundRect(left - thumbR, cy - dp(getContext(), 18),
                    right + thumbR, cy + dp(getContext(), 18), dp(getContext(), 18), dp(getContext(), 18), p);
            // 缺口
            p.setColor(done ? Color.parseColor("#22C55E") : Color.parseColor("#D1D5DB"));
            c.drawCircle(targetX, cy, thumbR + dp(getContext(), 3), p);
            // 滑块
            p.setColor(done ? Color.parseColor("#22C55E") : Color.parseColor("#111318"));
            c.drawCircle(thumbX, cy, thumbR, p);
            p.setColor(Color.WHITE);
            p.setTextSize(dp(getContext(), 14));
            p.setTextAlign(Paint.Align.CENTER);
            c.drawText("→", thumbX, cy + dp(getContext(), 5), p);
        }

        @Override public boolean onTouchEvent(MotionEvent e) {
            if (done) return true;
            float cy = getHeight() / 2f;
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    if (Math.abs(e.getX() - thumbX) < thumbR * 2.4f
                            && Math.abs(e.getY() - cy) < thumbR * 2.4f) {
                        dragging = true;
                        startX = e.getX() - thumbX;
                    }
                    return true;
                case MotionEvent.ACTION_MOVE:
                    if (dragging) {
                        thumbX = Math.max(thumbR + dp(getContext(), 4),
                                Math.min(getWidth() - thumbR - dp(getContext(), 4), e.getX() - startX));
                        invalidate();
                    }
                    return true;
                case MotionEvent.ACTION_UP:
                    if (dragging) {
                        dragging = false;
                        boolean ok = Math.abs(thumbX - targetX) <= dp(getContext(), 12);
                        done = ok;
                        invalidate();
                        if (onResult != null) onResult.on(ok);
                    }
                    return true;
            }
            return super.onTouchEvent(e);
        }
    }
}
