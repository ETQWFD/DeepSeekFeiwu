package com.shuochen.util;

import android.content.Context;

import androidx.test.core.app.ApplicationProvider;

import org.junit.Assume;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import com.shuochen.local.LocalStore;

import java.util.List;

import static org.junit.Assert.*;

/** 真实云端登录/恢复回归；只有设置了 CLOUD_TEST_EMAIL/CLOUD_TEST_PWD 才跑，仓库不写死账号密码。 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class CloudSyncLiveTest {
    @Test
    public void loginRestoresConversationsAndImages() throws Exception {
        String email = System.getenv("CLOUD_TEST_EMAIL");
        String pwd = System.getenv("CLOUD_TEST_PWD");
        Assume.assumeTrue(email != null && !email.isEmpty() && pwd != null && !pwd.isEmpty());
        Context c = ApplicationProvider.getApplicationContext();
        LicenseStore.accept(c);
        CloudSync.logout(c);
        CloudSync.Result r = CloudSync.loginOrRegister(c, email, pwd, null);
        assertNotNull(r);
        assertTrue("云端恢复的会话数应大于 0", r.conversations > 0);
        List<com.shuochen.api.Models.Conversation> convs = LocalStore.get(c).listConversations();
        assertFalse(convs.isEmpty());
        int images = 0;
        int messages = 0;
        for (com.shuochen.api.Models.Conversation conv : convs) {
            for (com.shuochen.api.Models.Msg m : LocalStore.get(c).listMessages(conv.id)) {
                messages++;
                if (m.image != null && !m.image.isEmpty()) images++;
            }
        }
        System.out.println("CLOUD_LIVE conversations=" + convs.size()
                + " messages=" + messages + " images=" + images);
        assertTrue("云端恢复的消息数应大于 0", messages > 0);
    }
}
