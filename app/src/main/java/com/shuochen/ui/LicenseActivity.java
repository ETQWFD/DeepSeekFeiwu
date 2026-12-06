package com.shuochen.ui;

import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;

import com.shuochen.R;
import com.shuochen.util.CloudSync;
import com.shuochen.util.LicenseStore;

/** 首次使用许可协议：不同意则退出，同意后进入登录或主界面。 */
public class LicenseActivity extends AppCompatActivity {
    private int dp(int v) { return Math.round(getResources().getDisplayMetrics().density * v); }

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(build());
    }

    private View build() {
        ScrollView sv = new ScrollView(this);
        sv.setFillViewport(true);
        sv.setBackgroundColor(ContextCompat.getColor(this, R.color.settings_bg));
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(22), dp(26), dp(22), dp(24));
        sv.addView(root);

        TextView title = new TextView(this);
        title.setText("用户许可与隐私协议");
        title.setTextSize(21);
        title.setTypeface(null, Typeface.BOLD);
        title.setTextColor(ContextCompat.getColor(this, R.color.text_primary));
        root.addView(title);

        TextView sub = new TextView(this);
        sub.setText("首次使用请阅读并同意以下内容");
        sub.setTextSize(12);
        sub.setTextColor(ContextCompat.getColor(this, R.color.text_secondary));
        sub.setPadding(0, dp(6), 0, dp(16));
        root.addView(sub);

        TextView body = new TextView(this);
        body.setText("1. 本软件需要注册/登录账号后才能使用。账号用于在你的多台设备之间恢复对话、头像和 AI 配置。\n\n"
                + "2. 聊天内容、用户上传图片和 AI 配置会加密后保存到私有仓库；邮箱和账号目录为明文，用于核对账号归属。\n\n"
                + "3. 注销账号会进入 7 天冷静期。冷静期内不能使用 AI；7 天内可在「设置 → 账户与云同步 → 取消注销」恢复。冷静期结束后，云端账号、对话、头像和 AI 配置会被删除。\n\n"
                + "4. 退出登录只退出当前设备，不会删除云端数据；在其他设备登录同一邮箱仍可查看历史对话。\n\n"
                + "5. 请勿在对话中提交违法、侵权或危害他人的内容。软件按现状提供，开发者不对因使用产生的间接损失负责。\n\n"
                + "6. 本项目包含 MIT 许可的开源代码，第三方组件版权归原作者所有。\n\n"
                + "点击“同意并继续”表示你已阅读并同意本协议。");
        body.setTextSize(14);
        body.setLineSpacing(dp(5), 1f);
        body.setTextColor(ContextCompat.getColor(this, R.color.text_primary));
        body.setPadding(0, 0, 0, dp(22));
        root.addView(body);

        TextView agree = action("同意并继续", true);
        agree.setOnClickListener(v -> {
            LicenseStore.accept(this);
            Intent next = new Intent(this, CloudSync.isLoggedIn(this) ? MainActivity.class : LoginActivity.class);
            startActivity(next);
            finish();
        });
        root.addView(agree);

        TextView reject = action("不同意并退出", false);
        reject.setTextColor(ContextCompat.getColor(this, R.color.err));
        reject.setOnClickListener(v -> finishAffinity());
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rlp.topMargin = dp(10);
        root.addView(reject, rlp);

        com.shuochen.util.TopScrim.apply(this, sv);
        return sv;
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
        t.setPadding(dp(18), dp(14), dp(18), dp(14));
        return t;
    }
}
