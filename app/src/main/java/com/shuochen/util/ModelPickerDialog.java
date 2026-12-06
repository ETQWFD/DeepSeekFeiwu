package com.shuochen.util;

import android.app.Activity;
import android.app.Dialog;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.content.res.ColorStateList;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.core.content.ContextCompat;

import com.shuochen.R;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;

/** 拉取模型列表后的统一选择弹窗：使用应用自己的圆角卡片，而不是系统旧版列表。 */
public final class ModelPickerDialog {

    private ModelPickerDialog() {}

    public static void show(Activity a, String title, List<String> models, Consumer<String> onPick) {
        int dp = (int) a.getResources().getDisplayMetrics().density;
        LinearLayout root = new LinearLayout(a);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundResource(R.drawable.menu_bg);
        root.setPadding(18 * dp, 16 * dp, 18 * dp, 8 * dp);

        TextView t = new TextView(a);
        t.setText(title == null ? "选择模型" : title);
        t.setTextSize(16);
        t.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        t.setTextColor(ContextCompat.getColor(a, R.color.text_primary));
        root.addView(t);

        TextView hint = new TextView(a);
        hint.setText("来自接口 /models，点击即填入");
        hint.setTextSize(11);
        hint.setTextColor(ContextCompat.getColor(a, R.color.text_secondary));
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hlp.topMargin = 3 * dp;
        hlp.bottomMargin = 8 * dp;
        root.addView(hint, hlp);

        ScrollView sv = new ScrollView(a);
        sv.setVerticalScrollBarEnabled(false);
        LinearLayout list = new LinearLayout(a);
        list.setOrientation(LinearLayout.VERTICAL);
        sv.addView(list);
        root.addView(sv, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        Dialog dlg = new Dialog(a);
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dlg.setContentView(root);

        for (String m : models) {
            TextView row = new TextView(a);
            row.setText(m);
            row.setTextSize(13);
            row.setSingleLine(true);
            row.setEllipsize(android.text.TextUtils.TruncateAt.END);
            row.setTextColor(ContextCompat.getColor(a, R.color.text_primary));
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(10 * dp, 11 * dp, 10 * dp, 11 * dp);
            row.setBackgroundResource(R.drawable.menu_item_bg);
            LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rowLp.bottomMargin = 2 * dp;
            row.setLayoutParams(rowLp);
            row.setOnClickListener(v -> {
                dlg.dismiss();
                if (onPick != null) onPick.accept(m);
            });
            list.addView(row, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }

        TextView cancel = new TextView(a);
        cancel.setText("取消");
        cancel.setTextSize(13);
        cancel.setTextColor(ContextCompat.getColor(a, R.color.text_secondary));
        cancel.setGravity(Gravity.END);
        cancel.setPadding(10 * dp, 10 * dp, 10 * dp, 10 * dp);
        cancel.setOnClickListener(v -> dlg.dismiss());
        root.addView(cancel, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        dlg.setCanceledOnTouchOutside(true);
        dlg.show();
        Window w = dlg.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            int width = (int) (a.getResources().getDisplayMetrics().widthPixels * 0.88f);
            w.setLayout(Math.min(width, 400 * dp), (int) (a.getResources().getDisplayMetrics().heightPixels * 0.55f));
        }
    }

    /** 拉取模型后的多选弹窗：勾选多个模型，一次加入模型列表，避免逐个添加。 */
    public static void showMulti(Activity a, String title, List<String> models,
                                 Consumer<List<String>> onPick) {
        final int dp = (int) a.getResources().getDisplayMetrics().density;
        LinearLayout root = new LinearLayout(a);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundResource(R.drawable.menu_bg);
        root.setPadding(18 * dp, 16 * dp, 18 * dp, 8 * dp);

        TextView t = new TextView(a);
        t.setText(title == null ? "选择模型" : title);
        t.setTextSize(16);
        t.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        t.setTextColor(ContextCompat.getColor(a, R.color.text_primary));
        root.addView(t);

        TextView hint = new TextView(a);
        hint.setText("来自接口 /models，可勾选多个，一次加入模型列表");
        hint.setTextSize(11);
        hint.setTextColor(ContextCompat.getColor(a, R.color.text_secondary));
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hlp.topMargin = 3 * dp;
        hlp.bottomMargin = 8 * dp;
        root.addView(hint, hlp);

        ScrollView sv = new ScrollView(a);
        sv.setVerticalScrollBarEnabled(false);
        LinearLayout list = new LinearLayout(a);
        list.setOrientation(LinearLayout.VERTICAL);
        sv.addView(list);
        root.addView(sv, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        final Dialog dlg = new Dialog(a);
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dlg.setContentView(root);

        final Set<String> selected = new LinkedHashSet<>();
        final TextView addBtn = new TextView(a);
        if (models == null || models.isEmpty()) {
            TextView empty = new TextView(a);
            empty.setText("接口没有返回模型列表");
            empty.setTextSize(13);
            empty.setTextColor(ContextCompat.getColor(a, R.color.text_secondary));
            empty.setGravity(Gravity.CENTER);
            empty.setPadding(10 * dp, 30 * dp, 10 * dp, 30 * dp);
            list.addView(empty);
        } else {
            for (final String m : models) {
                CheckBox cb = new CheckBox(a);
                cb.setText(m);
                cb.setTextSize(13);
                cb.setTextColor(ContextCompat.getColor(a, R.color.text_primary));
                cb.setSingleLine(true);
                cb.setEllipsize(android.text.TextUtils.TruncateAt.END);
                cb.setButtonTintList(new ColorStateList(
                        new int[][]{new int[]{android.R.attr.state_checked}, new int[]{}},
                        new int[]{ContextCompat.getColor(a, R.color.primary),
                                ContextCompat.getColor(a, R.color.text_secondary)}));
                cb.setPadding(8 * dp, 10 * dp, 8 * dp, 10 * dp);
                cb.setBackgroundResource(R.drawable.menu_item_bg);
                LinearLayout.LayoutParams cbLp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                cbLp.bottomMargin = 2 * dp;
                list.addView(cb, cbLp);
                cb.setOnCheckedChangeListener((b, checked) -> {
                    if (checked) selected.add(m); else selected.remove(m);
                    addBtn.setText("添加所选 (" + selected.size() + ")");
                    addBtn.setTextColor(ContextCompat.getColor(a,
                            selected.isEmpty() ? R.color.text_secondary : R.color.primary));
                });
            }
        }

        LinearLayout footer = new LinearLayout(a);
        footer.setOrientation(LinearLayout.HORIZONTAL);
        footer.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams flp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        flp.topMargin = 6 * dp;
        root.addView(footer, flp);

        TextView cancel = new TextView(a);
        cancel.setText("取消");
        cancel.setTextSize(13);
        cancel.setTextColor(ContextCompat.getColor(a, R.color.text_secondary));
        cancel.setPadding(12 * dp, 10 * dp, 12 * dp, 10 * dp);
        cancel.setOnClickListener(v -> dlg.dismiss());
        footer.addView(cancel);

        addBtn.setText("添加所选 (0)");
        addBtn.setTextSize(13);
        addBtn.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        addBtn.setTextColor(ContextCompat.getColor(a, R.color.text_secondary));
        addBtn.setPadding(12 * dp, 10 * dp, 4 * dp, 10 * dp);
        addBtn.setOnClickListener(v -> {
            if (selected.isEmpty()) return;
            List<String> out = new ArrayList<>(selected);
            dlg.dismiss();
            if (onPick != null) onPick.accept(out);
        });
        footer.addView(addBtn);

        dlg.setCanceledOnTouchOutside(true);
        dlg.show();
        Window w = dlg.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            int width = (int) (a.getResources().getDisplayMetrics().widthPixels * 0.88f);
            w.setLayout(Math.min(width, 400 * dp),
                    (int) (a.getResources().getDisplayMetrics().heightPixels * 0.62f));
        }
    }

}
