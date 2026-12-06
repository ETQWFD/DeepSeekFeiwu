package com.shuochen.util;

import android.content.Context;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonParser;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.Set;

import static org.junit.Assert.*;

/** 验证工具分组与 tools.json 完全一致，以及分组总开关与单工具开关互不干扰。 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class ToolGroupTest {

    private Context c;

    @Before public void setUp() {
        c = RuntimeEnvironment.getApplication();
        for (ToolGroups.Group g : ToolGroups.GROUPS) com.shuochen.util.Config.setGroupDisabled(c, g.id, false);
        for (ToolGroups.Group g : ToolGroups.GROUPS) for (String t : g.tools) com.shuochen.util.Config.setToolDisabled(c, t, false);
    }

    private Set<String> toolNames() throws Exception {
        Set<String> names = new HashSet<>();
        try (InputStream in = c.getResources().openRawResource(com.shuochen.R.raw.tools)) {
            byte[] buf = new byte[in.available()];
            int off = 0, n;
            while ((n = in.read(buf, off, buf.length - off)) > 0) off += n;
            JsonArray arr = JsonParser.parseString(new String(buf, 0, off, StandardCharsets.UTF_8)).getAsJsonArray();
            for (JsonElement e : arr) {
                names.add(e.getAsJsonObject().getAsJsonObject("function").get("name").getAsString());
            }
        }
        return names;
    }

    @Test public void groups_coverAllTools_withoutOverlap() throws Exception {
        Set<String> tools = toolNames();
        Set<String> seen = new HashSet<>();
        for (ToolGroups.Group g : ToolGroups.GROUPS) {
            for (String t : g.tools) {
                assertTrue("分组内工具重复: " + t, seen.add(t));
                assertEquals("工具分组映射: " + t, g.id, ToolGroups.groupOf(t));
                assertTrue("分组包含不存在的工具: " + t, tools.contains(t));
            }
        }
        assertEquals("每个工具都必须恰好属于一个分组", tools.size(), seen.size());
        for (String t : tools) assertNotNull("工具未分组: " + t, ToolGroups.groupOf(t));
    }

    @Test public void groupDisabled_disablesAllToolsInGroup() {
        assertFalse(com.shuochen.util.Config.isToolDisabled(c, "write_file"));
        com.shuochen.util.Config.setGroupDisabled(c, "file", true);
        // isToolDisabled 含分组判断 → 整组工具都视为禁用
        assertTrue("分组关闭后组内工具应禁用", com.shuochen.util.Config.isToolDisabled(c, "write_file"));
        assertTrue(com.shuochen.util.Config.isToolDisabled(c, "read_file"));
        // 组外工具不受影响
        assertFalse(com.shuochen.util.Config.isToolDisabled(c, "workspace_shell"));
        // 自身状态仍独立（用 BySelf 读）
        assertFalse(com.shuochen.util.Config.isToolDisabledBySelf(c, "write_file"));
    }

    @Test public void groupSwitch_doesNotClearIndividualToolState() {
        // 先单独关掉组内一个工具
        com.shuochen.util.Config.setToolDisabled(c, "read_file", true);
        assertTrue(com.shuochen.util.Config.isToolDisabledBySelf(c, "read_file"));

        // 关闭整组再打开
        com.shuochen.util.Config.setGroupDisabled(c, "file", true);
        com.shuochen.util.Config.setGroupDisabled(c, "file", false);

        // 重新打开后，之前的单独关闭状态仍在
        assertTrue("分组开关不应清除单工具设置", com.shuochen.util.Config.isToolDisabledBySelf(c, "read_file"));
        assertTrue(com.shuochen.util.Config.isToolDisabled(c, "read_file"));
        // 其它工具恢复正常
        assertFalse(com.shuochen.util.Config.isToolDisabled(c, "write_file"));
    }

    @Test public void unknownTool_isNeverDisabled() {
        assertNull(ToolGroups.groupOf("not_exist_tool"));
        assertFalse(com.shuochen.util.Config.isToolDisabled(c, "not_exist_tool"));
    }
}
