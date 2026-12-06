package com.shuochen.util;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import org.junit.Test;

import java.io.File;
import java.util.zip.ZipFile;

import static org.junit.Assert.*;

public class PptxWriterTest {
    @Test public void writesValidPptxWithSlides() throws Exception {
        JsonObject deck = new JsonObject();
        deck.addProperty("title", "DeepSeek飞物 测试演示");
        deck.addProperty("subtitle", "真实 PPTX 生成验证");
        JsonArray slides = new JsonArray();
        for (int i = 1; i <= 3; i++) {
            JsonObject s = new JsonObject();
            s.addProperty("title", "第 " + i + " 部分");
            JsonArray b = new JsonArray();
            b.add("这是第 " + i + " 页的第一个要点");
            b.add("数据来自真实工具结果，不编造");
            b.add("可被 PowerPoint / WPS / LibreOffice 打开");
            s.add("bullets", b);
            slides.add(s);
        }
        deck.add("slides", slides);
        File out = new File(System.getProperty("java.io.tmpdir"), "deepseek_ppt_test.pptx");
        PptxWriter.write(out, deck);
        assertTrue(out.exists());
        assertTrue(out.length() > 8000);
        try (ZipFile z = new ZipFile(out)) {
            assertNotNull(z.getEntry("[Content_Types].xml"));
            assertNotNull(z.getEntry("ppt/presentation.xml"));
            assertNotNull(z.getEntry("ppt/slides/slide1.xml"));
            assertNotNull(z.getEntry("ppt/slides/slide4.xml"));
        }
    }
}
