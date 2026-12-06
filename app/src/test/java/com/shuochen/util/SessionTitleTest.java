package com.shuochen.util;

import org.junit.Test;
import static org.junit.Assert.*;

public class SessionTitleTest {
    @Test public void policeStation() {
        assertEquals("最近的公安局", SessionTitle.suggest("你好，帮我查看一下离我最近的公安局，谢谢，以及它的维度"));
    }
    @Test public void food() {
        assertEquals("附近美食", SessionTitle.suggest("帮我扫描周围的美食店"));
    }
    @Test public void image() {
        assertEquals("图片生成", SessionTitle.suggest("给我生成一张梅州夜景海报"));
    }
    @Test public void importData() {
        assertEquals("数据导入", SessionTitle.suggest("导入网页版 DeepSeek 对话 zip"));
    }
    @Test public void empty() {
        assertEquals("新对话", SessionTitle.suggest("   "));
    }
}
