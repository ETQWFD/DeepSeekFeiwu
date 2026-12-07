package com.shuochen.util;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * 轻量 PPTX 生成器：不依赖 Apache POI，直接写 OOXML。
 * 支持封面 + 多张「标题 + 要点」内容页，16:9，中文字体，适合手机端真实产出可打开的 .pptx。
 */
public final class PptxWriter {

    private static final String NS = "xmlns:a=\"http://schemas.openxmlformats.org/drawingml/2006/main\" "
            + "xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\" "
            + "xmlns:p=\"http://schemas.openxmlformats.org/presentationml/2006/main\"";

    private PptxWriter() {}

    public static File write(File out, JsonObject deck) throws Exception {
        String title = str(deck, "title", "未命名演示");
        String subtitle = str(deck, "subtitle", "");
        String author = str(deck, "author", "deepseek_废物");
        JsonArray slides = deck.has("slides") && deck.get("slides").isJsonArray()
                ? deck.getAsJsonArray("slides") : new JsonArray();
        if (slides.size() == 0) {
            JsonObject s = new JsonObject();
            s.addProperty("title", "目录");
            JsonArray b = new JsonArray();
            b.add("要点一");
            b.add("要点二");
            s.add("bullets", b);
            slides.add(s);
        }
        File parent = out.getParentFile();
        if (parent != null) parent.mkdirs();

        List<String> entries = new ArrayList<>();
        List<byte[]> bodies = new ArrayList<>();
        add(entries, bodies, "[Content_Types].xml", contentTypes(slides.size()));
        add(entries, bodies, "_rels/.rels", rootRels());
        add(entries, bodies, "docProps/core.xml", core(title, author));
        add(entries, bodies, "docProps/app.xml", app());
        add(entries, bodies, "ppt/presentation.xml", presentation(slides.size()));
        add(entries, bodies, "ppt/_rels/presentation.xml.rels", presentationRels(slides.size()));
        add(entries, bodies, "ppt/slideMasters/slideMaster1.xml", master());
        add(entries, bodies, "ppt/slideMasters/_rels/slideMaster1.xml.rels", masterRels());
        add(entries, bodies, "ppt/slideLayouts/slideLayout1.xml", layout());
        add(entries, bodies, "ppt/slideLayouts/_rels/slideLayout1.xml.rels", layoutRels());
        add(entries, bodies, "ppt/theme/theme1.xml", theme());
        add(entries, bodies, "ppt/slides/slide1.xml", coverSlide(title, subtitle));
        add(entries, bodies, "ppt/slides/_rels/slide1.xml.rels", slideRels());
        for (int i = 0; i < slides.size(); i++) {
            JsonObject s = slides.get(i).getAsJsonObject();
            add(entries, bodies, "ppt/slides/slide" + (i + 2) + ".xml", contentSlide(i + 2, s));
            add(entries, bodies, "ppt/slides/_rels/slide" + (i + 2) + ".xml.rels", slideRels());
        }

        try (ZipOutputStream z = new ZipOutputStream(new FileOutputStream(out))) {
            for (int i = 0; i < entries.size(); i++) {
                ZipEntry e = new ZipEntry(entries.get(i));
                z.putNextEntry(e);
                z.write(bodies.get(i));
                z.closeEntry();
            }
        }
        return out;
    }

    private static void add(List<String> names, List<byte[]> bodies, String name, String xml) {
        names.add(name);
        bodies.add(xml.getBytes(StandardCharsets.UTF_8));
    }

    private static String str(JsonObject o, String k, String def) {
        return o != null && o.has(k) && !o.get(k).isJsonNull() ? o.get(k).getAsString() : def;
    }

    private static String esc(String s) {
        if (s == null) return "";
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
                .replace("\"", "&quot;").replace("'", "&apos;");
    }

