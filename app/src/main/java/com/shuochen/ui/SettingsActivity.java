package com.shuochen.ui;

import android.content.Intent;
import android.os.Bundle;

import androidx.appcompat.app.AppCompatActivity;

/**
 * 设置页（全屏式，仅手机端使用）。
 * 平板端不走本 Activity，而是由 MainActivity 直接弹出一个真 Dialog（内容用 {@link SettingsUi} 构建），
 * 这样下层主界面不会被 stop，弹窗背后能正常显示。
 */
public class SettingsActivity extends AppCompatActivity {

    private SettingsUi ui;

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        ui = new SettingsUi(this, this::finish, i -> startActivity(i), false);
        setContentView(ui.build());
    }

    @Override protected void onResume() {
        super.onResume();
        // 从主题/语言页返回时，如果资源还没切换，重建设置页
        boolean themeOld = com.shuochen.util.ThemeUtil.needsRecreate(this);
        boolean localeOld = com.shuochen.util.LocaleUtil.needsRecreate(this);
        if ((themeOld && com.shuochen.util.ThemeUtil.allowResync(this))
                || (localeOld && com.shuochen.util.LocaleUtil.allowLocaleResync(this))) {
            recreate();
            return;
        }
        try { com.shuochen.service.PetService.start(this); } catch (Throwable ignored) { }
    }

    @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == 1007 && resultCode == RESULT_OK && data != null && data.getData() != null && ui != null) {
            ui.onPetImagePicked(data.getData());
        } else if (requestCode == 1003 && resultCode == RESULT_OK && data != null && data.getData() != null && ui != null) {
            ui.onAvatarPicked(data.getData());
        } else if (requestCode == 1005 && resultCode == RESULT_OK && data != null && data.getData() != null && ui != null) {
            ui.onImportZip(data.getData());
        } else if (requestCode == 1006 && resultCode == RESULT_OK && data != null && data.getData() != null && ui != null) {
            ui.onGgufPicked(data.getData());
        }
    }
}
