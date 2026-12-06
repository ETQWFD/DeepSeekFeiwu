package com.shuochen.ui;

import android.app.Activity;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class StartupSmokeTest {
    @Test public void splashBuilds() {
        Activity a = Robolectric.buildActivity(SplashActivity.class).setup().get();
        assertNotNull(a);
    }
    @Test public void configBuilds() {
        Activity a = Robolectric.buildActivity(ConfigActivity.class).setup().get();
        assertNotNull(a);
    }
    @Test public void terminalBuilds() {
        Activity a = Robolectric.buildActivity(TerminalActivity.class).setup().get();
        assertNotNull(a);
    }
}