    private static String contentTypes(int n) {
        StringBuilder s = new StringBuilder("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
                + "<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\">"
                + "<Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/>"
                + "<Default Extension=\"xml\" ContentType=\"application/xml\"/>"
                + "<Override PartName=\"/ppt/presentation.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.presentationml.presentation.main+xml\"/>"
                + "<Override PartName=\"/ppt/slideMasters/slideMaster1.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.presentationml.slideMaster+xml\"/>"
                + "<Override PartName=\"/ppt/slideLayouts/slideLayout1.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.presentationml.slideLayout+xml\"/>"
                + "<Override PartName=\"/ppt/theme/theme1.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.theme+xml\"/>"
                + "<Override PartName=\"/docProps/core.xml\" ContentType=\"application/vnd.openxmlformats-package.core-properties+xml\"/>"
                + "<Override PartName=\"/docProps/app.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.extended-properties+xml\"/>");
        for (int i = 1; i <= n + 1; i++) {
            s.append("<Override PartName=\"/ppt/slides/slide").append(i)
                    .append(".xml\" ContentType=\"application/vnd.openxmlformats-officedocument.presentationml.slide+xml\"/>");
        }
        return s.append("</Types>").toString();
    }

    private static String rootRels() {
        return "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
                + "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">"
                + "<Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument\" Target=\"ppt/presentation.xml\"/>"
                + "<Relationship Id=\"rId2\" Type=\"http://schemas.openxmlformats.org/package/2006/relationships/metadata/core-properties\" Target=\"docProps/core.xml\"/>"
                + "<Relationship Id=\"rId3\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/extended-properties\" Target=\"docProps/app.xml\"/>"
                + "</Relationships>";
    }

    private static String core(String title, String author) {
        String now = "2026-01-01T00:00:00Z";
        return "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
                + "<cp:coreProperties xmlns:cp=\"http://schemas.openxmlformats.org/package/2006/metadata/core-properties\" "
                + "xmlns:dc=\"http://purl.org/dc/elements/1.1/\" xmlns:dcterms=\"http://purl.org/dc/terms/\" "
                + "xmlns:dcmitype=\"http://purl.org/dc/dcmitype/\" xmlns:xsi=\"http://www.w3.org/2001/XMLSchema-instance\">"
                + "<dc:title>" + esc(title) + "</dc:title><dc:creator>" + esc(author) + "</dc:creator>"
                + "<cp:lastModifiedBy>" + esc(author) + "</cp:lastModifiedBy>"
                + "<dcterms:created xsi:type=\"dcterms:W3CDTF\">" + now + "</dcterms:created>"
                + "<dcterms:modified xsi:type=\"dcterms:W3CDTF\">" + now + "</dcterms:modified>"
                + "</cp:coreProperties>";
    }

    private static String app() {
        return "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
                + "<Properties xmlns=\"http://schemas.openxmlformats.org/officeDocument/2006/extended-properties\" "
                + "xmlns:vt=\"http://schemas.openxmlformats.org/officeDocument/2006/docPropsVTypes\">"
                + "<Application>deepseek_废物</Application><PresentationFormat>宽屏</PresentationFormat>"
                + "</Properties>";
    }

    private static String presentation(int n) {
        StringBuilder ids = new StringBuilder();
        for (int i = 1; i <= n + 1; i++) ids.append("<p:sldId id=\"").append(255 + i).append("\" r:id=\"rId").append(i + 1).append("\"/>");
        return "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
                + "<p:presentation " + NS + " saveSubsetFonts=\"1\">"
                + "<p:sldMasterIdLst><p:sldMasterId id=\"2147483648\" r:id=\"rId1\"/></p:sldMasterIdLst>"
                + "<p:sldIdLst>" + ids + "</p:sldIdLst>"
                + "<p:sldSz cx=\"12192000\" cy=\"6858000\" type=\"screen16x9\"/>"
                + "<p:notesSz cx=\"6858000\" cy=\"9144000\"/>"
                + "</p:presentation>";
    }

    private static String presentationRels(int n) {
        StringBuilder s = new StringBuilder("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
                + "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">"
                + "<Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/slideMaster\" Target=\"slideMasters/slideMaster1.xml\"/>");
        for (int i = 1; i <= n + 1; i++) {
            s.append("<Relationship Id=\"rId").append(i + 1)
                    .append("\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/slide\" Target=\"slides/slide")
                    .append(i).append(".xml\"/>");
        }
        return s.append("</Relationships>").toString();
    }

