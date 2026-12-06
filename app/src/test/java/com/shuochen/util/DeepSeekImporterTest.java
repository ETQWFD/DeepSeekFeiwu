package com.shuochen.util;

import android.content.Context;
import android.net.Uri;

import com.shuochen.local.LocalStore;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.Assert.*;

/** DeepSeek 网页版导出 ZIP 的解析与落库验证。 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class DeepSeekImporterTest {

    private File makeZip(String json) throws Exception {
        File f = File.createTempFile("deepseek-export", ".zip");
        try (ZipOutputStream zos = new ZipOutputStream(new FileOutputStream(f))) {
            zos.putNextEntry(new ZipEntry("conversations.json"));
            zos.write(json.getBytes(StandardCharsets.UTF_8));
            zos.closeEntry();
        }
        return f;
    }

    private DeepSeekImporter.Result runImport(Context c, File zip) throws Exception {
        Method m = DeepSeekImporter.class.getDeclaredMethod("importZip", Context.class, Uri.class);
        m.setAccessible(true);
        return (DeepSeekImporter.Result) m.invoke(null, c, Uri.fromFile(zip));
    }

    @Test
    public void importsMessagesArray() throws Exception {
        Context c = RuntimeEnvironment.getApplication();
        LocalStore store = LocalStore.get(c);
        int before = store.countConversations();
        String json = "{\"conversations\":[{\"title\":\"测试对话\",\"messages\":["
                + "{\"role\":\"user\",\"content\":\"你好\"},"
                + "{\"role\":\"assistant\",\"content\":\"你好，有什么可以帮你？\"}]}]}";
        File zip = makeZip(json);
        DeepSeekImporter.Result r = runImport(c, zip);
        assertNull(r.error);
        assertEquals(1, r.conversations);
        assertEquals(2, r.messages);
        assertEquals(before + 1, store.countConversations());
        zip.delete();
    }

    @Test
    public void importsChatGptMapping() throws Exception {
        Context c = RuntimeEnvironment.getApplication();
        String json = "{\"title\":\"映射对话\",\"mapping\":{"
                + "\"root\":{\"id\":\"root\",\"parent\":null,\"children\":[\"u\"]},"
                + "\"u\":{\"id\":\"u\",\"parent\":\"root\",\"children\":[\"a\"],\"message\":{\"author\":{\"role\":\"user\"},\"content\":{\"parts\":[\"问题\"]}}},"
                + "\"a\":{\"id\":\"a\",\"parent\":\"u\",\"children\":[],\"message\":{\"author\":{\"role\":\"assistant\"},\"content\":{\"parts\":[\"回答\"]}}}"
                + "},\"current_node\":\"a\"}";
        File zip = makeZip("[" + json + "]");
        DeepSeekImporter.Result r = runImport(c, zip);
        assertNull(r.error);
        assertEquals(1, r.conversations);
        assertEquals(2, r.messages);
        zip.delete();
    }

    @Test
    public void rejectsNonDeepSeekZip() throws Exception {
        Context c = RuntimeEnvironment.getApplication();
        File zip = makeZip("{\"foo\":\"bar\"}");
        DeepSeekImporter.Result r = runImport(c, zip);
        assertNotNull(r.error);
        assertEquals(0, r.conversations);
        zip.delete();
    }
}
