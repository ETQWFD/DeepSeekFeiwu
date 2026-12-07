package com.shuochen.ui;

import android.app.Dialog;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;

import com.shuochen.util.Motion;

/**
 * 账户与订阅页：仿豆包订阅的深色套餐页。
 *
 * 当前版本没有接支付：套餐、价格、额度全部是展示值；点击“立即升级”只弹
 * “无法完成购买”，不扣费、不改账户状态。协议勾选只作展示，不产生交易。
 */
public class SubscriptionActivity extends AppCompatActivity {
    private static final int BG = 0xFF0B0B0C;
    private static final int CARD = 0xFF17171A;
    private static final int CARD_SELECTED = 0xFF101B31;
    private static final int LINE = 0xFF2A2A2E;
    private static final int TEXT = 0xFFF5F5F7;
    private static final int MUTED = 0xFF9CA3AF;
    private static final int BLUE = 0xFF2E7CF6;

    private final String[] names = {"免费", "标准", "加强", "高级"};
    private final String[] en = {"FREE", "STANDARD", "PLUS", "ULTIMATE"};
    private final int[] monthPrice = {0, 68, 128, 298};
    private final int[] yearPrice = {0, 688, 1288, 2988};
    private final String[] quotas = {"0", "9,000", "20,000", "50,000"};

    private int plan = 1;
    private boolean annual = false;
    private boolean agreed = false;

    private LinearLayout tabRow;
    private LinearLayout priceRow;
    private LinearLayout benefits;
    private TextView quotaValue;
    private TextView quotaHint;
    private TextView buy;
    private TextView agreeDot;

