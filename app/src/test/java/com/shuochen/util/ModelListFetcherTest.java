package com.shuochen.util;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.List;

public class ModelListFetcherTest {
    @Test public void parsesOpenAiData() {
        List<String> m = ModelListFetcher.parse("{\"data\":[{\"id\":\"deepseek-chat\"},{\"id\":\"deepseek-reasoner\"}]}");
        assertEquals(2, m.size());
        assertEquals("deepseek-chat", m.get(0));
    }

    @Test public void parsesModelsArrayAndStrings() {
        List<String> m = ModelListFetcher.parse("{\"models\":[\"qwen-max\",{\"name\":\"glm-4\"}]}");
        assertEquals(2, m.size());
        assertTrue(m.contains("qwen-max"));
        assertTrue(m.contains("glm-4"));
    }

    @Test public void normalizesModelsUrl() {
        assertEquals("https://api.deepseek.com/v1/models", ModelListFetcher.modelsUrl("https://api.deepseek.com/v1/chat/completions"));
        assertEquals("https://api.openai.com/v1/models", ModelListFetcher.modelsUrl("api.openai.com/v1"));
    }
}
