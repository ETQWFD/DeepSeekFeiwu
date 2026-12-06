package com.shuochen.local;

import android.content.Context;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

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

/** 验证工具清单已精简：被移除的低价值工具不再出现，核心工具仍在。 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class ToolsListTest {

    private Set<String> loadNames() throws Exception {
        Context c = RuntimeEnvironment.getApplication();
        Set<String> names = new HashSet<>();
        try (InputStream in = c.getResources().openRawResource(com.shuochen.R.raw.tools)) {
            byte[] buf = new byte[in.available()];
            int off = 0;
            while (off < buf.length) {
                int n = in.read(buf, off, buf.length - off);
                if (n < 0) break;
                off += n;
            }
            JsonArray arr = JsonParser.parseString(new String(buf, 0, off, StandardCharsets.UTF_8)).getAsJsonArray();
            for (JsonElement e : arr) {
                JsonObject fn = e.getAsJsonObject().getAsJsonObject("function");
                names.add(fn.get("name").getAsString());
            }
        }
        return names;
    }

    @Test public void removedTools_areGone() throws Exception {
        Set<String> names = loadNames();
        String[] removed = {
                "random_number", "random_float", "random_string", "random_choice",
                "hash_text", "sha3_hash", "hmac_sign", "hex_encode", "hex_decode", "rot13",
                "unicode_escape", "unicode_unescape",
                "file_to_base64", "base64_to_file", "hash_file",
                "gcd_lcm", "is_prime", "factorial", "clamp", "percentage", "currency_format",
                "count_substring", "split_text", "repeat_text", "truncate_text", "sort_lines", "text_transform",
                "find_all_matches", "extract_numbers", "extract_emails", "extract_phones", "extract_urls",
                "date_convert", "date_add", "days_between", "timestamp_now",
                "create_csv", "create_excel", "create_docx", "create_ppt"
        };
        for (String n : removed) {
            assertFalse("应已移除: " + n, names.contains(n));
        }
    }

    @Test public void coreTools_remain() throws Exception {
        Set<String> names = loadNames();
        String[] core = {
                "write_file", "read_file", "edit_file", "list_files", "workspace_shell", "termux_shell",
                "generate_image", "local_image", "image_canvas", "image_draw", "image_done",
                "get_tools", "calculate", "get_time", "ask_user", "fetch_url_text",
                "memory_add", "memory_get", "memory_update", "knowledge_add", "knowledge_get", "knowledge_update",
                "get_location", "nearby_food", "recipe_search", "food_nutrition", "phone_control",
                "search_place", "route_plan", "map_image", "navigate_to", "weather", "web_search", "github_api", "pet_control",
                "svg_create", "html_preview", "python_run", "code_preview"
        };
        for (String n : core) {
            assertTrue("核心工具应保留: " + n, names.contains(n));
        }
        assertEquals("工具清单应与当前版本一致", 64, names.size());
    }
}
