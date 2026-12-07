package com.shuochen.ui;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.PopupWindow;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.core.content.ContextCompat;
import androidx.core.graphics.drawable.RoundedBitmapDrawable;
import androidx.core.graphics.drawable.RoundedBitmapDrawableFactory;

import com.shuochen.R;
import com.shuochen.api.Api;
import com.shuochen.local.QqBot;
import com.shuochen.util.AppLog;
import com.shuochen.util.Avatar;
import com.shuochen.util.Config;
import com.shuochen.util.CloudSync;
import com.shuochen.util.GitHubAuth;
import com.shuochen.util.PetStore;
import com.shuochen.util.PlazaStore;
import com.shuochen.util.Motion;
import com.shuochen.util.QqBotStore;
import com.shuochen.util.RemoteAssets;
import com.shuochen.util.T;
import com.shuochen.util.LocaleUtil;
import com.shuochen.util.ToastUtil;

import java.util.function.BiConsumer;
import java.util.function.Consumer;

/**
 * 设置页 UI 构建器（宿主无关）：手机端由 SettingsActivity 用，平板端由真 Dialog 用。
 * 所有上下文都通过 host 注入，避免依赖某个具体 Activity 实例。
 */
public class SettingsUi {
    private final Activity host;
    private final Runnable onClose;
    private final Consumer<Intent> onNavigate;
    private final boolean dialogMode;
    private final int avatarReqCode;
    private ImageView settingsAvatar;
    private TextView ggufPathView;
    private CheckBox ggufEnableView;
    private Runnable onConversationsChanged;

    /** 导入 DeepSeek 对话完成后通知主界面刷新会话列表 */
    public void setOnConversationsChanged(Runnable r) { this.onConversationsChanged = r; }

    public SettingsUi(Activity host, Runnable onClose, Consumer<Intent> onNavigate, boolean dialogMode) {
        this(host, onClose, onNavigate, dialogMode, 1003);
    }

    public SettingsUi(Activity host, Runnable onClose, Consumer<Intent> onNavigate,
                      boolean dialogMode, int avatarReqCode) {
        this.host = host;
        this.onClose = onClose;
        this.onNavigate = onNavigate;
        this.dialogMode = dialogMode;
        this.avatarReqCode = avatarReqCode;
    }

    private int dp(int v) {
        return Math.round(host.getResources().getDisplayMetrics().density * v);
    }

    /** 头像选择结果回调（转发给本构建器，手机端 Activity 用） */
    public void onAvatarPicked(android.net.Uri uri) {
        saveAvatarFromUri(uri);
    }

    /** 构建整页设置视图 */
    public View build() {
        ScrollView sv = new ScrollView(host);
        sv.setVerticalScrollBarEnabled(false);
        sv.setHorizontalScrollBarEnabled(false);
        if (dialogMode) {
            // 真 Dialog 模式：浅灰圆角底 + 纯白板块（window 本身透明，四周透出下层）
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(ContextCompat.getColor(host, R.color.settings_bg));
            bg.setCornerRadius(dp(24));
            sv.setBackground(bg);
        } else {
            sv.setBackgroundColor(ContextCompat.getColor(host, R.color.settings_bg));
        }
        LinearLayout root = new LinearLayout(host);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(20), dp(14), dp(20), dp(24));
        sv.addView(root);

        // 顶部标题栏
        LinearLayout header = new LinearLayout(host);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(0, dp(8), 0, dp(8));
        ImageButton back = new ImageButton(host);
        back.setImageResource(R.drawable.ic_back);
        back.setBackground(ContextCompat.getDrawable(host, R.drawable.icon_bg_solid));
        back.setOnClickListener(v -> onClose.run());
        header.addView(back);
        TextView title = new TextView(host);
        title.setText(T.get(host, "settings"));
        title.setTextColor(ContextCompat.getColor(host, R.color.text_primary));
        title.setTextSize(17);
        title.setTypeface(null, Typeface.BOLD);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tlp.setMargins(dp(10), 0, 0, 0);
        header.addView(title, tlp);
        root.addView(header);

        // 用户卡片（带头像）—— 自绘纯白圆角，避免 MaterialCardView 在该主题下发灰
        LinearLayout userCard = makeCard();
        LinearLayout.LayoutParams uclp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        uclp.topMargin = dp(10);
        uclp.bottomMargin = dp(16);
        root.addView(userCard, uclp);

