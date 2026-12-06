package com.shuochen.service;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Path;
import android.graphics.Rect;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;

import com.google.gson.JsonObject;

import java.util.List;
import java.util.Locale;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * “眼睛”/手机自动化依赖的无障碍服务：读取屏幕文字与控件，并在用户明确要求时
 * 执行点击、输入、滑动、打开 App 等动作。付款/转账/密码/验证码/提交订单等敏感
 * 文字默认拦截，需显式 allow_sensitive 才放行；屏幕内容只在本机处理。
 */
public class ScreenReaderService extends AccessibilityService {

    private static volatile ScreenReaderService INSTANCE;

    public static boolean isConnected() {
        return INSTANCE != null;
    }

    @Override
    public void onServiceConnected() {
        super.onServiceConnected();
        INSTANCE = this;
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        // 不需要实时处理事件，AI 调用 read_screen 时再按需读取
    }

    @Override
    public void onInterrupt() {
    }

    @Override
    public void onDestroy() {
        if (INSTANCE == this) INSTANCE = null;
        super.onDestroy();
    }

    /** 返回当前屏幕可读文本；服务未开启时给出明确引导。 */
    public static String readScreen() {
        ScreenReaderService s = INSTANCE;
        if (s == null) {
            return "无障碍服务未开启。请到 系统设置 → 无障碍 → 已下载的服务 → deepseek_feiwu_V5 眼睛，打开开关后再试。";
        }
        AccessibilityNodeInfo root = null;
        try {
            root = s.getRootInActiveWindow();
            if (root == null) return "当前没有可读取的窗口。";
            StringBuilder sb = new StringBuilder();
            sb.append("应用：").append(root.getPackageName() == null ? "未知" : root.getPackageName()).append('\n');
            collect(root, sb, 0);
            if (sb.length() > 14000) sb.setLength(14000);
            return sb.toString();
        } catch (Throwable t) {
            return "读取屏幕失败：" + (t.getMessage() == null ? t.getClass().getSimpleName() : t.getMessage());
        } finally {
            if (root != null) {
                try { root.recycle(); } catch (Throwable ignored) {}
            }
        }
    }

    /** 手机自动化统一入口：无障碍节点/手势 API 统一切到主线程执行，避免后台线程调用失败。 */
    public static String control(Context c, JsonObject a) {
        String act = a != null && a.has("action") ? a.get("action").getAsString() : "";
        if ("wait".equals(act)) {
            try {
                long ms = Math.max(200, Math.min(10000, a.has("seconds") ? (long) (a.get("seconds").getAsDouble() * 1000) : 1000));
                Thread.sleep(ms);
                return "已等待 " + ms + "ms";
            } catch (InterruptedException e) { Thread.currentThread().interrupt(); return "等待被中断"; }
        }
        if ("open_app".equals(act)) return openApp(c, a);
        if (Looper.myLooper() == Looper.getMainLooper()) return controlInternal(c, a);
        final String[] out = new String[1];
        final CountDownLatch latch = new CountDownLatch(1);
        new Handler(Looper.getMainLooper()).post(() -> {
            out[0] = controlInternal(c, a);
            latch.countDown();
        });
        try {
            if (!latch.await(15, TimeUnit.SECONDS)) return "手机操作超时，请重试";
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return "手机操作被中断";
        }
        return out[0] == null ? "手机操作失败" : out[0];
    }

