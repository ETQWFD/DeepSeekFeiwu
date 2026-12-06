package com.shuochen.util;

import android.content.Context;
import android.net.Uri;
import androidx.test.core.app.ApplicationProvider;
import com.shuochen.api.Models;
import com.shuochen.local.LocalStore;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import java.io.*;
import java.lang.reflect.Method;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class) @Config(sdk=28, manifest=Config.NONE)
public class DeepSeekImportTest {
    @Test public void importedConversationAppearsInList() throws Exception {
        Context c = ApplicationProvider.getApplicationContext();
        String json = "{\"conversations\":[{\"id\":\"1\",\"title\":\"导入测试\",\"messages\":[{\"role\":\"user\",\"content\":\"你好\"},{\"role\":\"assistant\",\"content\":\"在的\"}]}]}";
        File f = new File(c.getCacheDir(), "ds.zip");
        try (ZipOutputStream z = new ZipOutputStream(new FileOutputStream(f))) {
            z.putNextEntry(new ZipEntry("conversations.json"));
            z.write(json.getBytes("UTF-8"));
            z.closeEntry();
        }
        Method m = DeepSeekImporter.class.getDeclaredMethod("importZip", Context.class, Uri.class);
        m.setAccessible(true);
        DeepSeekImporter.Result r = (DeepSeekImporter.Result) m.invoke(null, c, Uri.fromFile(f));
        assertEquals(null, r.error);
        assertEquals(1, r.conversations);
        List<Models.Conversation> list = LocalStore.get(c).listConversations();
        boolean found = false;
        for (Models.Conversation x : list) if ("导入测试".equals(x.title)) found = true;
        assertTrue("导入后应出现在会话列表，实际=" + list.size(), found);
    }
}
