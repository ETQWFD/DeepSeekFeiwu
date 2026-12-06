package com.shuochen.util;

import android.content.Context;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class CrashLogTest {
    @Test public void crashIsStoredAndCopied() {
        Context c = RuntimeEnvironment.getApplication();
        CrashLog.handle(c, Thread.currentThread(), new RuntimeException("smoke-crash"));
        String last = c.getSharedPreferences("shuochen_crash", Context.MODE_PRIVATE)
                .getString("last", "");
        assertTrue(last.contains("smoke-crash"));
        assertTrue(last.contains("App: com.shuochen"));
    }
}