        LinearLayout userRow = new LinearLayout(host);
        userRow.setOrientation(LinearLayout.HORIZONTAL);
        userRow.setGravity(Gravity.CENTER_VERTICAL);
        userRow.setPadding(dp(16), dp(16), dp(16), dp(16));
        userCard.addView(userRow, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        ImageView avatar = new ImageView(host);
        applyUserAvatar(avatar);
        settingsAvatar = avatar;
        avatar.setOnClickListener(v -> showAvatarChooser(avatar));
        userRow.addView(avatar, new LinearLayout.LayoutParams(dp(52), dp(52)));

        LinearLayout userInfo = new LinearLayout(host);
        userInfo.setOrientation(LinearLayout.VERTICAL);
        userInfo.setPadding(dp(14), 0, 0, 0);
        TextView name = new TextView(host);
        name.setText(CloudSync.name(host));
        name.setOnClickListener(v -> showRenameDialog(name));
        name.setPadding(0, 0, 0, dp(2));
        name.setTextColor(ContextCompat.getColor(host, R.color.text_primary));
        name.setTextSize(16);
        name.setTypeface(null, Typeface.BOLD);
        userInfo.addView(name);
        String curModel = Config.getModel(host);
        LinearLayout modelRow = new LinearLayout(host);
        modelRow.setOrientation(LinearLayout.HORIZONTAL);
        modelRow.setGravity(Gravity.CENTER_VERTICAL);
        ImageView modelLogo = new ImageView(host);
        RemoteAssets.get().into(modelLogo, modelIconName(curModel, Config.isModelConfigured(host)));
        modelRow.addView(modelLogo, new LinearLayout.LayoutParams(dp(18), dp(18)));
        TextView email = new TextView(host);
        email.setText(curModel == null || curModel.isEmpty() ? T.get(host, "common_loading") : curModel);
        email.setTextColor(ContextCompat.getColor(host, R.color.text_secondary));
        email.setTextSize(12);
        email.setPadding(dp(6), 0, 0, 0);
        modelRow.addView(email);
        userInfo.addView(modelRow);
        userRow.addView(userInfo, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        // 各功能卡片（常规项）
        String cm = Config.getModel(host);
        clickableCard(root, "ic_pts", T.get(host, "settings_config_model"),
                cm == null || cm.isEmpty() ? T.get(host, "common_loading") : cm, this::openConfigModel);
        clickableCard(root, "ic_pet", T.get(host, "settings_pet"), petValue(), this::showPetDialog);
        clickableCard(root, "ic_pet", T.get(host, "settings_pet_skin"), petSkinValue(), this::showPetSkinDialog);
        // 功能入口跟随插件状态：没装/关闭对应插件时不显示，避免用户点进去一头雾水。
        if (PlazaStore.isSkillEnabled(host, "github-repo")) {
            clickableCard(root, "provider_github_copilot", T.get(host, "settings_github_auth"),
                    githubValue(), this::showGitHubAuth);
        }
        clickableCard(root, "ic_terminal", T.get(host, "nav_terminal"),
                T.get(host, "settings_terminal_val"), () -> nav(TerminalActivity.class));
        clickableCard(root, "ic_stats", T.get(host, "settings_stats"),
                T.get(host, "settings_stats_val"), () -> nav(StatsActivity.class));
        clickableCard(root, "ic_theme", T.get(host, "settings_theme"), themeValue(),
                () -> nav(ThemeActivity.class));
        clickableCard(root, "ic_theme", T.get(host, "settings_language"), languageValue(),
                this::showLanguageDialog);
        clickableCard(root, "ic_notification", T.get(host, "settings_notification"),
                T.get(host, "settings_notification_val"), () -> nav(NotificationActivity.class));
        clickableCard(root, "ic_location", "权限中心",
                "相机 / 相册 / 通知 / 定位 / 日志", () -> nav(PermissionCenterActivity.class));
        if (PlazaStore.isSkillEnabled(host, "screen-reader")) {
            clickableCard(root, "ai_eye", T.get(host, "settings_phone_control"),
                    phoneControlValue(), this::openAccessibilitySettings);
        }

        // 本地模型 / 日志 / 导入 / 生图接口
        clickableCard(root, "ic_pts", T.get(host, "settings_local_model"),
                localModelValue(), this::showLocalModelDialog);
        clickableCard(root, "ic_stats", T.get(host, "settings_logs"),
                T.get(host, "settings_logs_val"), this::showLogDialog);
        clickableCard(root, "ic_fold", T.get(host, "settings_import"),
                T.get(host, "settings_import_val"), this::pickImportZip);
        clickableCard(root, "ic_image_btn", T.get(host, "settings_image_api"),
                imageValue(), this::showImageDialog);
        clickableCard(root, "ic_image_btn", "视频生成",
                Config.hasVideoApi(host) ? "自定义接口优先 · 失败自动兜底" : "内置免费通道 + 本地编码",
                () -> nav(VideoActivity.class));
        clickableCard(root, "ic_image_btn", "视频接口（可选）",
                Config.hasVideoApi(host) ? "已配置，优先使用" : "未配置，使用内置免费兜底",
                this::showVideoDialog);
        clickableCard(root, "ic_pts", "模型市场",
                "文字 GGUF + 本地图片模型", () -> nav(ModelMarketActivity.class));
        clickableCard(root, "ic_image_btn", "本地图片模型",
                Config.isLocalImageMode(host)
                        ? (Config.getLocalImageModelName(host).isEmpty() ? "Local Dream SD1.5" : Config.getLocalImageModelName(host))
                        : "未应用 · Local Dream 格式",
                () -> nav(ModelMarketActivity.class));
        clickableCard(root, "ic_location", T.get(host, "settings_amap_key"),
                amapValue(), this::showAmapKeyDialog);
        clickableCard(root, "ic_location", T.get(host, "settings_default_city"),
                cityValue(), this::showDefaultCityDialog);

        // 账户与订阅：默认普通账户，订阅暂未开放
        clickableCard(root, "ic_personal", "账户与订阅", "普通账户",
                () -> nav(SubscriptionActivity.class));
        clickableCard(root, "ic_qqbot", "加入群聊", "QQ 群 1078799843",
                this::openQqGroup);
        buildAccountCards(root);

        // 更多功能入口卡片：点击跳转到独立页面，展示 8 个进阶功能
        clickableCard(root, "ic_fold", T.get(host, "settings_more_features"),
                T.get(host, "settings_more_features_val"), () -> nav(MoreFeaturesActivity.class));

        card(root, "ic_version", T.get(host, "settings_version"), currentVersion());
        clickableCard(root, "ic_about", T.get(host, "settings_qqgroup"), "",
                () -> nav(AboutActivity.class));
        clickableCard(root, "ic_update", T.get(host, "settings_update"),
                T.get(host, "settings_update_val"), () -> checkUpdate(false));
        com.shuochen.util.TopScrim.apply(host, sv);
        return sv;
    }

    private void nav(Class<?> cls) {
        onNavigate.accept(new Intent(host, cls));
    }

    private void buildAccountCards(LinearLayout root) {
        if (!CloudSync.isLoggedIn(host)) {
            clickableCard(root, "ic_personal", "登录 / 注册", "登录后换手机自动恢复聊天和头像",
                    () -> nav(LoginActivity.class));
            return;
        }
        clickableCard(root, "ic_personal", "账户", CloudSync.email(host) + " · 已登录", () -> { });
        clickableCard(root, "ic_logout", "退出登录", "只退出本机，云端数据保留", this::confirmLogout);
        String pending = CloudSync.deleteStatusText(host);
        if (pending.isEmpty()) {
            clickableCard(root, "ic_delete", "注销账号", "7 天冷静期，期间可取消", this::confirmDeleteAccount);
        } else {
            clickableCard(root, "ic_delete", "取消注销", pending, this::confirmCancelDelete);
        }
    }

    private void refreshAccountUi() {
        if (dialogMode) onClose.run();
        else host.recreate();
    }


    /** 退出登录确认：iOS 风弹窗 + 5 秒倒计时，倒计时结束前“确认退出”不可点。 */
    private void confirmLogout() {
        final android.app.Dialog d = new android.app.Dialog(host);
        d.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE);
        LinearLayout box = new LinearLayout(host);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(22), dp(20), dp(22), dp(14));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.WHITE);
        bg.setCornerRadius(dp(22));
        box.setBackground(bg);

        TextView title = new TextView(host);
        title.setText("退出登录");
        title.setTextSize(17);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setTextColor(0xFF17171A);
        box.addView(title);

        TextView msg = new TextView(host);
        msg.setText("只退出这台设备，云端聊天、图片、头像都会保留。重新登录后仍可继续。");
        msg.setTextSize(14);
        msg.setTextColor(0xFF6B7280);
        msg.setLineSpacing(dp(3), 1f);
        msg.setPadding(0, dp(10), 0, dp(14));
        box.addView(msg);

        TextView ok = new TextView(host);
        ok.setText("确认退出（5s）");
        ok.setTextSize(15);
        ok.setTypeface(Typeface.DEFAULT_BOLD);
        ok.setTextColor(0xFF9CA3AF);
        ok.setGravity(Gravity.CENTER);
        ok.setPadding(0, dp(14), 0, dp(14));
        GradientDrawable okBg = new GradientDrawable();
        okBg.setColor(0xFFF1F2F4);
        okBg.setCornerRadius(dp(14));
        ok.setBackground(okBg);
        ok.setEnabled(false);
        box.addView(ok, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView cancel = new TextView(host);
        cancel.setText("取消");
        cancel.setTextSize(15);
        cancel.setTextColor(0xFF17171A);
        cancel.setGravity(Gravity.CENTER);
        cancel.setPadding(0, dp(13), 0, dp(8));
        box.addView(cancel, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        final int[] left = {5};
        final android.os.Handler h = new android.os.Handler(android.os.Looper.getMainLooper());
        Runnable tick = new Runnable() {
            @Override public void run() {
                if (!d.isShowing()) return;
                if (left[0] > 0) {
                    ok.setText("确认退出（" + left[0] + "s）");
                    left[0]--;
                    h.postDelayed(this, 1000);
                } else {
                    ok.setText("确认退出");
                    ok.setTextColor(Color.WHITE);
                    GradientDrawable on = new GradientDrawable();
                    on.setColor(0xFFE5484D);
                    on.setCornerRadius(dp(14));
                    ok.setBackground(on);
                    ok.setEnabled(true);
                }
            }
        };
        ok.setOnClickListener(v -> { d.dismiss(); doLogout(); });
        cancel.setOnClickListener(v -> d.dismiss());

        d.setContentView(box);
        android.view.Window w = d.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            w.setDimAmount(0.35f);
            w.addFlags(android.view.WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            int width = Math.min(host.getResources().getDimensionPixelSize(R.dimen.dialog_max_width),
                    Math.round(host.getResources().getDisplayMetrics().widthPixels * 0.86f));
            w.setLayout(width, ViewGroup.LayoutParams.WRAP_CONTENT);
            w.setGravity(Gravity.CENTER);
        }
        Motion.enterDialog(d, host);
        d.show();
        h.postDelayed(tick, 600);
    }

    private void doLogout() {
        ToastUtil.show(host, "正在同步云端，然后退出登录…");
        new Thread(() -> {
            // 最多等 6 秒把最后一条对话推上去；离线也不阻塞退出。
            if (CloudSync.isLoggedIn(host)) {
                Thread sync = new Thread(() -> {
                    try { CloudSync.syncNow(host); } catch (Throwable ignored) { }
                }, "logout-sync");
                sync.setDaemon(true);
                sync.start();
                try { sync.join(6000); } catch (InterruptedException ignored) { }
            }
            host.runOnUiThread(() -> {
                CloudSync.logout(host);
                ToastUtil.show(host, "已退出登录，请重新登录后使用");
                try {
                    Intent login = new Intent(host, LoginActivity.class);
                    login.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
                    host.startActivity(login);
                } catch (Throwable ignored) { }
                host.finish();
            });
        }, "logout").start();
    }

    private void confirmDeleteAccount() {
        if (!CloudSync.isLoggedIn(host)) {
            ToastUtil.show(host, "请先登录");
            return;
        }
        String pending = CloudSync.deleteStatusText(host);
        if (!pending.isEmpty()) {
            ToastUtil.show(host, pending);
            return;
        }

        final android.app.Dialog d = new android.app.Dialog(host);
        d.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE);
        LinearLayout box = new LinearLayout(host);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), dp(18), dp(20), dp(14));
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(22));
        bg.setColor(Color.WHITE);
        box.setBackground(bg);

        TextView title = new TextView(host);
        title.setText("注销账号");
        title.setTextSize(18);
        title.setTypeface(null, Typeface.BOLD);
        title.setTextColor(Color.BLACK);
        box.addView(title);

        TextView body = new TextView(host);
        body.setText("注销需要等待 7 天冷静期，账号不会立即删除。\n\n"
                + "冷静期内你不能使用 AI；如果反悔，可在「设置 → 账户与云同步」点击「取消注销」，账号和数据都会保留。\n\n"
                + "7 天冷静期结束后，账号、聊天记录、头像和 AI 配置会从云端删除。\n\n"
                + "请等待 6 秒后再点击确认。");
        body.setTextSize(13);
        body.setTextColor(Color.parseColor("#444444"));
        body.setLineSpacing(dp(4), 1f);
        body.setPadding(0, dp(10), 0, dp(16));
        box.addView(body);

        final TextView ok = new TextView(host);
        ok.setText("申请注销（6s）");
        ok.setTextSize(15);
        ok.setTypeface(null, Typeface.BOLD);
        ok.setGravity(Gravity.CENTER);
        ok.setTextColor(Color.WHITE);
        GradientDrawable okBg = new GradientDrawable();
        okBg.setCornerRadius(dp(22));
        okBg.setColor(ContextCompat.getColor(host, R.color.err));
        ok.setBackground(okBg);
        ok.setPadding(dp(16), dp(12), dp(16), dp(12));
        ok.setEnabled(false);
        ok.setAlpha(0.45f);
        box.addView(ok);

        TextView cancel = new TextView(host);
        cancel.setText("再想想");
        cancel.setTextSize(14);
        cancel.setGravity(Gravity.CENTER);
        cancel.setTextColor(Color.parseColor("#444444"));
        cancel.setPadding(dp(16), dp(12), dp(16), dp(4));
        box.addView(cancel);

        d.setContentView(box);
        d.setCanceledOnTouchOutside(false);
        final android.os.Handler handler = new android.os.Handler(android.os.Looper.getMainLooper());
        final int[] left = {6};
        final Runnable tick = new Runnable() {
            @Override public void run() {
                left[0]--;
                if (left[0] > 0) {
                    ok.setText("申请注销（" + left[0] + "s）");
                    handler.postDelayed(this, 1000);
                } else {
                    ok.setText("申请注销");
                    ok.setEnabled(true);
                    ok.setAlpha(1f);
                }
            }
        };
        handler.postDelayed(tick, 1000);
        d.setOnDismissListener(x -> handler.removeCallbacks(tick));
        ok.setOnClickListener(v -> {
            if (!ok.isEnabled()) return;
            d.dismiss();
            doRequestDelete();
        });
        cancel.setOnClickListener(v -> d.dismiss());

        android.view.Window w = d.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            w.setLayout(Math.min(dp(330), Math.round(host.getResources().getDisplayMetrics().widthPixels * 0.88f)),
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            w.setGravity(Gravity.CENTER);
        }
        Motion.enterDialog(d, host);
        d.show();
    }

    private void confirmCancelDelete() {
        com.shuochen.util.AppDialog.confirm(host, "取消注销",
                "取消后账号继续保留，冷静期作废。",
                "保留注销", "取消注销", false, this::doCancelDelete);
    }

    private void doRequestDelete() {
        ToastUtil.show(host, "正在提交注销申请…");
        new Thread(() -> {
            try {
                CloudSync.requestDelete(host);
                host.runOnUiThread(() -> {
                    ToastUtil.show(host, "已申请注销，7 天内可取消");
                    refreshAccountUi();
                });
            } catch (Throwable t) {
                host.runOnUiThread(() -> ToastUtil.show(host, "注销申请失败：" + brief(t)));
            }
        }, "cloud-delete").start();
    }

    private void doCancelDelete() {
        new Thread(() -> {
            try {
                CloudSync.cancelDelete(host);
                host.runOnUiThread(() -> {
                    ToastUtil.show(host, "已取消注销，账号继续保留");
                    refreshAccountUi();
                });
            } catch (Throwable t) {
                host.runOnUiThread(() -> ToastUtil.show(host, "取消失败：" + brief(t)));
            }
        }, "cloud-cancel-delete").start();
    }

    private static String brief(Throwable t) {
        String m = t.getMessage();
        if (m == null) m = t.getClass().getSimpleName();
        return m.length() > 160 ? m.substring(0, 160) : m;
    }

    private void openConfigModel() {
        try {
            Intent i = new Intent(host, ConfigActivity.class);
            i.putExtra("force", true);
            onNavigate.accept(i);
        } catch (Throwable ignored) {
        }
    }

    /** 手机自动化（无障碍）是否已开启：系统设置里登记了本应用的服务即视为开启 */
    private String phoneControlValue() {
        try {
            String enabled = android.provider.Settings.Secure.getString(
                    host.getContentResolver(), android.provider.Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
            boolean on = enabled != null && enabled.contains(host.getPackageName() + "/");
            return T.get(host, on ? "settings_phone_control_on" : "settings_phone_control_off");
        } catch (Exception e) {
            return T.get(host, "settings_phone_control_off");
        }
    }

    private void openAccessibilitySettings() {
        try {
            host.startActivity(new Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS));
            ToastUtil.show(host, T.get(host, "settings_phone_control_toast"));
        } catch (Exception e) {
            ToastUtil.show(host, T.get(host, "settings_phone_control_fail"));
        }
    }

    private String languageValue() {
        return LocaleUtil.label(host, LocaleUtil.get(host));
    }

    /** 语言选择：四个选项，点击立即切换并重建当前界面 */
    private void showLanguageDialog() {
        LinearLayout box = new LinearLayout(host);
        box.setOrientation(LinearLayout.VERTICAL);

        String[] tags = {LocaleUtil.ZH_CN, LocaleUtil.ZH_TW, LocaleUtil.EN, LocaleUtil.JA};
        final android.app.Dialog[] dlg = new android.app.Dialog[1];
        for (String tag : tags) {
            TextView row = new TextView(host);
            boolean on = LocaleUtil.get(host).equals(tag);
            row.setText((on ? "● " : "○ ") + LocaleUtil.label(host, tag));
            row.setTextSize(15);
            row.setTextColor(ContextCompat.getColor(host,
                    on ? R.color.primary : R.color.text_primary));
            row.setPadding(dp(12), dp(14), dp(12), dp(14));
            row.setBackgroundResource(R.drawable.menu_item_bg);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.bottomMargin = dp(4);
            box.addView(row, lp);
            row.setOnClickListener(v -> {
                if (dlg[0] != null) dlg[0].dismiss();
                if (!on) {
                    LocaleUtil.setLanguage(host, tag);
                    ToastUtil.show(host, "language_changed");
                }
            });
        }
        dlg[0] = com.shuochen.util.AppDialog.form(host, T.get(host, "language_title"),
                T.get(host, "language_desc"), box, T.get(host, "common_cancel"),
                T.get(host, "common_close"), false, d -> true);
    }

    private String themeValue() {
        String m = Config.getThemeMode(host);
        if ("light".equals(m)) return T.get(host, "theme_light");
        if ("dark".equals(m)) return T.get(host, "theme_dark");
        return T.get(host, "theme_follow");
    }

    private String petValue() {
        if (!PetStore.isEnabled(host)) return T.get(host, "pet_state_off");
        if (!com.shuochen.service.PetService.canOverlay(host)) return T.get(host, "pet_need_overlay");
        return T.get(host, "pet_state_on");
    }

    /** 桌面宠物：默认安装的 DeepSeek 小鲸鱼；开关 + 悬浮窗授权入口。 */
    private String petSkinValue() {
        return com.shuochen.util.PetStore.appearanceName(host);
    }

    /** 宠物形象：内置 5 种 + 自定义图片；选完立即重启悬浮窗生效。 */
    private void showPetSkinDialog() {
        LinearLayout list = new LinearLayout(host);
        list.setOrientation(LinearLayout.VERTICAL);
        String[][] options = {
                {"whale_blue", T.get(host, "pet_skin_blue")},
                {"whale_pink", T.get(host, "pet_skin_pink")},
                {"cat", T.get(host, "pet_skin_cat")},
                {"dog", T.get(host, "pet_skin_dog")},
                {"robot", T.get(host, "pet_skin_robot")},
                {"custom", T.get(host, "pet_skin_custom")}
        };
        final android.app.Dialog[] holder = new android.app.Dialog[1];
        for (String[] opt : options) {
            boolean selected = opt[0].equals(com.shuochen.util.PetStore.appearance(host));
            TextView row = new TextView(host);
            row.setText((selected ? "✓  " : "    ") + opt[1]);
            row.setTextSize(14);
            row.setTextColor(ContextCompat.getColor(host, selected ? R.color.primary : R.color.text_primary));
            row.setPadding(dp(14), dp(12), dp(14), dp(12));
            row.setBackgroundResource(R.drawable.menu_item_bg);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.bottomMargin = dp(4);
            row.setOnClickListener(v -> {
                if (holder[0] != null) holder[0].dismiss();
                if ("custom".equals(opt[0])) {
                    pickPetImage();
                } else {
                    applyPetSkin(opt[0]);
                }
            });
            list.addView(row, lp);
        }
        holder[0] = com.shuochen.util.AppDialog.form(host,
                T.get(host, "settings_pet_skin"), T.get(host, "pet_skin_hint"),
                list, T.get(host, "common_cancel"), null,
                T.get(host, "common_close"), false, d -> true);
    }

    private void applyPetSkin(String skin) {
        com.shuochen.util.PetStore.setAppearance(host, skin);
        com.shuochen.service.PetService.stop(host);
        com.shuochen.service.PetService.start(host);
        ToastUtil.show(host, "pet_skin_updated");
        host.recreate();
    }

    private void pickPetImage() {
        Intent intent = new Intent(Intent.ACTION_GET_CONTENT);
        intent.setType("image/*");
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try {
            host.startActivityForResult(Intent.createChooser(intent, T.get(host, "pet_skin_pick")), 1007);
        } catch (Exception e) {
            ToastUtil.show(host, "pet_skin_fail");
        }
    }

    /** 自定义宠物图：复制到应用私有目录，避免重启后原图 URI 失效。 */
    public void onPetImagePicked(android.net.Uri uri) {
        try (java.io.InputStream in = host.getContentResolver().openInputStream(uri);
             java.io.OutputStream out = new java.io.FileOutputStream(
                     new java.io.File(host.getFilesDir(), "pet_custom.img"))) {
            if (in == null) throw new Exception("empty");
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            out.flush();
            com.shuochen.util.PetStore.setCustomImage(host,
                    new java.io.File(host.getFilesDir(), "pet_custom.img").getAbsolutePath());
            com.shuochen.util.PetStore.setAppearance(host, "custom");
            com.shuochen.service.PetService.stop(host);
            com.shuochen.service.PetService.start(host);
            ToastUtil.show(host, "pet_skin_updated");
            host.recreate();
        } catch (Throwable t) {
            ToastUtil.show(host, "pet_skin_fail");
        }
    }

    private void showPetDialog() {
        if (!PetStore.isEnabled(host)) {
            com.shuochen.util.AppDialog.confirm(host, T.get(host, "settings_pet"),
                    T.get(host, "pet_open_body"), T.get(host, "common_cancel"), null,
                    T.get(host, "pet_open"), false, () -> {
                        PetStore.setEnabled(host, true);
                        if (com.shuochen.service.PetService.canOverlay(host)) {
                            com.shuochen.service.PetService.start(host);
                            ToastUtil.show(host, "pet_enabled");
                        } else {
                            openOverlaySettings();
                        }
                    });
            return;
        }
        if (!com.shuochen.service.PetService.canOverlay(host)) {
            com.shuochen.util.AppDialog.confirm(host, T.get(host, "settings_pet"),
                    T.get(host, "pet_overlay_body"), T.get(host, "common_cancel"), null,
                    T.get(host, "pet_overlay_go"), false, this::openOverlaySettings);
            return;
        }
        com.shuochen.util.AppDialog.confirm(host, T.get(host, "settings_pet"),
                PetStore.statusText(host) + "\n\n" + T.get(host, "pet_open_body"),
                T.get(host, "pet_close"), () -> {
                    PetStore.setEnabled(host, false);
                    com.shuochen.service.PetService.stop(host);
                    ToastUtil.show(host, "pet_disabled");
                    host.recreate();
                },
                T.get(host, "common_close"), false, null);
    }

    private void openOverlaySettings() {
        try {
            Intent i = new Intent(android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    android.net.Uri.parse("package:" + host.getPackageName()));
            host.startActivity(i);
        } catch (Throwable t) {
            ToastUtil.show(host, "pet_overlay_fail");
        }
    }

    private String githubValue() {
        return GitHubAuth.isAuthorized(host)
                ? T.fmt(host, "settings_github_on", GitHubAuth.login(host))
                : T.get(host, "settings_github_off");
    }

    /** GitHub 账号授权：输入 PAT，校验 /user 通过后保存在本机；AI 的 github_api 工具随即可用。 */
    private void showGitHubAuth() {
        if (GitHubAuth.isAuthorized(host)) {
            com.shuochen.util.AppDialog.confirm(host,
                    T.get(host, "settings_github_auth"),
                    T.fmt(host, "settings_github_logged_in", GitHubAuth.login(host)),
                    T.get(host, "settings_github_logout"), () -> {
                        GitHubAuth.clear(host);
                        ToastUtil.show(host, "settings_github_logged_out");
                        host.recreate();
                    },
                    T.get(host, "common_close"), false, null);
            return;
        }
        LinearLayout box = new LinearLayout(host);
        box.setOrientation(LinearLayout.VERTICAL);
        TextView tip = new TextView(host);
        tip.setText(T.get(host, "settings_github_tip"));
        tip.setTextColor(ContextCompat.getColor(host, R.color.text_secondary));
        tip.setTextSize(12);
        tip.setLineSpacing(dp(2), 1f);
        box.addView(tip);
        EditText token = new EditText(host);
        token.setHint("ghp_... 或 github_pat_...");
        token.setSingleLine(true);
        token.setTextSize(13);
        token.setTextColor(ContextCompat.getColor(host, R.color.text_primary));
        token.setHintTextColor(ContextCompat.getColor(host, R.color.text_secondary));
        token.setBackground(ContextCompat.getDrawable(host, R.drawable.input_bg));
        token.setPadding(dp(12), dp(10), dp(12), dp(10));
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tlp.topMargin = dp(8);
        box.addView(token, tlp);
        com.shuochen.util.AppDialog.form(host, T.get(host, "settings_github_auth"),
                null, box, T.get(host, "common_cancel"), T.get(host, "settings_github_login"), false, d -> {
                    String t = token.getText().toString().trim();
                    if (t.isEmpty()) {
                        ToastUtil.showText(host, "", "请先粘贴 GitHub Token");
                        return false;
                    }
                    ToastUtil.show(host, "settings_github_checking");
                    new Thread(() -> {
                        try {
                            com.google.gson.JsonObject user = GitHubAuth.verify(t);
                            GitHubAuth.save(host, t, user);
                            host.runOnUiThread(() -> {
                                ToastUtil.showFmt(host, "settings_github_ok", GitHubAuth.login(host));
                                host.recreate();
                            });
                        } catch (Throwable e) {
                            host.runOnUiThread(() -> ToastUtil.showText(host, "",
                                    "授权失败：" + (e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage())));
                        }
                    }, "github-auth").start();
                    return true;
                });
    }

    private String amapValue() {
        String k = com.shuochen.util.Config.getAmapKey(host);
        return k.isEmpty() ? T.get(host, "settings_amap_none") : (k.length() > 6 ? k.substring(0, 4) + "****" + k.substring(k.length() - 2) : "已设置");
    }

    /** 高德 Web 服务 Key：国内 POI（找美食/地点）优先走高德，OSM 继续兜底。 */
    private void showAmapKeyDialog() {
        LinearLayout box = new LinearLayout(host);
        box.setOrientation(LinearLayout.VERTICAL);
        TextView tip = new TextView(host);
        tip.setText(T.get(host, "settings_amap_tip"));
        tip.setTextColor(ContextCompat.getColor(host, R.color.text_secondary));
        tip.setTextSize(12);
        tip.setLineSpacing(dp(2), 1f);
        box.addView(tip);
        EditText key = new EditText(host);
        key.setHint("高德开放平台 Web 服务 Key");
        key.setSingleLine(true);
        key.setTextSize(13);
        key.setText(com.shuochen.util.Config.getAmapKey(host));
        key.setTextColor(ContextCompat.getColor(host, R.color.text_primary));
        key.setHintTextColor(ContextCompat.getColor(host, R.color.text_secondary));
        key.setBackground(ContextCompat.getDrawable(host, R.drawable.input_bg));
        key.setPadding(dp(12), dp(10), dp(12), dp(10));
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tlp.topMargin = dp(8);
        box.addView(key, tlp);
        com.shuochen.util.AppDialog.form(host, T.get(host, "settings_amap_key"),
                null, box, T.get(host, "common_cancel"), T.get(host, "common_save"), false, d -> {
                    com.shuochen.util.Config.setAmapKey(host, key.getText().toString().trim());
                    ToastUtil.show(host, "settings_amap_saved");
                    host.recreate();
                    return true;
                });
    }

    private String cityValue() {
        String v = com.shuochen.util.Config.getDefaultCity(host);
        return v.isEmpty() ? T.get(host, "settings_default_city_none") : v;
    }

    /** 默认城市：手机定位失败、IP 定位漂到别的市时，按这个城市中心找附近美食。 */
    private void showDefaultCityDialog() {
        LinearLayout box = new LinearLayout(host);
        box.setOrientation(LinearLayout.VERTICAL);
        TextView tip = new TextView(host);
        tip.setText(T.get(host, "settings_default_city_tip"));
        tip.setTextColor(ContextCompat.getColor(host, R.color.text_secondary));
        tip.setTextSize(12);
        tip.setLineSpacing(dp(2), 1f);
        box.addView(tip);
        EditText city = new EditText(host);
        city.setHint("例如：梅州市梅江区");
        city.setSingleLine(true);
        city.setTextSize(13);
        city.setText(com.shuochen.util.Config.getDefaultCity(host));
        city.setTextColor(ContextCompat.getColor(host, R.color.text_primary));
        city.setHintTextColor(ContextCompat.getColor(host, R.color.text_secondary));
        city.setBackground(ContextCompat.getDrawable(host, R.drawable.input_bg));
        city.setPadding(dp(12), dp(10), dp(12), dp(10));
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tlp.topMargin = dp(8);
        box.addView(city, tlp);
        com.shuochen.util.AppDialog.form(host, T.get(host, "settings_default_city"),
                null, box, T.get(host, "common_cancel"), T.get(host, "common_save"), false, d -> {
                    com.shuochen.util.Config.setDefaultCity(host, city.getText().toString().trim());
                    ToastUtil.show(host, "settings_default_city_saved");
                    host.recreate();
                    return true;
                });
    }

    private String voiceValue() {
        if (!Config.isVoiceEnabled(host)) return T.get(host, "settings_voice_off");
        if ("model".equals(Config.getVoiceMode(host))) return T.get(host, "settings_voice_model");
        return T.get(host, "settings_voice_system");
    }

    private String qqbotValue() {
        if (!QqBotStore.isEnabled(host)) return T.get(host, "settings_qqbot_off");
        String st = QqBot.state();
        if (QqBot.ST_ONLINE.equals(st)) return T.get(host, "settings_qqbot_on");
        if (QqBot.ST_ERROR.equals(st)) return T.get(host, "settings_qqbot_err");
        return T.get(host, "settings_qqbot_ing");
    }

    /** 自绘纯白圆角卡片：替代 MaterialCardView，避免其在当前主题下发灰/阴影难看 */
    private LinearLayout makeCard() {
        LinearLayout card = new LinearLayout(host);
        card.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(18));
        bg.setColor(ContextCompat.getColor(host, R.color.settings_card));
        card.setBackground(bg);
        return card;
    }

    private TextView card(LinearLayout body, String iconName, String title, String value) {
        LinearLayout c = makeCard();
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        clp.bottomMargin = dp(10);
        body.addView(c, clp);
        LinearLayout row = new LinearLayout(host);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(16), dp(14), dp(16), dp(14));
        c.addView(row, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        ImageView icon = new ImageView(host);
        RemoteAssets.get().into(icon, iconName);
        row.addView(icon, new LinearLayout.LayoutParams(dp(36), dp(36)));
        TextView tv = new TextView(host);
        tv.setText(title);
        tv.setTextColor(ContextCompat.getColor(host, R.color.text_primary));
        tv.setTextSize(15);
        tv.setPadding(dp(12), 0, 0, 0);
        row.addView(tv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView val = new TextView(host);
        val.setText(value);
        val.setTextColor(ContextCompat.getColor(host, R.color.text_secondary));
        val.setTextSize(14);
        row.addView(val);
        return val;
    }

    private void clickableCard(LinearLayout body, String iconName, String title, String value, Runnable onClick) {
        card(body, iconName, title, value);
        int n = body.getChildCount();
        if (n > 0) {
            View c = body.getChildAt(n - 1);
            c.setClickable(true);
            c.setOnClickListener(v -> onClick.run());
        }
    }

    private void openQqGroup() {
        try {
            Intent i = new Intent(Intent.ACTION_VIEW, android.net.Uri.parse(
                    "http://qm.qq.com/cgi-bin/qm/qr?_wv=1027&k=ruv46De5daebjG3LfNOnZWfphRcbM_eO"
                    + "&authKey=dRU%2FaGAKzZn3OsgGW0fCX8jlWPd4GR1PWc9IFDOdflaNbeoLyeNKfUhNTxqcVCQA"
                    + "&noverify=0&group_code=1078799843"));
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            host.startActivity(i);
        } catch (Exception e) {
            ToastUtil.show(host, "about_open_fail");
        }
    }

    private void checkUpdate(boolean silentIfLatest) {
        // 正式检查更新：请求官方接口，对比版本后弹更新对话框
        com.shuochen.util.UpdateChecker.check(host, silentIfLatest);
    }

    private String currentVersion() {
        try {
            return host.getPackageManager().getPackageInfo(host.getPackageName(), 0).versionName;
        } catch (Exception e) {
            return "";
        }
    }

    private static String modelIconName(String model, boolean configured) {
        if (!configured || model == null) return "ic_model_default";
        String m = model.toLowerCase();
        if (containsAny(m, "codex")) return "provider_openai_codex";
        if (containsAny(m, "openrouter")) return "provider_openrouter";
        if (containsAny(m, "azure")) return "provider_azure_openai_responses";
        if (containsAny(m, "bedrock", "amazon")) return "provider_amazon_bedrock";
        if (containsAny(m, "workers")) return "provider_cloudflare_workers_ai";
        if (containsAny(m, "cloudflare")) return "provider_cloudflare_ai_gateway";
        if (containsAny(m, "vercel")) return "provider_vercel_ai_gateway";
        if (containsAny(m, "together")) return "provider_together";
        if (containsAny(m, "fireworks")) return "provider_fireworks";
        if (containsAny(m, "cerebras")) return "provider_cerebras";
        if (containsAny(m, "groq")) return "provider_groq";
        if (containsAny(m, "nvidia")) return "provider_nvidia";
        if (containsAny(m, "opencode")) return "provider_opencode";
        if (containsAny(m, "copilot", "github")) return "provider_github_copilot";
        if (containsAny(m, "openai", "gpt", "chatgpt")) return "provider_openai";
        if (containsAny(m, "anthropic", "claude")) return "provider_anthropic";
        if (containsAny(m, "google", "gemini")) return "provider_google";
        if (containsAny(m, "xai", "grok")) return "provider_xai";
        if (containsAny(m, "mistral")) return "provider_mistral";
        if (containsAny(m, "minimax")) return "provider_minimax";
        if (containsAny(m, "xiaomi", "小米")) return "provider_xiaomi";
        if (containsAny(m, "antling", "ant_ling", "ant-ling", "蚂蚁")) return "provider_ant_ling";
        if (containsAny(m, "moonshotai")) return "provider_moonshotai";
        if (containsAny(m, "qwen", "千问", "tongyi", "通义")) return "ic_model_qwen";
        if (containsAny(m, "zhipu", "glm", "智谱")) return "ic_model_zhipu";
        if (containsAny(m, "deepseek")) return "ic_model_deepseek";
        if (containsAny(m, "doubao", "豆包")) return "ic_model_doubao";
        if (containsAny(m, "kimi", "moonshot", "月之")) return "ic_model_kimi";
        if (containsAny(m, "ernie", "baidu", "wenxin", "文心", "一言")) return "ic_model_wenxin";
        if (containsAny(m, "tavily")) return "tavily_mark";
        return "ic_model_default";
    }

    private static boolean containsAny(String lower, String... keys) {
        for (String k : keys) if (lower.contains(k)) return true;
        return false;
    }

    // ==================== 头像 ====================

    private void showAvatarChooser(View anchor) {
        LinearLayout content = new LinearLayout(host);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setBackground(ContextCompat.getDrawable(host, R.drawable.menu_bg));
        content.setPadding(dp(6), dp(6), dp(6), dp(6));

        final PopupWindow pw = new PopupWindow(content, dp(200), ViewGroup.LayoutParams.WRAP_CONTENT, true);
        pw.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        pw.setFocusable(true);
        pw.setAnimationStyle(R.style.PopupAnim);

        int tint = ContextCompat.getColor(host, R.color.nav_icon_tint);
        content.addView(makeMenuItem(T.get(host, "avatar_local"), R.drawable.ic_avatar_local, tint,
                () -> { pw.dismiss(); pickAvatarLocal(); }));
        content.addView(makeMenuItem(T.get(host, "avatar_default"), R.drawable.ic_avatar_default, tint,
                () -> { pw.dismiss(); resetAvatar(); }));
        content.addView(makeMenuItem(T.get(host, "avatar_input_url"), R.drawable.ic_avatar_url, tint,
                () -> { pw.dismiss(); inputAvatarUrl(); }));

        pw.showAsDropDown(anchor, 0, 0);
    }

    /** 菜单项：图标 + 文字，图标按传入主题色染色（浅色黑 / 深色白） */
    private LinearLayout makeMenuItem(String text, int iconRes, int textColor, Runnable onClick) {
        LinearLayout row = new LinearLayout(host);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBackground(ContextCompat.getDrawable(host, R.drawable.menu_item_bg));
        row.setPadding(dp(11), dp(8), dp(14), dp(8));
        row.setMinimumHeight(dp(36));

        ImageView icon = new ImageView(host);
        icon.setImageResource(iconRes);
        icon.setColorFilter(textColor);
        row.addView(icon, new LinearLayout.LayoutParams(dp(16), dp(16)));

        TextView tv = new TextView(host);
        tv.setText(text);
        tv.setTextColor(textColor);
        tv.setTextSize(14);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tlp.leftMargin = dp(12);
        row.addView(tv, tlp);

        row.setOnClickListener(v -> onClick.run());
        return row;
    }

    private void applyUserAvatar(ImageView iv) {
        if (iv == null) return;
        String src = Config.getAvatar(host);
        if (src == null || src.isEmpty()) {
            Avatar.circleUser(iv);
        } else if (src.startsWith("file:")) {
            Bitmap bmp = BitmapFactory.decodeFile(src.substring(5));
            if (bmp != null) setCircleBitmap(iv, bmp);
            else Avatar.circleUser(iv);
        } else if (src.startsWith("http")) {
            loadAvatarFromUrl(iv, src);
        } else {
            Avatar.circleUser(iv);
        }
    }

    private void setCircleBitmap(ImageView iv, Bitmap bmp) {
        try {
            RoundedBitmapDrawable d = RoundedBitmapDrawableFactory.create(host.getResources(), bmp);
            d.setCircular(true);
            d.setAntiAlias(true);
            iv.setImageDrawable(d);
        } catch (Exception ignored) {}
    }

    private void loadAvatarFromUrl(final ImageView iv, final String url) {
        new Thread(() -> {
            try {
                okhttp3.Request req = new okhttp3.Request.Builder().url(url).build();
                try (okhttp3.Response resp = Api.CLIENT.newCall(req).execute()) {
                    byte[] bytes = resp.body() != null ? resp.body().bytes() : null;
                    if (bytes != null && bytes.length > 0) {
                        final Bitmap bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.length);
                        if (bmp != null) {
                            host.runOnUiThread(() -> setCircleBitmap(iv, bmp));
                            return;
                        }
                    }
                }
            } catch (Exception ignored) {}
            host.runOnUiThread(() -> Avatar.circleUser(iv));
        }).start();
    }

    private void pickAvatarLocal() {
        Intent intent = new Intent(Intent.ACTION_GET_CONTENT);
        intent.setType("image/*");
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        try {
            host.startActivityForResult(Intent.createChooser(intent, T.get(host, "avatar_pick_title")), avatarReqCode);
        } catch (Exception e) {
            ToastUtil.show(host, "album_open_fail");
        }
    }

    private void saveAvatarFromUri(android.net.Uri uri) {
        ToastUtil.show(host, "正在处理头像…");
        new Thread(() -> {
            try {
                // 先只读尺寸，避免用户选 50MP 原图直接 OOM；最长边压到 512px 再存。
                android.graphics.BitmapFactory.Options bounds = new android.graphics.BitmapFactory.Options();
                bounds.inJustDecodeBounds = true;
                java.io.InputStream probe = host.getContentResolver().openInputStream(uri);
                if (probe == null) {
                    host.runOnUiThread(() -> ToastUtil.show(host, "avatar_read_fail"));
                    return;
                }
                android.graphics.BitmapFactory.decodeStream(probe, null, bounds);
                probe.close();

                int sample = 1;
                int max = Math.max(bounds.outWidth, bounds.outHeight);
                while (max / (sample * 2) >= 512) sample *= 2;

                android.graphics.BitmapFactory.Options opts = new android.graphics.BitmapFactory.Options();
                opts.inSampleSize = sample;
                opts.inPreferredConfig = android.graphics.Bitmap.Config.ARGB_8888;
                java.io.InputStream is = host.getContentResolver().openInputStream(uri);
                if (is == null) {
                    host.runOnUiThread(() -> ToastUtil.show(host, "avatar_read_fail"));
                    return;
                }
                android.graphics.Bitmap bmp = android.graphics.BitmapFactory.decodeStream(is, null, opts);
                is.close();
                if (bmp == null) {
                    host.runOnUiThread(() -> ToastUtil.showText(host, "", "图片格式不支持，换一张 JPG/PNG"));
                    return;
                }

                int w = bmp.getWidth(), h = bmp.getHeight();
                if (w > 512 || h > 512) {
                    float scale = 512f / Math.max(w, h);
                    android.graphics.Bitmap scaled = android.graphics.Bitmap.createScaledBitmap(
                            bmp, Math.max(1, Math.round(w * scale)), Math.max(1, Math.round(h * scale)), true);
                    if (scaled != bmp) bmp.recycle();
                    bmp = scaled;
                }
                java.io.File f = new java.io.File(host.getFilesDir(), "avatar.jpg");
                try (java.io.FileOutputStream fos = new java.io.FileOutputStream(f)) {
                    bmp.compress(android.graphics.Bitmap.CompressFormat.JPEG, 88, fos);
                }
                bmp.recycle();
                Config.setAvatar(host, "file:" + f.getAbsolutePath());
                com.shuochen.util.CloudSync.requestSync(host.getApplicationContext());
                host.runOnUiThread(() -> {
                    if (settingsAvatar != null) applyUserAvatar(settingsAvatar);
                    ToastUtil.show(host, "avatar_updated");
                });
            } catch (Throwable e) {
                AppLog.e("Avatar", "设置头像失败", e);
                host.runOnUiThread(() -> ToastUtil.show(host, "avatar_set_fail"));
            }
        }, "avatar-save").start();
    }

    private byte[] readAllBytes(java.io.InputStream is) throws java.io.IOException {
        java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = is.read(buf)) != -1) bos.write(buf, 0, n);
        return bos.toByteArray();
    }

    private void inputAvatarUrl() {
        showInputDialog(T.get(host, "avatar_url_title"), T.get(host, "avatar_url_hint"), "",
                T.get(host, "common_ok"), (url, extra) -> {
                    url = url.trim();
                    if (!url.startsWith("http://") && !url.startsWith("https://")) {
                        ToastUtil.show(host, "avatar_url_bad");
                        return;
                    }
                    Config.setAvatar(host, url);
                    if (settingsAvatar != null) applyUserAvatar(settingsAvatar);
                    com.shuochen.util.CloudSync.requestSync(host.getApplicationContext());
                    ToastUtil.show(host, "avatar_updated");
                });
    }

    private void resetAvatar() {
        Config.setAvatar(host, "");
        if (settingsAvatar != null) applyUserAvatar(settingsAvatar);
        com.shuochen.util.CloudSync.requestSync(host.getApplicationContext());
        ToastUtil.show(host, "avatar_reset_done");
    }

    private void showRenameDialog(TextView target) {
        final EditText et = styledInput();
        et.setSingleLine(true);
        et.setText(CloudSync.name(host));
        et.setSelection(et.getText().length());
        et.setHint("deepseek废物_第N个用户");
        com.shuochen.util.AppDialog.form(host, "修改账号名称",
                "名称会显示在设置里，AI 也会这样称呼你。保存后立即同步到云端。",
                et, "取消", "保存", false, dlg -> {
                    String n = et.getText().toString().trim();
                    if (n.isEmpty()) {
                        ToastUtil.show(host, "名称不能为空");
                        return false;
                    }
                    ToastUtil.show(host, "正在保存名称…");
                    new Thread(() -> {
                        try {
                            CloudSync.rename(host, n);
                            host.runOnUiThread(() -> {
                                if (target != null) target.setText(n);
                                ToastUtil.show(host, "名称已保存并同步");
                            });
                        } catch (Throwable t) {
                            host.runOnUiThread(() -> ToastUtil.show(host, "保存失败：" + brief(t)));
                        }
                    }, "rename-account").start();
                    return true;
                });
    }

    private void showInputDialog(String title, String inputHint, String contentHint, String okText,
                                 BiConsumer<String, String> onDone) {
        LinearLayout content = new LinearLayout(host);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setBackground(ContextCompat.getDrawable(host, R.drawable.menu_bg));
        content.setPadding(dp(20), dp(16), dp(20), dp(12));
        TextView head = new TextView(host);
        head.setText(title);
        head.setTextColor(ContextCompat.getColor(host, R.color.text_primary));
        head.setTextSize(16);
        head.setTypeface(null, Typeface.BOLD);
        content.addView(head);
        final EditText etPath = new EditText(host);
        etPath.setHint(inputHint);
        etPath.setTextColor(ContextCompat.getColor(host, R.color.text_primary));
        etPath.setHintTextColor(ContextCompat.getColor(host, R.color.text_secondary));
        etPath.setTextSize(14);
        etPath.setSingleLine(true);
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        plp.topMargin = dp(12);
        content.addView(etPath, plp);
        final EditText etContent;
        if (contentHint != null && !contentHint.isEmpty()) {
            etContent = new EditText(host);
            etContent.setHint(contentHint);
            etContent.setTextColor(ContextCompat.getColor(host, R.color.text_primary));
            etContent.setHintTextColor(ContextCompat.getColor(host, R.color.text_secondary));
            etContent.setTextSize(14);
            etContent.setMinLines(3);
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            clp.topMargin = dp(10);
            content.addView(etContent, clp);
        } else {
            etContent = null;
        }
        LinearLayout btns = new LinearLayout(host);
        btns.setOrientation(LinearLayout.HORIZONTAL);
        btns.setGravity(Gravity.END);
        TextView cancel = new TextView(host);
        cancel.setText(T.get(host, "common_cancel"));
        cancel.setTextColor(ContextCompat.getColor(host, R.color.text_secondary));
        cancel.setTextSize(14);
        cancel.setPadding(dp(12), dp(10), dp(12), dp(10));
        btns.addView(cancel);
        TextView ok = new TextView(host);
        ok.setText(okText == null || okText.isEmpty() ? T.get(host, "common_ok") : okText);
        ok.setTextColor(ContextCompat.getColor(host, R.color.primary));
        ok.setTextSize(14);
        ok.setTypeface(null, Typeface.BOLD);
        ok.setPadding(dp(16), dp(10), dp(4), dp(10));
        btns.addView(ok);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        blp.topMargin = dp(6);
        content.addView(btns, blp);
        android.app.Dialog d = centeredDialog(content);
        Motion.pressable(cancel);
        cancel.setOnClickListener(v -> d.dismiss());
        ok.setOnClickListener(v -> {
            String value = etPath.getText().toString().trim();
            if (value.isEmpty()) { ToastUtil.show(host, "common_input_empty"); return; }
            d.dismiss();
            onDone.accept(value, etContent == null ? "" : etContent.getText().toString());
        });
        d.show();
    }

    private android.app.Dialog centeredDialog(View content) {
        android.app.Dialog d = new android.app.Dialog(host);
        d.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE);
        d.setContentView(content);
        android.view.Window w = d.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            w.setLayout((int) Math.min(host.getResources().getDimensionPixelSize(R.dimen.dialog_max_width),
                            host.getResources().getDisplayMetrics().widthPixels - dp(32)),
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            w.setGravity(Gravity.CENTER);
        }
        Motion.enterDialog(d, host);
        return d;
    }
    // ==================== 本地 GGUF 模型 ====================

    private String localModelValue() {
        if (!com.shuochen.util.Config.isLocalModelEnabled(host)) return T.get(host, "local_state_off");
        String p = com.shuochen.util.Config.getLocalModelPath(host);
        if (p == null || p.isEmpty()) return T.get(host, "local_state_none");
        if (com.shuochen.local.LocalGguf.isLoaded()) return T.get(host, "local_state_loaded");
        if (com.shuochen.local.LocalGguf.isLoading()) return T.get(host, "local_state_loading");
        return T.get(host, "local_state_on");
    }

    private String imageValue() {
        if (com.shuochen.util.Config.isImageBlocked(host)) return "已关闭";
        if (!com.shuochen.util.Config.isImageConfigured(host)) return "免密钥 Flux";
        return com.shuochen.util.Config.getImageDisplayName(host);
    }

    private void showLocalModelDialog() {
        final LinearLayout box = new LinearLayout(host);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), dp(10), dp(20), dp(4));

        TextView status = new TextView(host);
        status.setText(T.get(host, "local_status_prefix") + com.shuochen.local.LocalGguf.getStatus());
        status.setTextColor(ContextCompat.getColor(host, R.color.text_secondary));
        status.setTextSize(12);
        box.addView(status);

        final TextView pathTv = new TextView(host);
        String cur = com.shuochen.util.Config.getLocalModelPath(host);
        pathTv.setText(cur.isEmpty() ? T.get(host, "local_no_file") : cur);
        pathTv.setTextColor(ContextCompat.getColor(host, R.color.text_primary));
        pathTv.setTextSize(13);
        pathTv.setPadding(0, dp(10), 0, dp(4));
        box.addView(pathTv);

        TextView pick = new TextView(host);
        pick.setText(T.get(host, "local_pick"));
        pick.setTextColor(ContextCompat.getColor(host, R.color.primary));
        pick.setTextSize(14);
        pick.setTypeface(null, Typeface.BOLD);
        pick.setPadding(0, dp(8), 0, dp(8));
        box.addView(pick);

        final EditText ctxEt = new EditText(host);
        ctxEt.setHint(T.get(host, "local_ctx_hint"));
        ctxEt.setText(String.valueOf(com.shuochen.util.Config.getLocalCtx(host)));
        ctxEt.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        ctxEt.setTextSize(14);
        box.addView(ctxEt);

        final EditText thrEt = new EditText(host);
        thrEt.setHint(T.get(host, "local_threads_hint"));
        thrEt.setText(String.valueOf(com.shuochen.util.Config.getLocalThreads(host)));
        thrEt.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        thrEt.setTextSize(14);
        box.addView(thrEt);

        final CheckBox enable = new CheckBox(host);
        enable.setText(T.get(host, "local_enable"));
        enable.setTextSize(13);
        enable.setChecked(com.shuochen.util.Config.isLocalModelEnabled(host));
        box.addView(enable);
        ggufEnableView = enable;

        ggufPathView = pathTv;
        pick.setOnClickListener(v -> {
            // 用系统文件选择器（SAF）选择 .gguf：华为/小米等文件管理器都能直接选 Download、
            // 外置 SD 卡、网盘挂载目录，不再弹旧式灰色 AlertDialog 列表。
            Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            i.addCategory(Intent.CATEGORY_OPENABLE);
            i.setType("*/*");
            i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, false);
            try {
                host.startActivityForResult(i, 1006);
            } catch (Throwable t) {
                ToastUtil.show(host, "picker_fail");
            }
        });

        ScrollView localScroll = new ScrollView(host);
        localScroll.setVerticalScrollBarEnabled(false);
        localScroll.addView(box);
        localScroll.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                (int) (host.getResources().getDisplayMetrics().heightPixels * 0.55f)));
        com.shuochen.util.AppDialog.form(host, T.get(host, "local_dialog_title"), null, localScroll,
                T.get(host, "common_cancel"), T.get(host, "local_save_load"), false, d -> {
                    String p = pathTv.getText().toString().trim();
                    if (p.startsWith(T.get(host, "local_no_file"))) p = "";
                    if (enable.isChecked() && (p.isEmpty() || !new java.io.File(p).isFile())) {
                        ToastUtil.show(host, "local_pick_invalid");
                        return false;
                    }
                    com.shuochen.util.Config.setLocalModelPath(host, p);
                    try {
                        com.shuochen.util.Config.setLocalCtx(host, Integer.parseInt(ctxEt.getText().toString().trim()));
                    } catch (Throwable ignored) {}
                    try {
                        com.shuochen.util.Config.setLocalThreads(host, Integer.parseInt(thrEt.getText().toString().trim()));
                    } catch (Throwable ignored) {}
                    com.shuochen.util.Config.setLocalModelEnabled(host, enable.isChecked());
                    if (enable.isChecked()) {
                        com.shuochen.local.LocalGguf.loadAsync(host.getApplicationContext(), p,
                                com.shuochen.util.Config.getLocalCtx(host),
                                com.shuochen.util.Config.getLocalThreads(host),
                                (ok, msg) -> {
                                    ToastUtil.show(host, msg);
                                    AppLog.i("Settings", msg);
                                });
                    } else {
                        com.shuochen.local.LocalGguf.unload();
                    }
                    ToastUtil.show(host, "local_saved");
                    return true;
                });
    }

    /** 系统文件选择器回调：把选中的 .gguf 复制到应用私有 models 目录（Android 10 也能稳定读取） */
    public void onGgufPicked(android.net.Uri uri) {
        if (uri == null) return;
        final String display = queryDisplayName(uri);
        final String lower = display.toLowerCase(java.util.Locale.ROOT);
        if (!lower.endsWith(".gguf")) {
            ToastUtil.show(host, "local_bad_ext");
            return;
        }
        String safe = display.replaceAll("[^0-9A-Za-z._\\-\u4e00-\u9fa5]", "_");
        if (safe.isEmpty()) safe = "model.gguf";
        final String safeName = safe;
        java.io.File dir0 = host.getExternalFilesDir("models");
        if (dir0 == null) dir0 = new java.io.File(host.getFilesDir(), "models");
        final java.io.File dir = dir0;
        if (!dir.exists() && !dir.mkdirs()) {
            ToastUtil.show(host, "local_mkdir_fail");
            return;
        }
        final java.io.File dst = new java.io.File(dir, safeName);
        final java.io.File tmp = new java.io.File(dir, safeName + ".part");

        long size = queryFileSize(uri);
        if (size > 0 && dir.getUsableSpace() > 0 && dir.getUsableSpace() < size + (8L << 20)) {
            ToastUtil.show(host, "local_no_space");
            return;
        }

        // 现代化复制进度卡：圆角卡片 + 细进度条，不用系统旧式进度圈
        final TextView msg = new TextView(host);
        msg.setText(T.get(host, "local_copying"));
        msg.setTextSize(14);
        msg.setTextColor(ContextCompat.getColor(host, R.color.text_primary));
        final android.widget.ProgressBar bar = new android.widget.ProgressBar(host, null,
                android.R.attr.progressBarStyleHorizontal);
        bar.setMax(100);
        bar.setProgress(0);
        LinearLayout box = new LinearLayout(host);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), dp(8), dp(20), dp(18));
        box.addView(msg);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(4));
        blp.topMargin = dp(12);
        box.addView(bar, blp);
        final android.app.Dialog progress = centeredDialog(box);
        progress.setCancelable(false);
        progress.show();

        final String finalName = display;
        new Thread(() -> {
            java.io.InputStream in = null;
            java.io.OutputStream out = null;
            try {
                in = host.getContentResolver().openInputStream(uri);
                if (in == null) throw new java.io.IOException(T.get(host, "local_read_fail"));
                out = new java.io.FileOutputStream(tmp, false);
                byte[] buf = new byte[256 * 1024];
                long done = 0;
                int n;
                int lastPercent = -1;
                while ((n = in.read(buf)) != -1) {
                    out.write(buf, 0, n);
                    done += n;
                    if (size > 0) {
                        final int pct = (int) Math.min(100, done * 100 / size);
                        if (pct != lastPercent) {
                            lastPercent = pct;
                            host.runOnUiThread(() -> bar.setProgress(pct));
                        }
                    }
                }
                out.flush();
                out.close();
                out = null;
                in.close();
                in = null;
                java.io.File backup = new java.io.File(dir, safeName + ".bak");
                if (dst.exists()) {
                    if (backup.exists()) backup.delete();
                    if (!dst.renameTo(backup)) throw new java.io.IOException(T.get(host, "local_replace_fail"));
                }
                if (!tmp.renameTo(dst)) {
                    if (backup.exists()) backup.renameTo(dst);
                    throw new java.io.IOException(T.get(host, "local_write_fail"));
                }
                if (backup.exists()) backup.delete();
                host.runOnUiThread(() -> {
                    progress.dismiss();
                    com.shuochen.util.Config.setLocalModelPath(host, dst.getAbsolutePath());
                    // 选中文件后立即启用并加载，不用再勾选“启用本地模型”再点一次保存
                    com.shuochen.util.Config.setLocalModelEnabled(host, true);
                    if (ggufEnableView != null) ggufEnableView.setChecked(true);
                    if (ggufPathView != null) ggufPathView.setText(dst.getAbsolutePath());
                    com.shuochen.local.LocalGguf.loadAsync(host.getApplicationContext(),
                            dst.getAbsolutePath(),
                            com.shuochen.util.Config.getLocalCtx(host),
                            com.shuochen.util.Config.getLocalThreads(host),
                            (ok, loadMsg) -> {
                                ToastUtil.showText(host, "", loadMsg);
                                AppLog.i("Settings", "GGUF auto load: " + loadMsg);
                            });
                    ToastUtil.showText(host, "", T.fmt(host, "local_imported", finalName));
                    AppLog.i("Settings", "GGUF imported: " + dst.getAbsolutePath());
                });
            } catch (Throwable t) {
                try { if (out != null) out.close(); } catch (Throwable ignored) {}
                try { if (in != null) in.close(); } catch (Throwable ignored) {}
                try { if (tmp.exists()) tmp.delete(); } catch (Throwable ignored) {}
                final String err = t.getMessage() == null ? t.getClass().getSimpleName() : t.getMessage();
                host.runOnUiThread(() -> {
                    progress.dismiss();
                    ToastUtil.showText(host, "", T.fmt(host, "local_import_fail", err));
                    AppLog.e("Settings", "GGUF import failed: " + err);
                });
            }
        }, "gguf-import").start();
    }

    private String queryDisplayName(android.net.Uri uri) {
        try (android.database.Cursor c = host.getContentResolver().query(uri,
                new String[]{android.provider.OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (c != null && c.moveToFirst()) {
                String n = c.getString(0);
                if (n != null && !n.trim().isEmpty()) return n;
            }
        } catch (Throwable ignored) {}
        String p = uri.getLastPathSegment();
        if (p == null || p.isEmpty()) p = "model.gguf";
        int slash = p.lastIndexOf('/');
        return slash >= 0 ? p.substring(slash + 1) : p;
    }

    private long queryFileSize(android.net.Uri uri) {
        try (android.database.Cursor c = host.getContentResolver().query(uri,
                new String[]{android.provider.OpenableColumns.SIZE}, null, null, null)) {
            if (c != null && c.moveToFirst() && !c.isNull(0)) return c.getLong(0);
        } catch (Throwable ignored) {}
        return -1;
    }

    // ==================== 运行日志 ====================

    private void showLogDialog() {
        final String log = AppLog.dump(host);
        LinearLayout box = new LinearLayout(host);
        box.setOrientation(LinearLayout.VERTICAL);

        TextView tv = new TextView(host);
        tv.setText(log);
        tv.setTextSize(11);
        tv.setTextIsSelectable(true);
        tv.setTypeface(Typeface.MONOSPACE);
        tv.setTextColor(ContextCompat.getColor(host, R.color.text_primary));
        tv.setPadding(dp(14), dp(12), dp(14), dp(12));
        ScrollView sv = new ScrollView(host);
        sv.setVerticalScrollBarEnabled(false);
        sv.addView(tv);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                (int) (host.getResources().getDisplayMetrics().heightPixels * 0.52f));
        box.addView(sv, slp);

        TextView mail = new TextView(host);
        mail.setText(T.get(host, "about_email_dev"));
        mail.setTextSize(13);
        mail.setTextColor(ContextCompat.getColor(host, R.color.primary));
        mail.setGravity(Gravity.END);
        mail.setPadding(dp(14), dp(6), dp(14), dp(6));
        mail.setOnClickListener(v -> {
            copyLog(log);
            sendLogMail(log);
        });
        box.addView(mail);

        com.shuochen.util.AppDialog.form(host, T.get(host, "log_title"), null, box,
                T.get(host, "log_close"), T.get(host, "log_copy"), false, d -> {
                    copyLog(log);
                    ToastUtil.show(host, "log_copied");
                    return true;
                });
    }

    private void copyLog(String log) {
        try {
            ClipboardManager cm = (ClipboardManager) host.getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("deepseek_feiwu_log", log));
        } catch (Throwable ignored) {}
    }

    private void sendLogMail(String log) {
        try {
            Intent i = new Intent(Intent.ACTION_SENDTO);
            i.setData(android.net.Uri.parse("mailto:" + com.shuochen.util.Config.DEV_EMAIL));
            i.putExtra(Intent.EXTRA_SUBJECT, T.get(host, "log_mail_subject"));
            i.putExtra(Intent.EXTRA_TEXT, T.get(host, "log_mail_body") + "\n\n" + log);
            host.startActivity(i);
        } catch (Throwable t) {
            ToastUtil.show(host, "log_no_mail");
        }
    }

    // ==================== 导入 DeepSeek 对话 ====================

    public void pickImportZip() {
        // 只筛 ZIP，避免华为文件管理器为整个 Download 目录生成缩略图导致“切过去卡住”。
        // ACTION_OPEN_DOCUMENT 比 GET_CONTENT 更稳定，且不需要“所有文件”权限。
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("application/zip");
        i.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{
                "application/zip", "application/x-zip-compressed", "application/octet-stream"});
        i.putExtra(Intent.EXTRA_LOCAL_ONLY, true);
        i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, false);
        try {
            host.startActivityForResult(i, 1005);
        } catch (Throwable t) {
            // 个别 ROM 的 DocumentsUI 不认 zip MIME，退回通用选择器
            try {
                Intent fallback = new Intent(Intent.ACTION_GET_CONTENT);
                fallback.addCategory(Intent.CATEGORY_OPENABLE);
                fallback.setType("*/*");
                host.startActivityForResult(Intent.createChooser(fallback,
                        T.get(host, "import_zip_chooser")), 1005);
            } catch (Throwable t2) {
                ToastUtil.show(host, "picker_fail");
            }
        }
    }

    /** 文件选择回调（SettingsActivity / MainActivity 转发） */
    public void onImportZip(android.net.Uri uri) {
        if (uri == null) return;
        ToastUtil.show(host, "import_start");
        AppLog.i("DeepSeekImport", "开始导入 " + uri);
        final android.app.ProgressDialog pd = new android.app.ProgressDialog(host);
        pd.setTitle("导入 DeepSeek 对话");
        pd.setMessage("正在解析压缩包，请保持页面打开…");
        pd.setCancelable(false);
        try { pd.show(); } catch (Throwable ignored) { }
        com.shuochen.util.DeepSeekImporter.importZipAsync(host.getApplicationContext(), uri, r -> {
            try { if (pd.isShowing()) pd.dismiss(); } catch (Throwable ignored) { }
            if (r == null) {
                ToastUtil.show(host, "导入失败：没有返回结果");
                return;
            }
            if (r.conversations > 0) {
                // 导入的图片/历史立刻打包进 chats.enc 上云，换设备才能看到图。
                com.shuochen.util.CloudSync.requestSync(host.getApplicationContext());
                if (onConversationsChanged != null) onConversationsChanged.run();
            }
            String msg = r.toString();
            ToastUtil.showText(host, "", msg);
            com.shuochen.util.AppDialog.confirm(host, T.get(host, "import_done_title"),
                    msg, null, T.get(host, "common_ok"), false, null);
        });
    }

    // ==================== 生图接口 ====================


    private void showVideoDialog() {
        LinearLayout box = new LinearLayout(host);
        box.setOrientation(LinearLayout.VERTICAL);

        box.addView(formLabel("视频接口地址（完整 POST 地址）"));
        EditText url = styledInput();
        url.setHint("例如 https://你的域名/v1/videos/generations");
        url.setText(Config.getVideoApiUrl(host));
        box.addView(url);

        box.addView(formLabel("API Key（可留空）"));
        EditText key = styledInput();
        key.setHint("Bearer Token；也可直接把 token 写在 URL 里");
        key.setText(Config.getVideoApiKey(host));
        box.addView(key);

        box.addView(formLabel("模型名"));
        EditText model = styledInput();
        model.setHint("例如 video-1 / sora-2 / veo-3");
        model.setText(Config.getVideoApiModelRaw(host));
        box.addView(model);

        TextView tip = new TextView(host);
        tip.setText("软件会 POST {model,prompt,duration,size,width,height}。兼容直接返回视频地址、返回 task_id 后轮询、直接返回 MP4、base64 视频。接口失败会自动回退内置免费通道，不会卡住。");
        tip.setTextSize(11);
        tip.setTextColor(ContextCompat.getColor(host, R.color.text_secondary));
        tip.setLineSpacing(dp(3), 1f);
        tip.setPadding(dp(2), dp(8), dp(2), dp(2));
        box.addView(tip);

        ScrollView sv = new ScrollView(host);
        sv.setVerticalScrollBarEnabled(false);
        sv.addView(box);
        sv.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                (int) (host.getResources().getDisplayMetrics().heightPixels * 0.48f)));

        com.shuochen.util.AppDialog.form(host, "视频接口（可选）", null, sv, "取消", "保存", false, d -> {
            Config.setVideoApiUrl(host, url.getText().toString());
            Config.setVideoApiKey(host, key.getText().toString());
            Config.setVideoApiModel(host, model.getText().toString());
            ToastUtil.show(host, Config.hasVideoApi(host)
                    ? "已保存：视频生成优先走你的接口"
                    : "已清空：使用内置免费视频兜底");
            return true;
        });
    }

    private void showImageDialog() {
        LinearLayout box = new LinearLayout(host);
        box.setOrientation(LinearLayout.VERTICAL);

        box.addView(formLabel(T.get(host, "image_base_label")));
        EditText base = styledInput();
        base.setHint("可留空：默认用免密钥 Flux 真实生图");
        base.setText(com.shuochen.util.Config.getImageBaseRaw(host));
        box.addView(base);

        box.addView(formLabel("API Key"));
        EditText key = styledInput();
        key.setHint("可留空：若 token 已写在 Base URL 里");
        key.setText(com.shuochen.util.Config.getImageKeyRaw(host));
        box.addView(key);

        box.addView(formLabel(T.get(host, "image_model_label")));
        EditText model = styledInput();
        model.setHint(T.get(host, "image_model_hint"));
        model.setText(com.shuochen.util.Config.getImageModelRaw(host));
        box.addView(model);

        box.addView(formLabel("进度卡显示名（你自己的模型名）"));
        EditText displayName = styledInput();
        displayName.setHint("deepseek_废物 画图");
        displayName.setText(com.shuochen.util.Config.getImageDisplayNameRaw(host));
        box.addView(displayName);

        TextView tip = new TextView(host);
        tip.setText("填了 Base + 模型就优先用你的接口；Key 可留空（token 在 URL 里时）。完全不填接口才走免密钥 Flux。\nBase 示例：http://你的域名:端口/sk-xxx/v1，模型示例：counterfeit-v3 / gpt-image-1");
        tip.setTextSize(11);
        tip.setTextColor(ContextCompat.getColor(host, R.color.text_secondary));
        tip.setPadding(dp(2), dp(8), dp(2), dp(2));
        box.addView(tip);

        TextView fetch = new TextView(host);
        fetch.setText(T.get(host, "image_fetch"));
        fetch.setTextSize(13);
        fetch.setTypeface(Typeface.DEFAULT_BOLD);
        fetch.setTextColor(ContextCompat.getColor(host, R.color.switch_on));
        fetch.setGravity(Gravity.CENTER);
        fetch.setPadding(dp(12), dp(10), dp(12), dp(10));
        fetch.setBackgroundResource(R.drawable.menu_item_bg);
        LinearLayout.LayoutParams flp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        flp.topMargin = dp(8);
        box.addView(fetch, flp);
        fetch.setOnClickListener(v -> {
            String b = base.getText().toString().trim();
            String k = key.getText().toString().trim();
            if (b.isEmpty()) { ToastUtil.show(host, "image_need_base"); return; }
            fetch.setEnabled(false);
            fetch.setText(T.get(host, "image_fetching"));
            com.shuochen.util.ModelListFetcher.fetch(b, k, (models, error) ->
                    host.runOnUiThread(() -> {
                        fetch.setEnabled(true);
                        fetch.setText(T.get(host, "image_fetch"));
                        if (error != null) { ToastUtil.show(host, error); return; }
                        com.shuochen.util.ModelPickerDialog.show(host, T.get(host, "image_model_label"), models,
                                pick -> model.setText(pick));
                    }));
        });

        CheckBox enable = new CheckBox(host);
        enable.setText(T.get(host, "image_enable"));
        enable.setTextSize(13);
        enable.setTextColor(ContextCompat.getColor(host, R.color.text_primary));
        enable.setChecked(com.shuochen.util.Config.isImageEnabled(host)
                || com.shuochen.util.Config.isImageConfigured(host));
        LinearLayout.LayoutParams elp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        elp.topMargin = dp(10);
        box.addView(enable, elp);

        ScrollView sv = new ScrollView(host);
        sv.setVerticalScrollBarEnabled(false);
        sv.addView(box);
        int svH = (int) (host.getResources().getDisplayMetrics().heightPixels * 0.52f);
        sv.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, svH));

        com.shuochen.util.AppDialog.form(host, T.get(host, "image_dialog_title"), null, sv, T.get(host, "common_cancel"), T.get(host, "common_save"), false, d -> {
            String b = base.getText().toString().trim();
            String k = key.getText().toString().trim();
            String m = model.getText().toString().trim();
            com.shuochen.util.Config.setImageBase(host, b);
            com.shuochen.util.Config.setImageKey(host, k);
            com.shuochen.util.Config.setImageModel(host, m);
            com.shuochen.util.Config.setImageDisplayName(host, displayName.getText().toString().trim());
            // Base 填了就算用户接入了自己的接口，Key 允许留空（token 可能在 URL 里）
            boolean complete = !b.isEmpty();
            if (complete && m.isEmpty()) com.shuochen.util.Config.setImageModel(host, "flux");
            if (complete) {
                com.shuochen.util.Config.markImageConfigured(host);
            }
            // 用户主动取消勾选就尊重取消：不再生图，也不偷偷回落到免费 Flux
            com.shuochen.util.Config.setImageEnabled(host, enable.isChecked());
            ToastUtil.show(host, complete
                    ? (k.isEmpty() ? "已保存：将使用你的图片接口（Key 留空，按 URL 内 token）" : "image_saved_ready")
                    : "image_saved_partial");
            return true;
        });
    }

    private TextView formLabel(String text) {
        TextView v = new TextView(host);
        v.setText(text);
        v.setTextSize(11);
        v.setTextColor(ContextCompat.getColor(host, R.color.text_secondary));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(8);
        lp.bottomMargin = dp(3);
        v.setLayoutParams(lp);
        return v;
    }

    private EditText styledInput() {
        EditText e = new EditText(host);
        e.setTextSize(14);
        e.setSingleLine(true);
        e.setTextColor(ContextCompat.getColor(host, R.color.text_primary));
        e.setHintTextColor(ContextCompat.getColor(host, R.color.text_secondary));
        e.setBackgroundResource(R.drawable.input_bg);
        e.setPadding(dp(12), dp(10), dp(12), dp(10));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        e.setLayoutParams(lp);
        return e;
    }


}