    private static String master() {
        return "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
                + "<p:sldMaster " + NS + "><p:cSld><p:bg><p:bgPr><a:solidFill><a:srgbClr val=\"FFFFFF\"/></a:solidFill><a:effectLst/></p:bgPr></p:bg>"
                + "<p:spTree><p:nvGrpSpPr><p:cNvPr id=\"1\" name=\"\"/><p:cNvGrpSpPr/><p:nvPr/></p:nvGrpSpPr><p:grpSpPr/>"
                + "<p:sp><p:nvSpPr><p:cNvPr id=\"2\" name=\"Title Placeholder\"/><p:cNvSpPr><a:spLocks noGrp=\"1\"/></p:cNvSpPr><p:nvPr><p:ph type=\"title\" idx=\"1\"/></p:nvPr></p:nvSpPr>"
                + "<p:spPr/><p:txBody><a:bodyPr/><a:lstStyle/><a:p><a:endParaRPr lang=\"zh-CN\"/></a:p></p:txBody></p:sp>"
                + "</p:spTree></p:cSld>"
                + "<p:clrMap bg1=\"lt1\" tx1=\"dk1\" bg2=\"lt2\" tx2=\"dk2\" accent1=\"accent1\" accent2=\"accent2\" accent3=\"accent3\" accent4=\"accent4\" accent5=\"accent5\" accent6=\"accent6\" hlink=\"hlink\" folHlink=\"folHlink\"/>"
                + "<p:sldLayoutIdLst><p:sldLayoutId id=\"2147483649\" r:id=\"rId1\"/></p:sldLayoutIdLst>"
                + "<p:txStyles><p:titleStyle><a:lvl1pPr><a:defRPr sz=\"3200\" b=\"1\"><a:solidFill><a:srgbClr val=\"1B2333\"/></a:solidFill><a:latin typeface=\"Microsoft YaHei\"/><a:ea typeface=\"Microsoft YaHei\"/></a:defRPr></a:lvl1pPr></p:titleStyle>"
                + "<p:bodyStyle><a:lvl1pPr><a:defRPr sz=\"1800\"><a:solidFill><a:srgbClr val=\"3B465C\"/></a:solidFill><a:latin typeface=\"Microsoft YaHei\"/><a:ea typeface=\"Microsoft YaHei\"/></a:defRPr></a:lvl1pPr></p:bodyStyle>"
                + "<p:otherStyle><a:lvl1pPr><a:defRPr sz=\"1800\"/></a:lvl1pPr></p:otherStyle></p:txStyles>"
                + "</p:sldMaster>";
    }

    private static String masterRels() {
        return "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
                + "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">"
                + "<Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/slideLayout\" Target=\"../slideLayouts/slideLayout1.xml\"/>"
                + "<Relationship Id=\"rId2\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/theme\" Target=\"../theme/theme1.xml\"/>"
                + "</Relationships>";
    }

    private static String layout() {
        return "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
                + "<p:sldLayout " + NS + " type=\"titleOnly\" preserve=\"1\">"
                + "<p:cSld name=\"Title Only\"><p:spTree><p:nvGrpSpPr><p:cNvPr id=\"1\" name=\"\"/><p:cNvGrpSpPr/><p:nvPr/></p:nvGrpSpPr><p:grpSpPr/>"
                + "<p:sp><p:nvSpPr><p:cNvPr id=\"2\" name=\"Title 1\"/><p:cNvSpPr><a:spLocks noGrp=\"1\"/></p:cNvSpPr><p:nvPr><p:ph type=\"title\"/></p:nvPr></p:nvSpPr>"
                + "<p:spPr/><p:txBody><a:bodyPr/><a:lstStyle/><a:p><a:endParaRPr lang=\"zh-CN\"/></a:p></p:txBody></p:sp>"
                + "</p:spTree></p:cSld><p:clrMapOvr><a:masterClrMapping/></p:clrMapOvr></p:sldLayout>";
    }

    private static String layoutRels() {
        return "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
                + "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">"
                + "<Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/slideMaster\" Target=\"../slideMasters/slideMaster1.xml\"/>"
                + "</Relationships>";
    }

