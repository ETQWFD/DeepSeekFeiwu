package com.shuochen.local;

import org.junit.Test;
import static org.junit.Assert.*;

/** 生图比例/提示词清理的纯逻辑校验，防止“用户说几比几却出方图”。 */
public class ImageGenUtilTest {
    @Test public void ratioParsing() {
        assertEquals("16:9", ImageGenUtil.normalizeRatio("16:9"));
        assertEquals("16:9", ImageGenUtil.normalizeRatio("16比9"));
        assertEquals("9:16", ImageGenUtil.normalizeRatio("9：16"));
        assertEquals("3:2", ImageGenUtil.normalizeRatio("6:4"));
        assertEquals("16:9", ImageGenUtil.guessRatio("帮我生成一张16比9的小鸟横图"));
        assertEquals("9:16", ImageGenUtil.guessRatio("画一张竖版手机壁纸"));
        assertEquals("1:1", ImageGenUtil.guessRatio("帮我生成一张小鸟图片"));
    }

    @Test public void promptCleaning() {
        assertEquals("小鸟", ImageGenUtil.cleanPrompt("帮我生成一张小鸟图片"));
        assertEquals("清新自然的小鸟", ImageGenUtil.cleanPrompt("生成一张清新自然的小鸟图片"));
        assertEquals("一只猫", ImageGenUtil.cleanPrompt("帮我画一只猫"));
    }

    @Test public void imageIntent() {
        assertTrue(ImageGenUtil.isImageRequest("帮我生成张图片"));
        assertTrue(ImageGenUtil.isImageRequest("帮我生成张小鸟图片"));
        assertTrue(ImageGenUtil.isImageRequest("帮我生成图片"));
        assertTrue(ImageGenUtil.isImageRequest("生成一张16比9的小鸟横图"));
        assertFalse(ImageGenUtil.isImageRequest("怎么生成图片"));
        assertFalse(ImageGenUtil.isImageRequest("附近的地图"));
    }

    @Test public void cloudConfigRejectsChatModel() {
        assertNotNull(ImageGenUtil.cloudConfigProblem("https://api.deepseek.com/v1", "DeepSeek-V4.1-Flash"));
        assertNotNull(ImageGenUtil.cloudConfigProblem("https://x/v1/chat/completions", "gpt-image-1"));
        assertNull(ImageGenUtil.cloudConfigProblem("https://api.openai.com/v1", "gpt-image-1"));
    }

    @Test public void apiSizeMatchesRatio() {
        assertEquals("1280x720", ImageGenUtil.apiSize("16:9"));
        assertEquals("720x1280", ImageGenUtil.apiSize("9:16"));
        assertEquals("1024x1024", ImageGenUtil.apiSize("1:1"));
    }
}
