package com.shuochen.ui;

import android.app.Dialog;
import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;

import com.shuochen.R;
import com.shuochen.util.Motion;

/**
 * 账户与订阅页。
 *
 * 当前版本只提供普通账户；白银 / 黄金 / 至尊为展示位，点击后统一弹出
 * iOS 风格“开发者未开启此功能”提示，不产生任何真实扣费。
 */
public class SubscriptionActivity extends AppCompatActivity {

    private int dp(int v) {
        return Math.round(getResources().getDisplayMetrics().density * v);
    }

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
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
        sv.addView(root, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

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
        title.setText("账户与订阅");
        title.setTextColor(ContextCompat.getColor(this, R.color.text_primary));
        title.setTextSize(17);
        title.setTypeface(null, Typeface.BOLD);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tlp.setMargins(dp(10), 0, 0, 0);
        header.addView(title, tlp);
        root.addView(header);

        TextView sub = new TextView(this);
        sub.setText("当前为普通账户。订阅功能尚未开放，所有套餐仅作展示。");
        sub.setTextColor(ContextCompat.getColor(this, R.color.text_secondary));
        sub.setTextSize(13);
        sub.setLineSpacing(dp(3), 1f);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.setMargins(dp(2), dp(2), dp(2), dp(16));
        root.addView(sub, slp);

        // 当前账户卡
        LinearLayout account = card();
        LinearLayout accountRow = new LinearLayout(this);
        accountRow.setOrientation(LinearLayout.HORIZONTAL);
        accountRow.setGravity(Gravity.CENTER_VERTICAL);
        accountRow.setPadding(dp(16), dp(16), dp(16), dp(16));
        account.addView(accountRow);

        TextView avatar = new TextView(this);
        avatar.setText("普");
        avatar.setTextSize(18);
        avatar.setTypeface(null, Typeface.BOLD);
        avatar.setTextColor(Color.WHITE);
        avatar.setGravity(Gravity.CENTER);
        GradientDrawable avatarBg = new GradientDrawable();
        avatarBg.setShape(GradientDrawable.OVAL);
        avatarBg.setColor(ContextCompat.getColor(this, R.color.primary));
        avatar.setBackground(avatarBg);
        accountRow.addView(avatar, new LinearLayout.LayoutParams(dp(44), dp(44)));

        LinearLayout accountText = new LinearLayout(this);
        accountText.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams atlp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        atlp.setMargins(dp(12), 0, 0, 0);
        accountRow.addView(accountText, atlp);
        TextView accountName = new TextView(this);
        accountName.setText("普通账户");
        accountName.setTextColor(ContextCompat.getColor(this, R.color.text_primary));
        accountName.setTextSize(16);
        accountName.setTypeface(null, Typeface.BOLD);
        accountText.addView(accountName);
        TextView accountDesc = new TextView(this);
        accountDesc.setText("默认账户 · 基础对话与工具");
        accountDesc.setTextColor(ContextCompat.getColor(this, R.color.text_secondary));
        accountDesc.setTextSize(12);
        accountDesc.setPadding(0, dp(3), 0, 0);
        accountText.addView(accountDesc);

        TextView badge = new TextView(this);
        badge.setText("当前");
        badge.setTextSize(12);
        badge.setTextColor(ContextCompat.getColor(this, R.color.text_secondary));
        GradientDrawable badgeBg = new GradientDrawable();
        badgeBg.setCornerRadius(dp(20));
        badgeBg.setColor(ContextCompat.getColor(this, R.color.settings_bg));
        badge.setBackground(badgeBg);
        badge.setPadding(dp(10), dp(4), dp(10), dp(4));
        accountRow.addView(badge);

        root.addView(account, cardLp(14));

        addSectionTitle(root, "选择套餐");
        addPlan(root, "白银", "SILVER", "¥9.9 / 月", "¥99 / 年",
                "基础云端同步 · 标准生图额度");
        addPlan(root, "黄金", "GOLD", "¥19.9 / 月", "¥199 / 年",
                "更高额度 · 优先通道 · 高清生图");
        addPlan(root, "至尊 · 顶级", "ULTIMATE", "终身 ¥399", null,
                "终身使用 · 全部功能 · 最高优先级");

        TextView note = new TextView(this);
        note.setText("说明：当前版本未接入支付，点击任意套餐只会提示“开发者未开启此功能”。不会扣费，也不会改变账户状态。");
        note.setTextColor(ContextCompat.getColor(this, R.color.text_secondary));
        note.setTextSize(12);
        note.setLineSpacing(dp(4), 1f);
        LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        nlp.setMargins(dp(4), dp(16), dp(4), 0);
        root.addView(note, nlp);

        com.shuochen.util.TopScrim.apply(this, sv);
        return sv;
    }