    private static String theme() {
        return "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
                + "<a:theme xmlns:a=\"http://schemas.openxmlformats.org/drawingml/2006/main\" name=\"DeepSeekFeiwu\">"
                + "<a:themeElements><a:clrScheme name=\"Feiwu\">"
                + "<a:dk1><a:srgbClr val=\"1B2333\"/></a:dk1><a:lt1><a:srgbClr val=\"FFFFFF\"/></a:lt1>"
                + "<a:dk2><a:srgbClr val=\"2F7CF6\"/></a:dk2><a:lt2><a:srgbClr val=\"EEF3FB\"/></a:lt2>"
                + "<a:accent1><a:srgbClr val=\"2F7CF6\"/></a:accent1><a:accent2><a:srgbClr val=\"66A3FF\"/></a:accent2>"
                + "<a:accent3><a:srgbClr val=\"24B47E\"/></a:accent3><a:accent4><a:srgbClr val=\"F0B429\"/></a:accent4>"
                + "<a:accent5><a:srgbClr val=\"8A6CF6\"/></a:accent5><a:accent6><a:srgbClr val=\"E45C7B\"/></a:accent6>"
                + "<a:hlink><a:srgbClr val=\"2F7CF6\"/></a:hlink><a:folHlink><a:srgbClr val=\"8A6CF6\"/></a:folHlink>"
                + "</a:clrScheme><a:fontScheme name=\"Feiwu\"><a:majorFont><a:latin typeface=\"Microsoft YaHei\"/><a:ea typeface=\"Microsoft YaHei\"/><a:cs typeface=\"\"/></a:majorFont>"
                + "<a:minorFont><a:latin typeface=\"Microsoft YaHei\"/><a:ea typeface=\"Microsoft YaHei\"/><a:cs typeface=\"\"/></a:minorFont></a:fontScheme>"
                + "<a:fmtScheme name=\"Feiwu\"><a:fillStyleLst><a:solidFill><a:srgbClr val=\"2F7CF6\"/></a:solidFill><a:solidFill><a:srgbClr val=\"1B2333\"/></a:solidFill><a:solidFill><a:srgbClr val=\"EEF3FB\"/></a:solidFill></a:fillStyleLst>"
                + "<a:lnStyleLst><a:ln w=\"9525\" cap=\"flat\" cmpd=\"sng\" algn=\"ctr\"><a:solidFill><a:srgbClr val=\"2F7CF6\"/></a:solidFill></a:ln><a:ln w=\"25400\" cap=\"flat\" cmpd=\"sng\" algn=\"ctr\"><a:solidFill><a:srgbClr val=\"1B2333\"/></a:solidFill></a:ln><a:ln w=\"38100\" cap=\"flat\" cmpd=\"sng\" algn=\"ctr\"><a:solidFill><a:srgbClr val=\"98A2B4\"/></a:solidFill></a:ln></a:lnStyleLst>"
                + "<a:effectStyleLst><a:effectStyle><a:effectLst/></a:effectStyle><a:effectStyle><a:effectLst/></a:effectStyle><a:effectStyle><a:effectLst/></a:effectStyle></a:effectStyleLst>"
                + "<a:bgFillStyleLst><a:solidFill><a:srgbClr val=\"FFFFFF\"/></a:solidFill><a:solidFill><a:srgbClr val=\"F7FAFF\"/></a:solidFill><a:solidFill><a:srgbClr val=\"EEF3FB\"/></a:solidFill></a:bgFillStyleLst></a:fmtScheme>"
                + "</a:themeElements></a:theme>";
    }

    private static String slideRels() {
        return "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
                + "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">"
                + "<Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/slideLayout\" Target=\"../slideLayouts/slideLayout1.xml\"/>"
                + "</Relationships>";
    }

