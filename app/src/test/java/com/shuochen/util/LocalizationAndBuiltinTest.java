package com.shuochen.util;

import android.content.Context;
import android.content.res.Configuration;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class LocalizationAndBuiltinTest {

    private Context c;

    @Before public void setUp() { c = RuntimeEnvironment.getApplication(); }

    @Test public void languagePersistsAndValidates() {
        com.shuochen.util.Config.setLanguage(c, "en");
        assertEquals("en", com.shuochen.util.Config.getLanguage(c));
        com.shuochen.util.Config.setLanguage(c, "ja");
        assertEquals("ja", com.shuochen.util.Config.getLanguage(c));
        com.shuochen.util.Config.setLanguage(c, "zh-TW");
        assertEquals("zh-TW", com.shuochen.util.Config.getLanguage(c));
        com.shuochen.util.Config.setLanguage(c, "not-a-language");
        assertEquals("zh-CN", com.shuochen.util.Config.getLanguage(c));
    }

    @Test public void everyLanguageActuallyResolvesItsOwnResources() {
        assertEquals("Settings", localized(Locale.ENGLISH).getString(com.shuochen.R.string.settings));
        assertEquals("設定", localized(Locale.JAPANESE).getString(com.shuochen.R.string.settings));
        assertEquals("設定", localized(Locale.TRADITIONAL_CHINESE).getString(com.shuochen.R.string.settings));
        assertEquals("设置", localized(Locale.SIMPLIFIED_CHINESE).getString(com.shuochen.R.string.settings));
        assertEquals("Plugin Market", localized(Locale.ENGLISH).getString(com.shuochen.R.string.plaza_skill_title));
        assertEquals("Language", localized(Locale.ENGLISH).getString(com.shuochen.R.string.settings_language));
    }

    private Context localized(Locale locale) {
        Configuration cfg = new Configuration(c.getResources().getConfiguration());
        cfg.setLocale(locale);
        cfg.setLayoutDirection(locale);
        return c.createConfigurationContext(cfg);
    }

    @Test public void builtinSkillNamesFollowTheSelectedLanguage() {
        com.shuochen.util.Config.setLanguage(c, "en");
        assertEquals("Code Review", findBuiltin("code-review").name);
        com.shuochen.util.Config.setLanguage(c, "ja");
        assertEquals("コードレビュー", findBuiltin("code-review").name);
        com.shuochen.util.Config.setLanguage(c, "zh-TW");
        assertEquals("程式碼審查", findBuiltin("code-review").name);
        com.shuochen.util.Config.setLanguage(c, "zh-CN");
        assertEquals("代码审查", findBuiltin("code-review").name);
    }

    private PlazaStore.Item findBuiltin(String id) {
        for (PlazaStore.Item it : BuiltinSkills.list(c)) if (id.equals(it.id)) return it;
        throw new AssertionError("missing builtin " + id);
    }

    @Test public void builtinSkillsAlwaysAvailableAndUsable() {
        List<PlazaStore.Item> list = BuiltinSkills.list(c);
        assertEquals(80, list.size());
        boolean hasEye = false, hasGithub = false, hasTerminal = false, hasPet = false;
        PlazaStore.Item codeReview = null;
        Set<String> ids = new HashSet<>();
        Set<String> prompts = new HashSet<>();
        for (PlazaStore.Item it : list) {
            assertTrue("插件 id 不能重复: " + it.id, ids.add(it.id));
            assertTrue("插件提示词不能重复: " + it.id, prompts.add(it.prompt));
            assertTrue("插件提示词太短: " + it.id, it.prompt.length() > 200);
            if ("screen-reader".equals(it.id)) hasEye = true;
            if ("github-repo".equals(it.id)) hasGithub = true;
            if ("terminal-pro".equals(it.id)) hasTerminal = true;
            if ("deepseek-pet".equals(it.id)) hasPet = true;
            if ("code-review".equals(it.id)) codeReview = it;
            assertFalse(it.name.isEmpty());
            assertFalse(it.prompt.isEmpty());
        }
        assertTrue(hasEye);
        assertTrue(hasGithub);
        assertTrue(hasTerminal);
        assertTrue("必须默认带宠物插件", hasPet);
        assertNotNull(codeReview);

        PlazaStore.disableSkill(c, "code-review");
        assertTrue(PlazaStore.toggleSkill(c, codeReview));
        String prompt = PlazaStore.buildSystemPrompt(c);
        assertTrue(prompt.contains("【技能·code-review】"));
        assertTrue(prompt.contains(codeReview.prompt.substring(0, Math.min(10, codeReview.prompt.length()))));
        assertFalse(PlazaStore.toggleSkill(c, codeReview));
        assertFalse(PlazaStore.buildSystemPrompt(c).contains("【技能·code-review】"));
    }
}