    private void addSectionTitle(LinearLayout root, String text) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextColor(ContextCompat.getColor(this, R.color.text_primary));
        tv.setTextSize(15);
        tv.setTypeface(null, Typeface.BOLD);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(dp(4), dp(6), dp(4), dp(10));
        root.addView(tv, lp);
    }

    private void addPlan(LinearLayout root, String name, String en, String price1,
                         String price2, String desc) {
        LinearLayout c = card();
        c.setOrientation(LinearLayout.VERTICAL);
        c.setPadding(dp(16), dp(16), dp(16), dp(14));

        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        c.addView(top);

        TextView title = new TextView(this);
        title.setText(name);
        title.setTextColor(ContextCompat.getColor(this, R.color.text_primary));
        title.setTextSize(17);
        title.setTypeface(null, Typeface.BOLD);
        top.addView(title);

        TextView tag = new TextView(this);
        tag.setText(en);
        tag.setTextSize(10);
        tag.setTextColor(ContextCompat.getColor(this, R.color.text_secondary));
        GradientDrawable tagBg = new GradientDrawable();
        tagBg.setCornerRadius(dp(20));
        tagBg.setColor(ContextCompat.getColor(this, R.color.settings_bg));
        tag.setBackground(tagBg);
        tag.setPadding(dp(8), dp(3), dp(8), dp(3));
        LinearLayout.LayoutParams tagLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tagLp.setMargins(dp(8), 0, 0, 0);
        top.addView(tag, tagLp);

        TextView descTv = new TextView(this);
        descTv.setText(desc);
        descTv.setTextColor(ContextCompat.getColor(this, R.color.text_secondary));
        descTv.setTextSize(12);
        descTv.setPadding(0, dp(6), 0, dp(12));
        c.addView(descTv);

        LinearLayout prices = new LinearLayout(this);
        prices.setOrientation(LinearLayout.HORIZONTAL);
        c.addView(prices);

        if (price2 == null) {
            prices.addView(pricePill(price1, true), weightLp());
        } else {
            prices.addView(pricePill(price1, false), weightLp());
            LinearLayout.LayoutParams gap = weightLp();
            gap.setMargins(dp(8), 0, 0, 0);
            prices.addView(pricePill(price2, true), gap);
        }

        TextView action = new TextView(this);
        action.setText("选择套餐");
        action.setTextSize(14);
        action.setTypeface(null, Typeface.BOLD);
        action.setTextColor(Color.WHITE);
        action.setGravity(Gravity.CENTER);
        GradientDrawable actionBg = new GradientDrawable();
        actionBg.setCornerRadius(dp(22));
        actionBg.setColor(ContextCompat.getColor(this, R.color.primary));
        action.setBackground(actionBg);
        action.setPadding(0, dp(11), 0, dp(11));
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        alp.topMargin = dp(12);
        action.setOnClickListener(v -> showIosUnavailable());
        c.addView(action, alp);

        root.addView(c, cardLp(12));
    }

    private TextView pricePill(String text, boolean selected) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextSize(13);
        tv.setGravity(Gravity.CENTER);
        tv.setTypeface(null, selected ? Typeface.BOLD : Typeface.NORMAL);
        tv.setTextColor(ContextCompat.getColor(this,
                selected ? R.color.text_primary : R.color.text_secondary));
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(12));
        bg.setColor(ContextCompat.getColor(this, R.color.settings_bg));
        if (selected) bg.setStroke(dp(1), ContextCompat.getColor(this, R.color.text_primary));
        tv.setBackground(bg);
        tv.setPadding(dp(8), dp(9), dp(8), dp(9));
        return tv;
    }

    private LinearLayout.LayoutParams weightLp() {
        return new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
    }

    private LinearLayout card() {
        LinearLayout c = new LinearLayout(this);
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(18));
        bg.setColor(ContextCompat.getColor(this, R.color.settings_card));
        c.setBackground(bg);
        return c;
    }

    private LinearLayout.LayoutParams cardLp(int bottom) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(bottom);
        return lp;
    }

    /** iOS 风格未开放提示：窄卡片、圆角、细分隔线、单一蓝色按钮 */
    private void showIosUnavailable() {
        final Dialog d = new Dialog(this);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER_HORIZONTAL);
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(22));
        bg.setColor(Color.WHITE);
        box.setBackground(bg);
        box.setPadding(dp(22), dp(22), dp(22), 0);

        TextView title = new TextView(this);
        title.setText("无法完成购买");
        title.setTextColor(Color.parseColor("#111111"));
        title.setTextSize(17);
        title.setTypeface(null, Typeface.BOLD);
        title.setGravity(Gravity.CENTER);
        box.addView(title);

        TextView msg = new TextView(this);
        msg.setText("开发者未开启此功能，只能使用普通账户。");
        msg.setTextColor(Color.parseColor("#6B7280"));
        msg.setTextSize(14);
        msg.setGravity(Gravity.CENTER);
        msg.setLineSpacing(dp(4), 1f);
        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        mlp.setMargins(0, dp(10), 0, dp(20));
        box.addView(msg, mlp);

        View divider = new View(this);
        divider.setBackgroundColor(Color.parseColor("#E5E7EB"));
        box.addView(divider, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, Math.round(getResources().getDisplayMetrics().density * 0.6f))));

        TextView ok = new TextView(this);
        ok.setText("好");
        ok.setTextColor(Color.parseColor("#007AFF"));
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
            int width = Math.min(dp(300),
                    Math.round(getResources().getDisplayMetrics().widthPixels * 0.82f));
            w.setLayout(width, ViewGroup.LayoutParams.WRAP_CONTENT);
            w.setGravity(Gravity.CENTER);
        }
        Motion.enterDialog(d, this);
        d.show();
    }
}
