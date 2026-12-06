package com.shuochen.ui;

import android.app.Activity;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import static org.junit.Assert.*;

/** 设置页与主界面冷启动冒烟：确保新增卡片不会导致资源/初始化崩溃。 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class ScreenSmokeTest {

    @Test
    public void settingsActivityBuilds() {
        Activity a = Robolectric.buildActivity(SettingsActivity.class).setup().get();
        assertNotNull(a);
        assertFalse(a.isFinishing());
    }

    @Test
    public void mainActivityBuilds() {
        Activity a = Robolectric.buildActivity(MainActivity.class).setup().get();
        assertNotNull(a);
    }

    @Test
    public void aboutActivityBuilds() {
        Activity a = Robolectric.buildActivity(AboutActivity.class).setup().get();
        assertNotNull(a);
    }

    @Test
    public void loginActivityBuilds() {
        android.content.Context c = androidx.test.core.app.ApplicationProvider.getApplicationContext();
        com.shuochen.util.LicenseStore.accept(c);
        com.shuochen.util.CloudSync.logout(c);
        Activity a = Robolectric.buildActivity(LoginActivity.class).setup().get();
        assertNotNull(a);
        assertFalse(a.isFinishing());
    }

    @Test
    public void subscriptionActivityBuilds() {
        Activity a = Robolectric.buildActivity(SubscriptionActivity.class).setup().get();
        assertNotNull(a);
        assertFalse(a.isFinishing());
    }
}
