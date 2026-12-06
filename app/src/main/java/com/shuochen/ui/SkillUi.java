package com.shuochen.ui;

import android.app.Activity;
import android.app.Dialog;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.core.content.ContextCompat;

import com.shuochen.R;
import com.shuochen.util.T;
import com.shuochen.util.AppDialog;
import com.shuochen.util.CustomSkillStore;
import com.shuochen.util.PlazaStore;
import com.shuochen.util.SkillImporter;
import com.shuochen.util.SkillMarket;
import com.shuochen.util.ToastUtil;

import java.util.List;

/** 自定义技能 / 技能市场的统一 UI：全部使用 App 自己的圆角卡片弹窗。 */
public final class SkillUi {

    private SkillUi() {}

    private static int dp(Activity a, int v) {
        return Math.round(v * a.getResources().getDisplayMetrics().density);
    }

    private static TextView label(Activity a, String text) {
        TextView t = new TextView(a);
        t.setText(text);
        t.setTextSize(12);
        t.setTextColor(ContextCompat.getColor(a, R.color.text_secondary));
        t.setPadding(0, dp(a, 9), 0, dp(a, 3));
        return t;
    }

    private static EditText input(Activity a, String hint) {
        EditText e = new EditText(a);
        e.setHint(hint);
        e.setTextSize(13);
        e.setHintTextColor(ContextCompat.getColor(a, R.color.text_secondary));
        e.setTextColor(ContextCompat.getColor(a, R.color.text_primary));
        e.setBackgroundResource(R.drawable.input_bg);
        e.setPadding(dp(a, 12), dp(a, 10), dp(a, 12), dp(a, 10));
        return e;
    }

    /**
     * 自定义技能入口：只保留一个 GitHub 仓库地址。
     * 用户填 github:用户名/仓库名，点“安装”后自动拉取仓库里的 SKILL.md/README.md 并启用。
     */
    public static void showAdd(final Activity host, final Runnable onChanged) {
        LinearLayout box = new LinearLayout(host);
        box.setOrientation(LinearLayout.VERTICAL);

        TextView tip = new TextView(host);
        tip.setText(T.get(host, "skill_import_tip"));
        tip.setTextSize(12);
        tip.setLineSpacing(dp(host, 3), 1f);
        tip.setTextColor(ContextCompat.getColor(host, R.color.text_secondary));
        tip.setPadding(0, 0, 0, dp(host, 8));
        box.addView(tip);

        final EditText source = input(host, "github:ETQWFD/deepseek-feiwu-v1-skills");
        source.setSingleLine(true);
        box.addView(source);

        final boolean[] busy = {false};
        AppDialog.form(host, T.get(host, "skill_install_title"), null, box, T.get(host, "common_cancel"), T.get(host, "skill_install_action"), false, d -> {
            if (busy[0]) return false;
            String src = source.getText().toString().trim();
            if (src.isEmpty()) {
                ToastUtil.show(host, "skill_need_repo");
                return false;
            }
            if (!src.startsWith("github:")) src = "github:" + src;
            busy[0] = true;
            ToastUtil.show(host, "skill_installing");
            final String finalSrc = src;
            SkillImporter.importFrom(host, finalSrc, new SkillImporter.Cb() {
                @Override public void onOk(PlazaStore.Item it) {
                    busy[0] = false;
                    if (it.prompt == null || it.prompt.trim().isEmpty()) {
                        ToastUtil.show(host, "skill_no_prompt");
                        return;
                    }
                    CustomSkillStore.add(host, it);
                    // 安装即启用：否则用户装完回到聊天，插件根本没有进入 system prompt，
                    // 表现为“装了但没生效”。已启用则不重复 toggle。
                    if (!PlazaStore.isSkillEnabled(host, it.id)) {
                        PlazaStore.toggleSkill(host, it);
                    }
                    ToastUtil.showText(host, "", T.fmt(host, "skill_installed_enable", it.name));
                    if (onChanged != null) onChanged.run();
                    try { d.dismiss(); } catch (Throwable ignored) {}
                }
                @Override public void onErr(String msg) {
                    busy[0] = false;
                    ToastUtil.showText(host, "", T.fmt(host, "skill_install_fail", msg));
                }
            });
            return false;
        });
    }