    private static String controlInternal(Context c, JsonObject a) {
        ScreenReaderService s = INSTANCE;
        String action = a != null && a.has("action") ? a.get("action").getAsString() : "";
        if (s == null && !"open_app".equals(action)) {
            return "无障碍服务未开启。请到 系统设置 → 无障碍 → 已下载的服务 → deepseek_feiwu_V5 眼睛，打开开关后再试。";
        }
        try {
            switch (action) {
                case "read": return readScreen();
                case "open_app": return openApp(c, a);
                case "tap_text": return tapText(s, a);
                case "type_text": return typeText(s, a);
                case "click": return tapPoint(s, a);
                case "swipe": return swipe(s, a);
                case "scroll": return scroll(s, a);
                case "back": return global(s, AccessibilityService.GLOBAL_ACTION_BACK, "已返回");
                case "home": return global(s, AccessibilityService.GLOBAL_ACTION_HOME, "已回到桌面");
                case "recents": return global(s, AccessibilityService.GLOBAL_ACTION_RECENTS, "已打开最近任务");
                case "notifications": return global(s, AccessibilityService.GLOBAL_ACTION_NOTIFICATIONS, "已下拉通知栏");
                case "wait": {
                    long ms = Math.max(200, Math.min(10000, a.has("seconds") ? (long) (a.get("seconds").getAsDouble() * 1000) : 1000));
                    Thread.sleep(ms);
                    return "已等待 " + ms + "ms";
                }
                default: return "不支持的动作: " + action;
            }
        } catch (Throwable t) {
            return "操作失败：" + (t.getMessage() == null ? t.getClass().getSimpleName() : t.getMessage());
        }
    }

    private static boolean sensitive(String text) {
        if (text == null) return false;
        String t = text.replace(" ", "").toLowerCase(Locale.ROOT);
        for (String w : new String[]{"支付", "付款", "扣款", "转账", "密码", "验证码", "免密", "确认购买", "立即购买", "提交订单"}) {
            if (t.contains(w)) return true;
        }
        return false;
    }

    /** 当前前台窗口包名；无障碍未连接时返回空串，绝不猜。 */
    private static String foregroundPackage() {
        final ScreenReaderService s = INSTANCE;
        if (s == null) return "";
        if (Looper.myLooper() == Looper.getMainLooper()) {
            try {
                AccessibilityNodeInfo r = s.getRootInActiveWindow();
                String p = r == null ? "" : String.valueOf(r.getPackageName());
                if (r != null) r.recycle();
                return p == null ? "" : p;
            } catch (Throwable t) { return ""; }
        }
        final String[] out = new String[]{""};
        final CountDownLatch latch = new CountDownLatch(1);
        new Handler(Looper.getMainLooper()).post(() -> {
            try {
                AccessibilityNodeInfo r = s.getRootInActiveWindow();
                out[0] = r == null ? "" : String.valueOf(r.getPackageName());
                if (r != null) r.recycle();
            } catch (Throwable ignored) { }
            latch.countDown();
        });
        try { latch.await(2, TimeUnit.SECONDS); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
        return out[0] == null ? "" : out[0];
    }

    private static String openApp(Context c, JsonObject a) {
        String pkg = a.has("package") ? a.get("package").getAsString().trim() : "";
        String name = a.has("app_name") ? a.get("app_name").getAsString().trim() : "";
        if (pkg.isEmpty() && !name.isEmpty()) {
            String[][] map = {
                    {"美团", "com.sankuai.meituan"}, {"饿了么", "me.ele"}, {"淘宝", "com.taobao.taobao"},
                    {"支付宝", "com.eg.android.AlipayGphone"}, {"微信", "com.tencent.mm"},
                    {"大众点评", "com.dianping.v1"}, {"高德", "com.autonavi.minimap"},
                    {"百度地图", "com.baidu.BaiduMap"}, {"京东", "com.jingdong.app.mall"},
                    {"拼多多", "com.xunmeng.pinduoduo"}, {"抖音", "com.ss.android.ugc.aweme"},
                    {"QQ", "com.tencent.mobileqq"}
            };
            for (String[] m : map) if (name.contains(m[0]) || m[0].contains(name)) { pkg = m[1]; break; }
            if (pkg.isEmpty()) {
                PackageManager pm = c.getPackageManager();
                Intent main = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
                List<ResolveInfo> ris = pm.queryIntentActivities(main, 0);
                for (ResolveInfo ri : ris) {
                    String label = ri.loadLabel(pm).toString();
                    if (label.equalsIgnoreCase(name) || label.contains(name)) {
                        pkg = ri.activityInfo.packageName;
                        break;
                    }
                }
            }
        }
        if (pkg.isEmpty()) return "没有找到这个 App，请提供包名或更准确的应用名";
        Intent i = c.getPackageManager().getLaunchIntentForPackage(pkg);
        if (i == null) return "没有安装或无法启动：" + pkg;
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            c.startActivity(i);
        } catch (Throwable t) {
            return "启动失败：" + (t.getMessage() == null ? t.getClass().getSimpleName() : t.getMessage())
                    + "。请手动打开 " + (name.isEmpty() ? pkg : name);
        }
        // 真机（尤其华为）可能拦截后台启动：不能发完 Intent 就宣称“已打开”，
        // 必须等前台窗口真的切过去；否则 AI 会误报成功而用户仍停在原页面。
        String top = "";
        for (int n = 0; n < 8; n++) {
            android.os.SystemClock.sleep(250);
            top = foregroundPackage();
            if (pkg.equals(top)) {
                return "已打开 " + (name.isEmpty() ? pkg : name) + "（" + pkg + "），当前前台已是该应用";
            }
        }
        if (top.isEmpty()) {
            return "已发送打开 " + (name.isEmpty() ? pkg : name) + " 的请求，但无障碍未连接，无法确认前台是否切换。请用户看一眼屏幕；若没打开，请手动点开。";
        }
        return "未能确认打开 " + (name.isEmpty() ? pkg : name) + "：当前前台仍是 " + top
                + "。可能被系统“后台弹出界面”限制拦截，请用户手动打开，或在系统设置允许本应用后台弹出界面。";
    }