    private int dp(int v) { return Math.round(getResources().getDisplayMetrics().density * v); }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().setStatusBarColor(BG);
        getWindow().getDecorView().setSystemUiVisibility(0);
        setContentView(build());
        render();
    }

    private View build() {
        ScrollView sv = new ScrollView(this);
        sv.setFillViewport(true);
        sv.setVerticalScrollBarEnabled(false);
        sv.setBackgroundColor(BG);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(18), dp(38), dp(18), dp(30));
        sv.addView(root, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView back = new TextView(this);
        back.setText("‹");
        back.setTextSize(30);
        back.setTextColor(TEXT);
        back.setGravity(Gravity.CENTER);
        back.setPadding(dp(8), 0, dp(12), dp(4));
        back.setOnClickListener(v -> finish());
        head.addView(back);
        TextView title = new TextView(this);
        title.setText("deepseek_废物 订阅");
        title.setTextSize(19);
        title.setTypeface(null, Typeface.BOLD);
        title.setTextColor(TEXT);
        title.setGravity(Gravity.CENTER);
        head.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        // 右侧留一个与返回键等宽的占位，保证标题真正居中
        View spacer = new View(this);
        head.addView(spacer, new LinearLayout.LayoutParams(dp(44), dp(1)));
        root.addView(head);

        tabRow = new LinearLayout(this);
        tabRow.setOrientation(LinearLayout.HORIZONTAL);
        root.addView(tabRow, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(52)));

        priceRow = new LinearLayout(this);
        priceRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        plp.topMargin = dp(18);
        root.addView(priceRow, plp);

        benefits = new LinearLayout(this);
        benefits.setOrientation(LinearLayout.VERTICAL);
        benefits.setPadding(dp(18), dp(16), dp(18), dp(14));
        benefits.setBackground(round(CARD, dp(22), LINE, dp(1)));
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        blp.topMargin = dp(18);
        root.addView(benefits, blp);

        buy = new TextView(this);
        buy.setText("立即升级");
        buy.setTextSize(17);
        buy.setTypeface(null, Typeface.BOLD);
        buy.setTextColor(Color.WHITE);
        buy.setGravity(Gravity.CENTER);
        buy.setBackground(round(BLUE, dp(28), 0, 0));
        buy.setOnClickListener(v -> showIosUnavailable());
        LinearLayout.LayoutParams buyLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(56));
        buyLp.topMargin = dp(22);
        root.addView(buy, buyLp);

        LinearLayout agree = new LinearLayout(this);
        agree.setOrientation(LinearLayout.HORIZONTAL);
        agree.setGravity(Gravity.TOP);
        agree.setPadding(dp(2), dp(14), dp(2), 0);
        agreeDot = new TextView(this);
        agreeDot.setText("✓");
        agreeDot.setTextSize(12);
        agreeDot.setGravity(Gravity.CENTER);
        agreeDot.setTextColor(Color.TRANSPARENT);
        agreeDot.setBackground(round(0x00000000, dp(11), 0xFF4B5563, dp(1)));
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(dp(22), dp(22));
        dlp.topMargin = dp(1);
        agree.addView(agreeDot, dlp);
        TextView agreeText = new TextView(this);
        agreeText.setText("已阅读并同意《付费服务协议》《自动续费规则》《扣款授权协议》");
        agreeText.setTextSize(12);
        agreeText.setTextColor(MUTED);
        agreeText.setLineSpacing(dp(3), 1f);
        LinearLayout.LayoutParams atlp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        atlp.leftMargin = dp(8);
        agree.addView(agreeText, atlp);
        View.OnClickListener toggle = v -> {
            agreed = !agreed;
            agreeDot.setTextColor(agreed ? Color.WHITE : Color.TRANSPARENT);
            agreeDot.setBackground(round(agreed ? BLUE : 0x00000000, dp(11),
                    agreed ? BLUE : 0xFF4B5563, dp(1)));
        };
        agreeDot.setOnClickListener(toggle);
        agreeText.setOnClickListener(toggle);
        root.addView(agree);

        TextView note = new TextView(this);
        note.setText("点击“立即升级”只会提示开发者未开启此功能，不会发起支付、不会扣费，也不会改变当前普通账户。");
        note.setTextSize(11);
        note.setTextColor(0xFF6B7280);
        note.setLineSpacing(dp(3), 1f);
        note.setPadding(dp(2), dp(12), dp(2), 0);
        root.addView(note);
        return sv;
    }

    private void render() {
        renderTabs();
        renderPrices();
        renderBenefits();
    }

    private void renderTabs() {
        tabRow.removeAllViews();
        for (int i = 0; i < names.length; i++) {
            final int idx = i;
            TextView t = new TextView(this);
            t.setText(names[i]);
            t.setTextSize(14);
            t.setTypeface(null, idx == plan ? Typeface.BOLD : Typeface.NORMAL);
            t.setGravity(Gravity.CENTER);
            t.setTextColor(idx == plan ? 0xFF7CB3FF : MUTED);
            t.setBackground(round(idx == plan ? 0xFF182337 : CARD, dp(26),
                    idx == plan ? BLUE : 0x00000000, idx == plan ? dp(1) : 0));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
            if (i > 0) lp.leftMargin = dp(4);
            t.setOnClickListener(v -> {
                plan = idx;
                if (plan == 0) annual = false;
                render();
            });
            tabRow.addView(t, lp);
        }
    }

    private void renderPrices() {
        priceRow.removeAllViews();
        if (plan == 0) {
            priceRow.addView(priceCard("永久免费", "¥0", true, false), weight());
            return;
        }
        priceRow.addView(priceCard("连续包月", "¥ " + monthPrice[plan], !annual, false), weight());
        LinearLayout.LayoutParams gap = weight();
        gap.leftMargin = dp(10);
        priceRow.addView(priceCard("连续包年", "¥ " + yearPrice[plan], annual, true), gap);
    }

    private View priceCard(String label, String price, boolean selected, boolean year) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setPadding(dp(16), dp(16), dp(16), dp(16));
        c.setBackground(round(selected ? CARD_SELECTED : CARD, dp(20),
                selected ? BLUE : 0x00000000, selected ? dp(2) : 0));

        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        TextView dot = new TextView(this);
        dot.setText(selected ? "✓" : "");
        dot.setTextSize(11);
        dot.setGravity(Gravity.CENTER);
        dot.setTextColor(selected ? Color.WHITE : 0xFF6B7280);
        dot.setBackground(round(selected ? BLUE : 0x00000000, dp(10),
                selected ? BLUE : 0xFF4B5563, dp(1)));
        top.addView(dot, new LinearLayout.LayoutParams(dp(20), dp(20)));
        TextView l = new TextView(this);
        l.setText(label);
        l.setTextSize(14);
        l.setTextColor(selected ? 0xFFE8F1FF : MUTED);
        l.setPadding(dp(8), 0, 0, 0);
        top.addView(l);
        c.addView(top);

        TextView p = new TextView(this);
        p.setText(price);
        p.setTextSize(27);
        p.setTypeface(null, Typeface.BOLD);
        p.setTextColor(selected ? 0xFF7CB3FF : TEXT);
        p.setPadding(0, dp(14), 0, 0);
        c.addView(p);
        if (year) {
            TextView y = new TextView(this);
            y.setText("约 ¥" + Math.round(yearPrice[plan] / 12f) + " / 月");
            y.setTextSize(11);
            y.setTextColor(MUTED);
            y.setPadding(0, dp(2), 0, 0);
            c.addView(y);
        }
        c.setOnClickListener(v -> { annual = year; renderPrices(); });
        return c;
    }

    private void renderBenefits() {
        benefits.removeAllViews();
        TextView head = new TextView(this);
        head.setText("包含免费套餐的全部权益，以及每月");
        head.setTextSize(13);
        head.setTextColor(0xFFD1D5DB);
        benefits.addView(head);

        LinearLayout quota = new LinearLayout(this);
        quota.setOrientation(LinearLayout.HORIZONTAL);
        quota.setGravity(Gravity.BOTTOM);
        quota.setPadding(0, dp(4), 0, 0);
        quotaValue = new TextView(this);
        quotaValue.setText(quotas[plan]);
        quotaValue.setTextSize(30);
        quotaValue.setTypeface(null, Typeface.BOLD);
        quotaValue.setTextColor(0xFF7CB3FF);
        quota.addView(quotaValue);
        TextView qh = new TextView(this);
        qh.setText(" 额度");
        qh.setTextSize(14);
        qh.setTextColor(TEXT);
        qh.setPadding(0, 0, 0, dp(5));
        quota.addView(qh);
        benefits.addView(quota);

        View line = new View(this);
        line.setBackgroundColor(LINE);
        LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(1)));
        llp.topMargin = dp(14);
        llp.bottomMargin = dp(8);
        benefits.addView(line, llp);

        String[][] rows = {
                {"高峰期优先使用", "✓"},
                {"更高的 AI 响应优先级", "✓"},
                {"内置 AI 升级到 Pro 通道", "✓"},
                {"可配置更多定时任务", "✓"},
                {"云端同步与多端历史", "✓"},
                {"图片生成优先高清通道", plan >= 2 ? "✓" : "—"},
                {"视频生成延长到 30 秒", plan >= 2 ? "✓" : "—"},
                {"本地模型/图片模型优先下载", plan >= 3 ? "✓" : "—"}
        };
        for (String[] r : rows) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(0, dp(5), 0, dp(5));
            TextView mark = new TextView(this);
            boolean yes = "✓".equals(r[1]);
            mark.setText(yes ? "✓" : "—");
            mark.setTextSize(13);
            mark.setTypeface(null, Typeface.BOLD);
            mark.setTextColor(yes ? 0xFF7CB3FF : 0xFF4B5563);
            mark.setGravity(Gravity.CENTER);
            row.addView(mark, new LinearLayout.LayoutParams(dp(24), dp(20)));
            TextView tx = new TextView(this);
            tx.setText(r[0]);
            tx.setTextSize(13);
            tx.setTextColor(yes ? TEXT : 0xFF6B7280);
            tx.setPadding(dp(8), 0, 0, 0);
            row.addView(tx);
            benefits.addView(row);
        }
    }

    private LinearLayout.LayoutParams weight() {
        return new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
    }

    private GradientDrawable round(int color, int radius, int stroke, int strokeW) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(radius);
        if (strokeW > 0) d.setStroke(strokeW, stroke);
        return d;
    }

    /** iOS 风格未开放提示：不扣费，只说明当前版本未接支付。 */
    private void showIosUnavailable() {
        final Dialog d = new Dialog(this);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER_HORIZONTAL);
        box.setBackground(round(Color.WHITE, dp(22), 0, 0));
        box.setPadding(dp(22), dp(22), dp(22), 0);

        TextView title = new TextView(this);
        title.setText("无法完成购买");
        title.setTextColor(0xFF111111);
        title.setTextSize(17);
        title.setTypeface(null, Typeface.BOLD);
        title.setGravity(Gravity.CENTER);
        box.addView(title);

        TextView msg = new TextView(this);
        msg.setText("当前版本未接支付，套餐只作展示。开发者未开启此功能，不会扣费，账户仍是普通账户。");
        msg.setTextColor(0xFF6B7280);
        msg.setTextSize(14);
        msg.setGravity(Gravity.CENTER);
        msg.setLineSpacing(dp(4), 1f);
        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        mlp.setMargins(0, dp(10), 0, dp(20));
        box.addView(msg, mlp);

        View divider = new View(this);
        divider.setBackgroundColor(0xFFE5E7EB);
        box.addView(divider, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(1))));

        TextView ok = new TextView(this);
        ok.setText("好");
        ok.setTextColor(0xFF007AFF);
        ok.setTextSize(17);
        ok.setGravity(Gravity.CENTER);
        ok.setPadding(0, dp(13), 0, dp(13));
        ok.setOnClickListener(v -> d.dismiss());
        box.addView(ok, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        d.setContentView(box);
        d.setCanceledOnTouchOutside(true);
        Window w = d.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            int width = Math.min(dp(320), Math.round(getResources().getDisplayMetrics().widthPixels * 0.84f));
            w.setLayout(width, ViewGroup.LayoutParams.WRAP_CONTENT);
            w.setGravity(Gravity.CENTER);
        }
        Motion.enterDialog(d, this);
        d.show();
    }
}