    /** 技能市场：读取 GitHub 公开仓库 index.json，点条目即安装到本地。 */
    public static void showMarket(final Activity host, final Runnable onChanged) {
        final Dialog loading = new Dialog(host);
        loading.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout lb = new LinearLayout(host);
        lb.setOrientation(LinearLayout.HORIZONTAL);
        lb.setGravity(Gravity.CENTER_VERTICAL);
        lb.setBackgroundResource(R.drawable.menu_bg);
        lb.setPadding(dp(host, 18), dp(host, 16), dp(host, 18), dp(host, 16));
        ProgressBar pb = new ProgressBar(host);
        lb.addView(pb, new LinearLayout.LayoutParams(dp(host, 22), dp(host, 22)));
        TextView lt = new TextView(host);
        lt.setText(T.get(host, "skill_market_loading"));
        lt.setTextSize(13);
        lt.setTextColor(ContextCompat.getColor(host, R.color.text_primary));
        LinearLayout.LayoutParams ltlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ltlp.leftMargin = dp(host, 12);
        lb.addView(lt, ltlp);
        loading.setContentView(lb);
        Window lw = loading.getWindow();
        if (lw != null) lw.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        loading.show();

        SkillMarket.load(host, new SkillMarket.Cb() {
            @Override public void onOk(List<SkillMarket.Item> items) {
                try { loading.dismiss(); } catch (Throwable ignored) {}
                if (items == null || items.isEmpty()) {
                    AppDialog.confirm(host, T.get(host, "skill_market"),
                            T.get(host, "skill_market_empty_body") + "\n" + SkillMarket.REPO_URL,
                            null, T.get(host, "common_ok"), false, null);
                    return;
                }
                showMarketList(host, items, onChanged);
            }
            @Override public void onErr(String msg) {
                try { loading.dismiss(); } catch (Throwable ignored) {}
                AppDialog.confirm(host, T.get(host, "skill_market_fail_title"),
                        T.get(host, "skill_market_fail_body") + " " + msg + "\n" + SkillMarket.REPO_URL,
                        null, T.get(host, "common_ok"), false, null);
            }
        });
    }