    private static String tapText(ScreenReaderService s, JsonObject a) {
        String text = a.has("text") ? a.get("text").getAsString() : "";
        if (text.trim().isEmpty()) return "缺少要点击的文字 text";
        boolean allow = a.has("allow_sensitive") && a.get("allow_sensitive").getAsBoolean();
        if (sensitive(text) && !allow) {
            return "已拦截：\"" + text + "\" 属于付款/密码/下单类敏感操作。请让用户明确确认后，再以 allow_sensitive=true 重试。";
        }
        AccessibilityNodeInfo root = s.getRootInActiveWindow();
        if (root == null) return "当前没有可操作的窗口";
        AccessibilityNodeInfo node = find(root, text, false, 0);
        if (node == null) { root.recycle(); return "屏幕上没有找到文字：" + text; }
        AccessibilityNodeInfo click = node;
        for (int i = 0; i < 6 && click != null; i++) {
            if (click.isClickable() && click.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                return "已点击：" + text;
            }
            click = click.getParent();
        }
        Rect r = new Rect();
        node.getBoundsInScreen(r);
        boolean ok = tap(s, r.centerX(), r.centerY());
        return ok ? "已点击（坐标）：" + text : "找到文字但点击失败：" + text;
    }

    private static String typeText(ScreenReaderService s, JsonObject a) {
        String text = a.has("text") ? a.get("text").getAsString() : "";
        AccessibilityNodeInfo root = s.getRootInActiveWindow();
        if (root == null) return "当前没有可操作的窗口";
        AccessibilityNodeInfo node = find(root, "", true, 0);
        if (node == null) node = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT);
        if (node == null) { root.recycle(); return "没有找到输入框，请先点击输入框"; }
        if (node.isPassword()) {
            return "已拦截：当前是密码输入框，AI 不能代填密码或支付密码，请用户自己输入。";
        }
        Bundle b = new Bundle();
        b.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text);
        boolean ok = node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, b);
        return ok ? "已输入：" + text : "输入失败，请先点击输入框后重试";
    }

    private static String tapPoint(ScreenReaderService s, JsonObject a) {
        if (!a.has("x") || !a.has("y")) return "缺少 x/y（0~1 相对坐标）";
        int w = s.getResources().getDisplayMetrics().widthPixels;
        int h = s.getResources().getDisplayMetrics().heightPixels;
        int x = (int) (Math.max(0, Math.min(1, a.get("x").getAsDouble())) * w);
        int y = (int) (Math.max(0, Math.min(1, a.get("y").getAsDouble())) * h);
        return tap(s, x, y) ? "已点击坐标 (" + x + "," + y + ")" : "点击失败";
    }

    private static String swipe(ScreenReaderService s, JsonObject a) {
        int w = s.getResources().getDisplayMetrics().widthPixels;
        int h = s.getResources().getDisplayMetrics().heightPixels;
        float x1 = (float) (Math.max(0, Math.min(1, a.has("x1") ? a.get("x1").getAsDouble() : 0.5)) * w);
        float y1 = (float) (Math.max(0, Math.min(1, a.has("y1") ? a.get("y1").getAsDouble() : 0.8)) * h);
        float x2 = (float) (Math.max(0, Math.min(1, a.has("x2") ? a.get("x2").getAsDouble() : 0.5)) * w);
        float y2 = (float) (Math.max(0, Math.min(1, a.has("y2") ? a.get("y2").getAsDouble() : 0.2)) * h);
        long dur = Math.max(80, Math.min(2000, a.has("duration_ms") ? a.get("duration_ms").getAsLong() : 300));
        return gesture(s, x1, y1, x2, y2, dur) ? "已滑动" : "滑动失败";
    }

    private static String scroll(ScreenReaderService s, JsonObject a) {
        boolean down = !a.has("direction") || !"up".equals(a.get("direction").getAsString());
        AccessibilityNodeInfo root = s.getRootInActiveWindow();
        if (root != null) {
            boolean ok = root.performAction(down
                    ? AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
                    : AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD);
            root.recycle();
            if (ok) return down ? "已向下滚动" : "已向上滚动";
        }
        int w = s.getResources().getDisplayMetrics().widthPixels;
        int h = s.getResources().getDisplayMetrics().heightPixels;
        return gesture(s, w * 0.5f, h * (down ? 0.75f : 0.25f), w * 0.5f, h * (down ? 0.25f : 0.75f), 300)
                ? (down ? "已向下滚动" : "已向上滚动") : "滚动失败";
    }

    private static String global(ScreenReaderService s, int action, String ok) {
        return s.performGlobalAction(action) ? ok : "系统动作执行失败";
    }

    private static boolean tap(ScreenReaderService s, float x, float y) {
        return gesture(s, x, y, x, y, 60);
    }

    private static boolean gesture(ScreenReaderService s, float x1, float y1, float x2, float y2, long dur) {
        Path p = new Path();
        p.moveTo(x1, y1);
        if (x1 != x2 || y1 != y2) p.lineTo(x2, y2);
        GestureDescription.StrokeDescription stroke =
                new GestureDescription.StrokeDescription(p, 0, Math.max(10, dur));
        GestureDescription gd = new GestureDescription.Builder().addStroke(stroke).build();
        return s.dispatchGesture(gd, null, null);
    }

    private static AccessibilityNodeInfo find(AccessibilityNodeInfo node, String text, boolean editable, int depth) {
        if (node == null || depth > 35) return null;
        if (editable && node.isEditable()) return node;
        if (!editable) {
            CharSequence t = node.getText();
            CharSequence d = node.getContentDescription();
            if ((t != null && t.toString().contains(text)) || (d != null && d.toString().contains(text))) return node;
        }
        for (int i = 0; i < node.getChildCount(); i++) {
            AccessibilityNodeInfo ch = node.getChild(i);
            if (ch != null) {
                AccessibilityNodeInfo hit = find(ch, text, editable, depth + 1);
                if (hit != null) return hit;
            }
        }
        return null;
    }

    private static void collect(AccessibilityNodeInfo node, StringBuilder sb, int depth) {
        if (node == null || depth > 25 || sb.length() > 14000) return;
        boolean password = false;
        try { password = node.isPassword(); } catch (Throwable ignored) { }
        CharSequence text = password ? null : node.getText();
        CharSequence desc = password ? null : node.getContentDescription();
        if (text != null && text.length() > 0) sb.append(text).append('\n');
        else if (desc != null && desc.length() > 0) sb.append('[').append(desc).append("]\n");
        int n = node.getChildCount();
        for (int i = 0; i < n; i++) {
            AccessibilityNodeInfo child = node.getChild(i);
            if (child != null) {
                collect(child, sb, depth + 1);
                try { child.recycle(); } catch (Throwable ignored) {}
            }
        }
    }
}