    private static String textBox(int id, String name, long x, long y, long cx, long cy, String text, int sz, boolean bold, String color) {
        return "<p:sp><p:nvSpPr><p:cNvPr id=\"" + id + "\" name=\"" + name + "\"/><p:cNvSpPr txBox=\"1\"/><p:nvPr/></p:nvSpPr>"
                + "<p:spPr><a:xfrm><a:off x=\"" + x + "\" y=\"" + y + "\"/><a:ext cx=\"" + cx + "\" cy=\"" + cy + "\"/></a:xfrm></p:spPr>"
                + "<p:txBody><a:bodyPr wrap=\"square\" lIns=\"0\" tIns=\"0\" rIns=\"0\" bIns=\"0\"><a:normAutofit/></a:bodyPr><a:lstStyle/>"
                + "<a:p><a:pPr algn=\"l\"/><a:r><a:rPr lang=\"zh-CN\" sz=\"" + sz + "\" b=\"" + (bold ? "1" : "0") + "\">"
                + "<a:solidFill><a:srgbClr val=\"" + color + "\"/></a:solidFill><a:latin typeface=\"Microsoft YaHei\"/><a:ea typeface=\"Microsoft YaHei\"/></a:rPr>"
                + "<a:t>" + esc(text) + "</a:t></a:r></a:p></p:txBody></p:sp>";
    }

    private static String coverSlide(String title, String subtitle) {
        return "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
                + "<p:sld " + NS + "><p:cSld><p:bg><p:bgPr><a:gradFill rotWithShape=\"1\"><a:gsLst>"
                + "<a:gs pos=\"0\"><a:srgbClr val=\"0E2C5E\"/></a:gs><a:gs pos=\"100000\"><a:srgbClr val=\"2F7CF6\"/></a:gs>"
                + "</a:gsLst><a:lin ang=\"2700000\" scaled=\"1\"/></a:gradFill><a:effectLst/></p:bgPr></p:bg>"
                + "<p:spTree><p:nvGrpSpPr><p:cNvPr id=\"1\" name=\"\"/><p:cNvGrpSpPr/><p:nvPr/></p:nvGrpSpPr><p:grpSpPr/>"
                + textBox(2, "Title", 762000, 2286000, 10668000, 1600200, title, 4400, true, "FFFFFF")
                + textBox(3, "Accent", 762000, 3900000, 1200000, 60000, "", 1000, false, "66A3FF")
                + textBox(4, "Subtitle", 762000, 4100000, 9906000, 1000000, subtitle == null ? "" : subtitle, 2000, false, "DCE8FF")
                + textBox(5, "Brand", 762000, 5900000, 6000000, 400000, "deepseek_废物 · AI 生成", 1200, false, "A9C6FF")
                + "</p:spTree></p:cSld><p:clrMapOvr><a:masterClrMapping/></p:clrMapOvr></p:sld>";
    }

    private static String contentSlide(int pageNo, JsonObject s) {
        String title = str(s, "title", "第 " + (pageNo - 1) + " 页");
        StringBuilder body = new StringBuilder();
        JsonArray bullets = s.has("bullets") && s.get("bullets").isJsonArray() ? s.getAsJsonArray("bullets") : new JsonArray();
        int y = 1900000;
        int id = 10;
        for (JsonElement e : bullets) {
            String line = e.isJsonPrimitive() ? e.getAsString() : e.toString();
            body.append(textBox(id++, "Bullet", 900000, y, 10400000, 640000, "•  " + line, 1800, false, "3B465C"));
            y += 660000;
            if (y > 5900000) break;
        }
        if (bullets.size() == 0) {
            body.append(textBox(10, "Bullet", 900000, 2100000, 10400000, 700000, "（本页内容待补充）", 1800, false, "98A2B4"));
        }
        return "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
                + "<p:sld " + NS + "><p:cSld><p:bg><p:bgPr><a:solidFill><a:srgbClr val=\"F7FAFF\"/></a:solidFill><a:effectLst/></p:bgPr></p:bg>"
                + "<p:spTree><p:nvGrpSpPr><p:cNvPr id=\"1\" name=\"\"/><p:cNvGrpSpPr/><p:nvPr/></p:nvGrpSpPr><p:grpSpPr/>"
                + textBox(3, "Title", 900000, 500000, 10400000, 900000, title, 3000, true, "1B2333")
                + textBox(4, "Page", 10800000, 6250000, 900000, 300000, String.valueOf(pageNo - 1), 1100, false, "98A2B4")
                + body
                + "</p:spTree></p:cSld><p:clrMapOvr><a:masterClrMapping/></p:clrMapOvr></p:sld>";
    }
}