    private static void showMarketList(final Activity host, final List<SkillMarket.Item> items,
                                       final Runnable onChanged) {
        LinearLayout root = new LinearLayout(host);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundResource(R.drawable.menu_bg);
        root.setPadding(dp(host, 18), dp(host, 16), dp(host, 18), dp(host, 8));

        TextView title = new TextView(host);
        title.setText(T.get(host, "plaza_skill_title"));
        title.setTextSize(17);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setTextColor(ContextCompat.getColor(host, R.color.text_primary));
        root.addView(title);

        TextView sub = new TextView(host);
        sub.setText(T.get(host, "skill_repo_prefix") + SkillMarket.OWNER + "/" + SkillMarket.REPO + " · " + T.get(host, "plaza_use"));
        sub.setTextSize(10.5f);
        sub.setTextColor(ContextCompat.getColor(host, R.color.text_secondary));
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.topMargin = dp(host, 3);
        slp.bottomMargin = dp(host, 8);
        root.addView(sub, slp);

        ScrollView sv = new ScrollView(host);
        sv.setVerticalScrollBarEnabled(false);
        LinearLayout list = new LinearLayout(host);
        list.setOrientation(LinearLayout.VERTICAL);
        sv.addView(list);
        root.addView(sv, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        final Dialog dlg = new Dialog(host);
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dlg.setContentView(root);

        for (final SkillMarket.Item it : items) {
            LinearLayout row = new LinearLayout(host);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setBackgroundResource(R.drawable.menu_item_bg);
            row.setPadding(dp(host, 10), dp(host, 10), dp(host, 10), dp(host, 10));
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rlp.bottomMargin = dp(host, 4);
            row.setLayoutParams(rlp);

            TextView icon = new TextView(host);
            icon.setText(TextUtils.isEmpty(it.icon) ? "🧩" : it.icon);
            icon.setTextSize(20);
            icon.setGravity(Gravity.CENTER);
            row.addView(icon, new LinearLayout.LayoutParams(dp(host, 34), dp(host, 34)));

            LinearLayout texts = new LinearLayout(host);
            texts.setOrientation(LinearLayout.VERTICAL);
            LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            tlp.leftMargin = dp(host, 10);
            row.addView(texts, tlp);
            TextView n = new TextView(host);
            n.setText(it.name);
            n.setTextSize(14);
            n.setTypeface(Typeface.DEFAULT_BOLD);
            n.setTextColor(ContextCompat.getColor(host, R.color.text_primary));
            texts.addView(n);
            TextView d = new TextView(host);
            d.setText((TextUtils.isEmpty(it.category) ? "" : it.category + " · ") + it.desc);
            d.setTextSize(11.5f);
            d.setMaxLines(2);
            d.setEllipsize(TextUtils.TruncateAt.END);
            d.setTextColor(ContextCompat.getColor(host, R.color.text_secondary));
            texts.addView(d);
            TextView info = new TextView(host);
            info.setText(T.get(host, "skill_manual"));
            info.setTextSize(10.5f);
            info.setTextColor(ContextCompat.getColor(host, R.color.switch_on));
            info.setPadding(0, dp(host, 3), 0, 0);
            info.setOnClickListener(v -> {
                String manual = TextUtils.isEmpty(it.manual) ? T.get(host, "skill_no_manual") : it.manual;
                String license = TextUtils.isEmpty(it.license) ? "MIT License" : it.license;
                AppDialog.confirm(host, T.fmt(host, "skill_usage_title", it.name),
                        manual + "\n\n" + T.get(host, "skill_license") + "\n" + license,
                        T.get(host, "skill_close"), T.get(host, "common_ok"), false, null);
            });
            texts.addView(info);

            final TextView action = new TextView(host);
            boolean installed = false;
            boolean builtin = false;
            PlazaStore.Item installedItem = null;
            for (PlazaStore.Item x : com.shuochen.util.BuiltinSkills.list(host)) {
                if (x.id != null && x.id.equals(it.id)) { builtin = true; break; }
            }
            for (PlazaStore.Item x : CustomSkillStore.list(host)) {
                if ((x.id != null && x.id.equals(it.id)) || (x.name != null && x.name.equals(it.name))) {
                    installed = true; installedItem = x; break;
                }
            }
            final boolean isBuiltin = builtin;
            final boolean builtinActive = builtin && PlazaStore.isSkillEnabled(host, it.id);
            final boolean[] installedNow = {installed};
            final boolean[] busy = {false};
            action.setText(builtin ? T.get(host, builtinActive ? "plaza_enabled" : "plaza_enable")
                    : (installed ? T.get(host, "skill_uninstall") : T.get(host, "skill_install")));
            action.setTextSize(12.5f);
            action.setTypeface(Typeface.DEFAULT_BOLD);
            action.setTextColor(ContextCompat.getColor(host, builtin || installed ? R.color.text_secondary : R.color.on_primary));
            action.setGravity(Gravity.CENTER);
            action.setPadding(dp(host, 12), dp(host, 7), dp(host, 12), dp(host, 7));
            if (builtin || installed) action.setBackgroundResource(R.drawable.input_bg);
            else action.setBackground(ContextCompat.getDrawable(host, R.drawable.btn_primary_rounded));
            row.addView(action);

            final PlazaStore.Item[] installedRef = {installedItem};
            row.setOnClickListener(v -> {
                if (isBuiltin) {
                    PlazaStore.Item bi = null;
                    for (PlazaStore.Item x : com.shuochen.util.BuiltinSkills.list(host)) {
                        if (x.id != null && x.id.equals(it.id)) { bi = x; break; }
                    }
                    if (bi == null) return;
                    boolean on = PlazaStore.toggleSkill(host, bi);
                    action.setText(T.get(host, on ? "plaza_enabled" : "plaza_enable"));
                    ToastUtil.showText(host, "", T.fmt(host, on ? "plaza_skill_enabled" : "plaza_skill_disabled", bi.name));
                    if (onChanged != null) onChanged.run();
                    return;
                }
                if (busy[0]) return;
                if (installedNow[0]) {
                    final PlazaStore.Item cur = installedRef[0];
                    if (cur == null) return;
                    AppDialog.confirm(host, T.get(host, "skill_uninstall"),
                            T.get(host, "skill_uninstall_confirm").replace("%1$s", cur.name),
                            T.get(host, "common_cancel"), T.get(host, "skill_uninstall"), true, () -> {
                                PlazaStore.disableSkill(host, cur.id);
                                CustomSkillStore.remove(host, cur.id);
                                installedNow[0] = false;
                                installedRef[0] = null;
                                action.setText(T.get(host, "skill_install"));
                                action.setTextColor(ContextCompat.getColor(host, R.color.on_primary));
                                action.setBackground(ContextCompat.getDrawable(host, R.drawable.btn_primary_rounded));
                                ToastUtil.showText(host, "", T.get(host, "skill_uninstalled") + "：" + cur.name);
                                if (onChanged != null) onChanged.run();
                            });
                    return;
                }
                busy[0] = true;
                action.setText(T.get(host, "skill_installing") + "0%");
                action.setEnabled(false);
                SkillMarket.install(host, it, pct -> host.runOnUiThread(() ->
                                action.setText(T.get(host, "skill_installing") + pct + "%")),
                        new SkillImporter.Cb() {
                    @Override public void onOk(PlazaStore.Item skill) {
                        if (skill.name == null || skill.name.isEmpty()) skill.name = it.name;
                        if (skill.desc == null || skill.desc.trim().isEmpty()) skill.desc = it.desc;
                        if (skill.icon == null || skill.icon.isEmpty()) skill.icon = it.icon;
                        CustomSkillStore.add(host, skill);
                        // 安装即启用，避免“装了但没生效”的错觉；用户仍可在插件市场关闭
                        if (!PlazaStore.isSkillEnabled(host, skill.id)) PlazaStore.toggleSkill(host, skill);
                        installedNow[0] = true;
                        installedRef[0] = skill;
                        busy[0] = false;
                        action.setText(T.get(host, "skill_uninstall"));
                        action.setEnabled(true);
                        action.setBackgroundResource(R.drawable.input_bg);
                        action.setTextColor(ContextCompat.getColor(host, R.color.text_secondary));
                        ToastUtil.showText(host, "", T.get(host, "skill_installed") + "：" + skill.name);
                        if (onChanged != null) onChanged.run();
                        if ("screen-reader".equals(it.id) && !com.shuochen.service.ScreenReaderService.isConnected()) {
                            AppDialog.confirm(host, T.get(host, "skill_access_title"),
                                    T.get(host, "skill_access_body"),
                                    T.get(host, "skill_later"), T.get(host, "skill_go_enable"), false, () -> {
                                        try {
                                            host.startActivity(new android.content.Intent(
                                                    android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS));
                                        } catch (Throwable ignored) {}
                                    });
                        }
                    }
                    @Override public void onErr(String msg) {
                        busy[0] = false;
                        action.setText(T.get(host, "skill_install"));
                        action.setEnabled(true);
                        action.setTextColor(ContextCompat.getColor(host, R.color.on_primary));
                        action.setBackground(ContextCompat.getDrawable(host, R.drawable.btn_primary_rounded));
                        ToastUtil.showText(host, "", T.get(host, "skill_install_failed") + "：" + msg);
                    }
                });
            });
            list.addView(row);
        }

        TextView cancel = new TextView(host);
        cancel.setText(T.get(host, "common_close"));
        cancel.setTextSize(13);
        cancel.setTextColor(ContextCompat.getColor(host, R.color.text_secondary));
        cancel.setGravity(Gravity.END);
        cancel.setPadding(dp(host, 10), dp(host, 10), dp(host, 4), dp(host, 8));
        cancel.setOnClickListener(v -> dlg.dismiss());
        root.addView(cancel);

        dlg.setCanceledOnTouchOutside(true);
        dlg.show();
        Window w = dlg.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            int width = (int) (host.getResources().getDisplayMetrics().widthPixels * 0.9f);
            w.setLayout(Math.min(width, dp(host, 440)),
                    (int) (host.getResources().getDisplayMetrics().heightPixels * 0.68f));
        }
    }
}
