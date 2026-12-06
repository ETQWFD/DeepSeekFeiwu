package com.shuochen.ui;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Bundle;
import android.text.TextUtils;
import android.util.Base64;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import com.shuochen.R;
import com.shuochen.util.T;
import com.shuochen.util.ThemeUtil;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;

/** 应用内代码/网页预览：HTML 真渲染、SVG 看图、Python 看代码与运行输出。 */
public class CodePreviewActivity extends AppCompatActivity {

    public static final String EXTRA_PATH = "path";
    public static final String EXTRA_TYPE = "type";
    public static final String EXTRA_TITLE = "title";
    public static final String EXTRA_OUTPUT = "output";

    private WebView web;
    private String code = "";

    public static void open(Context c, String path, String type, String title, String output) {
        try {
            Intent i = new Intent(c, CodePreviewActivity.class);
            i.putExtra(EXTRA_PATH, path);
            i.putExtra(EXTRA_TYPE, type);
            i.putExtra(EXTRA_TITLE, title);
            i.putExtra(EXTRA_OUTPUT, output);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            c.startActivity(i);
        } catch (Throwable ignored) { }
    }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        String path = getIntent().getStringExtra(EXTRA_PATH);
        String type = getIntent().getStringExtra(EXTRA_TYPE);
        String title = getIntent().getStringExtra(EXTRA_TITLE);
        String output = getIntent().getStringExtra(EXTRA_OUTPUT);
        if (type == null || type.isEmpty()) type = guessType(path);

        boolean dark = ThemeUtil.isDarkMode(this);
        int pageBg = dark ? 0xFF0F1115 : 0xFFF4F5F7;
        int headBg = dark ? 0xFF171B22 : 0xFFFFFFFF;
        int titleColor = dark ? 0xFFE6EDF3 : 0xFF111827;
        int subColor = dark ? 0xFF9AA4B2 : 0xFF6B7280;
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(pageBg);

        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setPadding(dp(8), dp(6), dp(10), dp(6));
        head.setBackgroundColor(headBg);
        ImageButton back = new ImageButton(this);
        back.setImageResource(R.drawable.ic_back);
        back.setBackgroundColor(Color.TRANSPARENT);
        back.setOnClickListener(v -> finish());
        head.addView(back, new LinearLayout.LayoutParams(dp(42), dp(42)));
        TextView tv = new TextView(this);
        tv.setText(TextUtils.isEmpty(title) ? T.get(this, "preview") : title);
        tv.setTextColor(titleColor);
        tv.setTextSize(17);
        tv.setTypeface(null, Typeface.BOLD);
        tv.setPadding(dp(4), 0, 0, 0);
        head.addView(tv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView copy = new TextView(this);
        copy.setText(T.get(this, "copy_code"));
        copy.setTextColor(dark ? 0xFF7CB7FF : 0xFF1677FF);
        copy.setTextSize(13);
        copy.setPadding(dp(12), dp(8), dp(4), dp(8));
        copy.setOnClickListener(v -> {
            try {
                ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
                cm.setPrimaryClip(ClipData.newPlainText("code", code));
                Toast.makeText(this, "已复制", Toast.LENGTH_SHORT).show();
            } catch (Throwable ignored) { }
        });
        head.addView(copy);
        root.addView(head);

        web = new WebView(this);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setAllowFileAccess(true);
        s.setAllowContentAccess(true);
        s.setAllowFileAccessFromFileURLs(true);
        s.setAllowUniversalAccessFromFileURLs(true);
        s.setBuiltInZoomControls(true);
        s.setDisplayZoomControls(false);
        s.setLoadWithOverviewMode(true);
        s.setUseWideViewPort(true);
        web.setWebChromeClient(new WebChromeClient());
        web.setWebViewClient(new WebViewClient());
        web.setBackgroundColor(dark ? 0xFF0F172A : Color.WHITE);
        root.addView(web, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        setContentView(root);

        code = readText(path);
        if ("html".equals(type)) {
            if (path != null && new File(path).isFile()) web.loadUrl("file://" + path);
            else web.loadDataWithBaseURL(null, code, "text/html", "UTF-8", null);
        } else if ("svg".equals(type)) {
            String b64 = Base64.encodeToString(code.getBytes(java.nio.charset.StandardCharsets.UTF_8), Base64.NO_WRAP);
            String html = "<!doctype html><html><head><meta name=\"viewport\" content=\"width=device-width,initial-scale=1\">"
                    + "<style>html,body{margin:0;height:100%;background:" + (dark ? "#0f1115" : "#eef1f4") + ";display:flex;align-items:center;justify-content:center}"
                    + "img{max-width:96vw;max-height:92vh;box-shadow:0 8px 30px rgba(0,0,0,.18);background:" + (dark ? "#171b22" : "#fff") + "}</style></head>"
                    + "<body><img src=\"data:image/svg+xml;base64," + b64 + "\"></body></html>";
            web.loadDataWithBaseURL(null, html, "text/html", "UTF-8", null);
        } else {
            String esc = TextUtils.htmlEncode(code);
            String out = TextUtils.isEmpty(output) ? "" : "<div class=\"out\"><b>" + TextUtils.htmlEncode(T.get(this, "run_output")) + "</b><pre>"
                    + TextUtils.htmlEncode(output) + "</pre></div>";
            String html = "<!doctype html><html><head><meta name=\"viewport\" content=\"width=device-width,initial-scale=1\">"
                    + "<style>body{margin:0;background:" + (dark ? "#0f172a" : "#f8fafc") + ";color:" + (dark ? "#dbeafe" : "#0f172a") + ";font:14px/1.65 monospace}"
                    + "pre{white-space:pre-wrap;word-break:break-word;padding:14px}"
                    + ".out{border-top:1px solid " + (dark ? "#334155" : "#e2e8f0") + ";background:" + (dark ? "#111c33" : "#eef6ff") + "}.out b{display:block;padding:12px 14px 0;color:" + (dark ? "#93c5fd" : "#1677ff") + "}"
                    + "</style></head><body><pre>" + esc + "</pre>" + out + "</body></html>";
            web.loadDataWithBaseURL(null, html, "text/html", "UTF-8", null);
        }
    }

    private static String guessType(String path) {
        if (path == null) return "txt";
        String p = path.toLowerCase();
        if (p.endsWith(".html") || p.endsWith(".htm")) return "html";
        if (p.endsWith(".svg")) return "svg";
        if (p.endsWith(".py")) return "py";
        return "txt";
    }

    private static String readText(String path) {
        if (path == null) return "";
        try (FileInputStream in = new FileInputStream(path)) {
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
            return new String(bos.toByteArray(), java.nio.charset.StandardCharsets.UTF_8);
        } catch (Throwable e) {
            return "";
        }
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    @Override public void onBackPressed() {
        if (web != null && web.canGoBack()) web.goBack();
        else super.onBackPressed();
    }

    @Override protected void onDestroy() {
        try {
            if (web != null) {
                web.loadUrl("about:blank");
                web.destroy();
            }
        } catch (Throwable ignored) { }
        super.onDestroy();
    }
}
