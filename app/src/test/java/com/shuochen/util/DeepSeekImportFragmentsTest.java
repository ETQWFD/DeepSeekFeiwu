package com.shuochen.util;

import android.content.Context;
import com.shuochen.local.LocalStore;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;

import java.lang.reflect.Method;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@org.robolectric.annotation.Config(sdk = 28)
public class DeepSeekImportFragmentsTest {
    @Test public void newExportFragments() throws Exception {
        Context c = RuntimeEnvironment.getApplication();
        String json = "[{\"id\":\"abc\",\"title\":\"测试会话\",\"inserted_at\":\"2026-12-06T10:00:00+08:00\","
                + "\"mapping\":{"
                + "\"root\":{\"id\":\"root\",\"parent\":null,\"children\":[\"1\"],\"message\":null},"
                + "\"1\":{\"id\":\"1\",\"parent\":\"root\",\"children\":[\"2\"],\"message\":{\"id\":\"1\",\"fragments\":[{\"type\":\"REQUEST\",\"content\":\"你好\"}]}},"
                + "\"2\":{\"id\":\"2\",\"parent\":\"1\",\"children\":[],\"message\":{\"id\":\"2\",\"fragments\":[{\"type\":\"RESPONSE\",\"content\":\"你好，我是 DeepSeek\"},{\"type\":\"THINK\",\"content\":\"思考内容\"}]}}"
                + "}}]";
        LocalStore store = LocalStore.get(c);
        DeepSeekImporter.Result r = new DeepSeekImporter.Result();
        Method m = DeepSeekImporter.class.getDeclaredMethod("importJsonText", Context.class, LocalStore.class, String.class, DeepSeekImporter.Result.class);
        m.setAccessible(true);
        m.invoke(null, c, store, json, r);
        System.out.println("IMPORT_RESULT conv=" + r.conversations + " msgs=" + r.messages);
        assertEquals(1, r.conversations);
        assertEquals(2, r.messages);
    }

    @Test public void newExportMessagesFragmentsAndActiveBranch() throws Exception {
        Context c = RuntimeEnvironment.getApplication();
        String json = "{\"id\":\"c2\",\"title\":\"分支会话\",\"current_message_id\":\"m3\",\"messages\":["
                + "{\"id\":\"m1\",\"parent_id\":null,\"role\":\"USER\",\"fragments\":[{\"type\":\"REQUEST\",\"content\":\"问题\"}]},"
                + "{\"id\":\"m2\",\"parent_id\":\"m1\",\"role\":\"ASSISTANT\",\"fragments\":[{\"type\":\"RESPONSE\",\"content\":\"旧回答\"}]},"
                + "{\"id\":\"m3\",\"parent_id\":\"m1\",\"role\":\"ASSISTANT\",\"fragments\":[{\"type\":\"RESPONSE\",\"content\":\"新回答\"},{\"type\":\"THINK\",\"content\":\"思考\"}]}"
                + "]}";
        LocalStore store = LocalStore.get(c);
        DeepSeekImporter.Result r = new DeepSeekImporter.Result();
        Method m = DeepSeekImporter.class.getDeclaredMethod("importJsonText", Context.class, LocalStore.class, String.class, DeepSeekImporter.Result.class);
        m.setAccessible(true);
        m.invoke(null, c, store, json, r);
        assertEquals(1, r.conversations);
        assertEquals(2, r.messages);
        long convId = -1;
        for (com.shuochen.api.Models.Conversation x : store.listConversations()) {
            if ("分支会话".equals(x.title)) convId = x.id;
        }
        assertTrue(convId > 0);
        java.util.List<com.shuochen.api.Models.Msg> msgs = store.listMessages(convId);
        assertEquals(2, msgs.size());
        assertEquals("问题", msgs.get(0).content);
        assertEquals("新回答", msgs.get(1).content);
    }

    @Test public void foldersMoveAndDeleteWithoutDeletingChats() {
        Context c = RuntimeEnvironment.getApplication();
        LocalStore store = LocalStore.get(c);
        long folder = store.createFolder("测试文件夹");
        long conv = store.createConversation();
        store.moveConversationToFolder(conv, folder);
        boolean moved = false;
        for (com.shuochen.api.Models.Conversation x : store.listConversations()) {
            if (x.id == conv) moved = x.folderId == folder;
        }
        assertTrue(moved);
        assertEquals(1, store.countConversationsInFolder(folder));
        store.deleteFolder(folder);
        boolean back = false;
        for (com.shuochen.api.Models.Conversation x : store.listConversations()) {
            if (x.id == conv) back = x.folderId == 0;
        }
        assertTrue(back);
    }

    @Test public void pinnedOrderingAndBulkDelete() {
        Context c = RuntimeEnvironment.getApplication();
        LocalStore store = LocalStore.get(c);
        long a = store.createConversation();
        long b = store.createConversation();
        store.renameConversation(a, "A");
        store.renameConversation(b, "B");
        store.setConversationsPinned(java.util.Collections.singletonList(b), true);
        java.util.List<com.shuochen.api.Models.Conversation> list = store.listConversations();
        assertEquals(b, list.get(0).id);
        assertTrue(list.get(0).pinned);
        store.setConversationsPinned(java.util.Arrays.asList(a, b), false);
        for (com.shuochen.api.Models.Conversation x : store.listConversations()) {
            assertFalse(x.pinned);
        }
        store.deleteConversations(java.util.Arrays.asList(a, b));
        for (com.shuochen.api.Models.Conversation x : store.listConversations()) {
            assertNotEquals(a, x.id);
            assertNotEquals(b, x.id);
        }
    }

    @Test public void imageConfigAllowsTokenInUrl() {
        Context c = RuntimeEnvironment.getApplication();
        Config.setImageBase(c, "http://xg-2.frp.one:47154/sk-test/v1");
        Config.setImageKey(c, "");
        Config.setImageModel(c, "counterfeit-v3");
        Config.setImageEnabled(c, true);
        Config.markImageConfigured(c);
        assertTrue(Config.isImageConfigured(c));
        assertEquals("", Config.getImageKey(c));
    }
}
