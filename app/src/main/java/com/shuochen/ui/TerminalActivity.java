package com.shuochen.ui;

import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.SpannableStringBuilder;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.PopupWindow;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;

import com.shuochen.R;
import com.shuochen.util.Fullscreen;
import com.shuochen.util.Motion;
import com.shuochen.util.RemoteAssets;
import com.shuochen.util.T;
import com.shuochen.util.TerminalManager;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import com.shuochen.util.ToastUtil;

/**
 * 终端（运行在手机本地）：
 * 进入时检测本地是否已安装 ubuntu rootfs；未安装则提示安装（解压内置镜像到本地），
 * 已安装则进入命令行（日志 + 输入，通过 proot 在本地 rootfs 执行）。
 * 菜单提供“查看文件”（浏览/导出本地终端文件）、重装、卸载。
 */
public class TerminalActivity extends AppCompatActivity {

    // 宿主上下文与关闭动作：手机端=自身/finish，平板弹窗端=MainActivity/dismiss
    private android.app.Activity ctx = this;
    private Runnable closeAction = this::finish;

    private static final int COLOR_TERM_BG = 0xFF0B0F14;
    // 弹窗另存文件桥接：由 MainActivity 的 9001 回调消费
    public static byte[] bridgeData;
    public static String bridgeName;
    private static final int COLOR_TERM_TEXT = 0xFFC9D1D9;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private LinearLayout contentHost;
    private ScrollView logScroll;
    private TextView logView;
    private final SpannableStringBuilder logSpan = new SpannableStringBuilder();
    private EditText etCmd;
    private View execStatus;
    private TextView execStatusText;
    private final StringBuilder pendingLine = new StringBuilder();
    private long cmdStartAt = 0;
    private int cmdLineCount = 0;
    private int cmdCharCount = 0;

    private boolean installed = false;
    private boolean installing = false;
    private boolean commandRunning = false;   // 命令执行中，防止重复点击生成多个 proot 进程
    private String mode = "";       // "install" / "terminal" / "files"
    private String filePath = "";
    private String pendingSaveName;
    private byte[] pendingSaveData;
    private TextView installBtn;
    private TextView runBtn;   // 终端"运行"按钮，命令执行期间禁用防重入
    private TextView stopBtn;  // 命令执行期间显示"停止"，等价 Ctrl-C
    private final java.util.List<String> cmdHistory = new java.util.ArrayList<>();
    private int historyIndex = -1;
    private final StringBuilder logBuffer = new StringBuilder();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Fullscreen.applyIfTablet(ctx);   // 手机端全屏
        setContentView(buildView());
    }

    /** 平板端弹窗复用：构建终端页 UI。 */
    public static View buildDialog(final android.app.Activity host, final Runnable onClose) {
        TerminalActivity p = new TerminalActivity();
        p.ctx = host;
        p.closeAction = onClose;
        View v = p.buildView();
        v.setTag(p);   // 供宿主在 dismiss 时清理后台
        return v;
    }

    /** 弹窗关闭时清理后台回调 */
    public void onDialogDismiss() {
        handler.removeCallbacksAndMessages(null);
    }

    public View buildView() {
        LinearLayout root = new LinearLayout(ctx);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(ContextCompat.getColor(ctx, R.color.surface));
        root.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        // 注意：不能在 buildView 内调用 setContentView(root)。
        // 弹窗模式下 buildDialog 会用 new TerminalActivity() 游离实例调用本方法，
        // 该实例未 attach 到 Window，setContentView 会抛异常导致回退全屏。

        LinearLayout header = new LinearLayout(ctx);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(8), dp(8), dp(8), dp(8));
        root.addView(header, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        ImageButton back = new ImageButton(ctx);
        back.setImageResource(R.drawable.ic_back);
        back.setBackground(ContextCompat.getDrawable(ctx, R.drawable.icon_bg_solid));
        back.setOnClickListener(v -> closeAction.run());
        header.addView(back);

        TextView title = new TextView(ctx);
        title.setText(T.get(ctx, "nav_terminal"));
        title.setTextColor(ContextCompat.getColor(ctx, R.color.text_primary));
        title.setTextSize(17);
        title.setTypeface(null, Typeface.BOLD);
        header.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f) {{
            setMargins(dp(10), 0, 0, 0);
        }});

        TextView menu = new TextView(ctx);
        menu.setText(T.get(ctx, "term_menu"));
        menu.setTextColor(ContextCompat.getColor(ctx, R.color.primary));
        menu.setTextSize(14);
        menu.setPadding(dp(14), dp(8), dp(6), dp(8));
        menu.setOnClickListener(v -> showMenu(menu));
        header.addView(menu);

        contentHost = new LinearLayout(ctx);
        contentHost.setOrientation(LinearLayout.VERTICAL);
        root.addView(contentHost, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        refreshStatus();
        return root;
    }

    @Override protected void onResume() {
        super.onResume();
        if (ctx == this) Fullscreen.applyIfTablet(ctx);
    }

    private int dp(int v) {
        return Math.round(v * ctx.getResources().getDisplayMetrics().density);
    }

    // ==================== 本地状态检测 ====================

    private void refreshStatus() {
        installed = TerminalManager.isInstalled(ctx);
        if (installed) {
            if (mode.isEmpty() || mode.equals("install")) startTerminal();
        } else if (TerminalManager.isInstalling()) {
            // 首次启动时后台正在静默安装：直接显示九宫格"正在安装中"，装完自动进入终端
            installing = true;
            showInstall(true, 0, "", "");
            waitBackgroundInstall();
        } else {
            showInstall(false, 0, "", "");
        }
    }

    /** 轮询等待后台静默安装完成：第一次使用进终端时安装可能还在进行，装完自动进入，失败则回到安装入口。 */
    private void waitBackgroundInstall() {
        handler.postDelayed(() -> {
            if (!isFinishing() && TerminalManager.isInstalled(ctx)) {
                installed = true;
                installing = false;
                startTerminal();
            } else if (!isFinishing() && TerminalManager.isInstalling()) {
                waitBackgroundInstall();
            } else {
                installing = false;
                if (!isFinishing()) showInstall(false, 0, "", "");
            }
        }, 500);
    }

    // ==================== 安装界面（解压内置镜像） ====================

    private NineGridLoadingView installGrid;   // 九宫格扫光动画（替代进度条/百分比）
    private TextView installErr;

    private void showInstall(boolean installingNow, int progress, String status, String error) {
        mode = "install";
        contentHost.removeAllViews();

        if (installingNow) {
            // 安装中：只有九宫格扫光动画 + "正在安装中"，不显示进度条、百分比、解压文件数
            LinearLayout wrap = new LinearLayout(ctx);
            wrap.setOrientation(LinearLayout.VERTICAL);
            wrap.setGravity(Gravity.CENTER);
            contentHost.addView(wrap, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

            int size = dp(160);
            installGrid = new NineGridLoadingView(ctx);
            wrap.addView(installGrid, new LinearLayout.LayoutParams(size, size));

            TextView installing = new TextView(ctx);
            installing.setText(T.get(ctx, "term_installing_plain"));
            installing.setTextColor(ContextCompat.getColor(ctx, R.color.text_secondary));
            installing.setTextSize(14);
            installing.setGravity(Gravity.CENTER);
            LinearLayout.LayoutParams ip = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            ip.topMargin = dp(18);
            wrap.addView(installing, ip);

            installBtn = null;
            return;
        }

        // 未安装 / 需升级：标题 + 说明 + 安装按钮
        LinearLayout wrap = new LinearLayout(ctx);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.setGravity(Gravity.CENTER);
        contentHost.addView(wrap, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        boolean upgrading = TerminalManager.needsUpgrade(ctx);
        TextView title = new TextView(ctx);
        title.setText(T.get(ctx, upgrading ? "term_upgrade_needed" : "term_not_installed"));
        title.setTextColor(ContextCompat.getColor(ctx, R.color.text_primary));
        title.setTextSize(18);
        title.setTypeface(null, Typeface.BOLD);
        wrap.addView(title, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        if (upgrading) {
            TextView desc = new TextView(ctx);
            desc.setText(T.get(ctx, "term_upgrade_desc"));
            desc.setTextColor(ContextCompat.getColor(ctx, R.color.text_secondary));
            desc.setTextSize(13);
            desc.setLineSpacing(3, 1.0f);
            desc.setGravity(Gravity.CENTER);
            LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            dlp.topMargin = dp(8);
            dlp.leftMargin = dp(24);
            dlp.rightMargin = dp(24);
            wrap.addView(desc, dlp);
        }

        TextView btn = new TextView(ctx);
        btn.setText(T.get(ctx, "term_install"));
        btn.setTextColor(ContextCompat.getColor(ctx, R.color.on_primary));
        btn.setTextSize(16);
        btn.setTypeface(null, Typeface.BOLD);
        btn.setGravity(Gravity.CENTER);
        btn.setPadding(dp(48), dp(14), dp(48), dp(14));
        btn.setBackground(ContextCompat.getDrawable(ctx, R.drawable.btn_primary_rounded));
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        blp.topMargin = dp(22);
        blp.gravity = Gravity.CENTER_HORIZONTAL;
        wrap.addView(btn, blp);
        installBtn = btn;
        btn.setEnabled(true);
        Motion.pressable(btn);
        btn.setOnClickListener(v -> doInstall());

        installErr = new TextView(ctx);
        installErr.setText(error == null ? "" : error);
        installErr.setTextColor(ContextCompat.getColor(ctx, R.color.err));
        installErr.setTextSize(13);
        installErr.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams lep = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lep.topMargin = dp(8);
        lep.leftMargin = dp(24);
        lep.rightMargin = dp(24);
        wrap.addView(installErr, lep);
    }

    private void doInstall() {
        if (installing) return;   // 防重入：连点不会启动多个解压线程
        installing = true;
        showInstall(true, 0, "", "");
        TerminalManager.install(ctx, new TerminalManager.ProgressCb() {
            @Override public void onProgress(int percent, String status) {
                // 安装过程不显示任何进度：九宫格扫光 + "正在安装中"即为全部反馈
                ctx.runOnUiThread(() -> {
                    if (percent >= 100) {
                        installed = true;
                        installing = false;
                        startTerminal();
                    }
                });
            }
            @Override public void onError(String msg) {
                ctx.runOnUiThread(() -> {
                    installing = false;
                    showInstall(false, 0, "", msg);
                    ToastUtil.showFmt(ctx, "term_install_fail" ,msg);
                });
            }
        });
    }

    // ==================== 命令行（本地 proot 执行） ====================

    private void startTerminal() {
        mode = "terminal";
        contentHost.removeAllViews();

        logScroll = new ScrollView(ctx);
        logScroll.setVerticalScrollBarEnabled(false);
        logScroll.setHorizontalScrollBarEnabled(false);
        logScroll.setBackgroundColor(COLOR_TERM_BG);
        logView = new TextView(ctx);
        logView.setTextColor(COLOR_TERM_TEXT);
        logView.setTextSize(13);
        logView.setTypeface(Typeface.MONOSPACE);
        logView.setLineSpacing(2, 1.0f);
        logView.setTextIsSelectable(true);
        logView.setFocusable(false);
        logView.setFocusableInTouchMode(false);
        logView.setPadding(dp(14), dp(12), dp(14), dp(12));
        logView.setText(logSpan, TextView.BufferType.SPANNABLE);
        logScroll.addView(logView);
        contentHost.addView(logScroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        appendLog("deepseek_feiwu_v1 terminal");
        appendLog("");

        // 命令执行状态条：解决 apt/安装/下载这类长时间任务“只说开始、没有任何过程”的问题
        LinearLayout statusRow = new LinearLayout(ctx);
        statusRow.setOrientation(LinearLayout.HORIZONTAL);
        statusRow.setGravity(Gravity.CENTER_VERTICAL);
        statusRow.setPadding(dp(14), dp(6), dp(12), dp(6));
        statusRow.setBackgroundColor(ContextCompat.getColor(ctx, R.color.surface_variant));
        ProgressBar pb = new ProgressBar(ctx);
        pb.setIndeterminate(true);
        android.graphics.PorterDuffColorFilter cf = new android.graphics.PorterDuffColorFilter(
                ContextCompat.getColor(ctx, R.color.primary), android.graphics.PorterDuff.Mode.SRC_IN);
        try { pb.getIndeterminateDrawable().setColorFilter(cf); } catch (Throwable ignored) { }
        statusRow.addView(pb, new LinearLayout.LayoutParams(dp(18), dp(18)));
        execStatusText = new TextView(ctx);
        execStatusText.setTextColor(ContextCompat.getColor(ctx, R.color.text_secondary));
        execStatusText.setTextSize(12);
        execStatusText.setPadding(dp(8), 0, 0, 0);
        statusRow.addView(execStatusText, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        execStatus = statusRow;
        execStatus.setVisibility(View.GONE);
        contentHost.addView(execStatus, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout inputRow = new LinearLayout(ctx);
        inputRow.setOrientation(LinearLayout.HORIZONTAL);
        inputRow.setGravity(Gravity.CENTER_VERTICAL);
        inputRow.setPadding(dp(12), dp(8), dp(12), dp(8));
        inputRow.setBackgroundColor(ContextCompat.getColor(ctx, R.color.surface));
        contentHost.addView(inputRow, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        etCmd = new EditText(ctx);
        etCmd.setHint(T.get(ctx, "term_cmd_hint"));
        etCmd.setTextColor(ContextCompat.getColor(ctx, R.color.text_primary));
        etCmd.setHintTextColor(ContextCompat.getColor(ctx, R.color.text_secondary));
        etCmd.setTextSize(14);
        etCmd.setSingleLine(true);
        etCmd.setOnKeyListener((v, keyCode, event) -> {
            if (event.getAction() != android.view.KeyEvent.ACTION_DOWN) return false;
            if (keyCode == android.view.KeyEvent.KEYCODE_DPAD_UP) { prevHistory(); return true; }
            if (keyCode == android.view.KeyEvent.KEYCODE_DPAD_DOWN) { nextHistory(); return true; }
            return false;
        });
        etCmd.setBackground(ContextCompat.getDrawable(ctx, R.drawable.input_bg));
        etCmd.setPadding(dp(12), dp(10), dp(12), dp(10));
        inputRow.addView(etCmd, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView up = new TextView(ctx);
        up.setText("↑");
        up.setTextSize(16);
        up.setTextColor(ContextCompat.getColor(ctx, R.color.text_secondary));
        up.setGravity(Gravity.CENTER);
        up.setPadding(dp(8), dp(4), dp(8), dp(4));
        up.setOnClickListener(v -> prevHistory());
        inputRow.addView(up);

        TextView down = new TextView(ctx);
        down.setText("↓");
        down.setTextSize(16);
        down.setTextColor(ContextCompat.getColor(ctx, R.color.text_secondary));
        down.setGravity(Gravity.CENTER);
        down.setPadding(dp(8), dp(4), dp(8), dp(4));
        down.setOnClickListener(v -> nextHistory());
        inputRow.addView(down);

        TextView paste = new TextView(ctx);
        paste.setText(T.get(ctx, "term_paste"));
        paste.setTextSize(12);
        paste.setTextColor(ContextCompat.getColor(ctx, R.color.text_secondary));
        paste.setGravity(Gravity.CENTER);
        paste.setPadding(dp(6), dp(6), dp(6), dp(6));
        paste.setOnClickListener(v -> {
            try {
                android.content.ClipboardManager cm = (android.content.ClipboardManager)
                        ctx.getSystemService(android.content.Context.CLIPBOARD_SERVICE);
                if (cm == null || !cm.hasPrimaryClip() || cm.getPrimaryClip() == null
                        || cm.getPrimaryClip().getItemCount() == 0) {
                    ToastUtil.show(ctx, "term_clip_empty");
                    return;
                }
                CharSequence t = cm.getPrimaryClip().getItemAt(0).coerceToText(ctx);
                if (t == null || t.length() == 0) return;
                int st = Math.max(0, etCmd.getSelectionStart());
                int en = Math.max(st, etCmd.getSelectionEnd());
                etCmd.getText().replace(st, en, t);
            } catch (Throwable ignored) { }
        });
        inputRow.addView(paste);

        TextView stop = new TextView(ctx);
        stop.setText(T.get(this, "term_stop"));
        stop.setTextColor(ContextCompat.getColor(ctx, R.color.on_primary));
        stop.setTextSize(14);
        stop.setTypeface(null, Typeface.BOLD);
        stop.setGravity(Gravity.CENTER);
        stop.setPadding(dp(14), dp(12), dp(14), dp(12));
        android.graphics.drawable.GradientDrawable stopBg = new android.graphics.drawable.GradientDrawable();
        stopBg.setCornerRadius(dp(20));
        stopBg.setColor(ContextCompat.getColor(ctx, R.color.err));
        stop.setBackground(stopBg);
        stop.setVisibility(android.view.View.GONE);
        stop.setOnClickListener(v -> {
            boolean stopped = TerminalManager.cancelCurrent();
            appendLog(com.shuochen.util.AnsiSpannable.wrap(33,
                    stopped ? T.get(ctx, "term_stopping") : T.get(ctx, "term_no_running")));
        });
        inputRow.addView(stop, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT) {{
            setMargins(dp(8), 0, 0, 0);
        }});
        stopBtn = stop;

        TextView send = new TextView(ctx);
        send.setText(T.get(ctx, "term_run"));
        send.setTextColor(ContextCompat.getColor(ctx, R.color.on_primary));
        send.setTextSize(14);
        send.setTypeface(null, Typeface.BOLD);
        send.setGravity(Gravity.CENTER);
        send.setPadding(dp(18), dp(12), dp(18), dp(12));
        send.setBackground(ContextCompat.getDrawable(ctx, R.drawable.btn_primary_rounded));
        inputRow.addView(send, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT) {{
            setMargins(dp(10), 0, 0, 0);
        }});
        send.setOnClickListener(v -> runCommand());
        runBtn = send;
    }

    private void runCommand() {
        if (commandRunning) return;   // 防重入：上一条命令未结束时不重复执行
        String cmd = etCmd.getText().toString().trim();
        if (cmd.isEmpty()) return;
        if (cmdHistory.isEmpty() || !cmdHistory.get(cmdHistory.size() - 1).equals(cmd)) {
            cmdHistory.add(cmd);
            if (cmdHistory.size() > 100) cmdHistory.remove(0);
        }
        historyIndex = -1;
        commandRunning = true;
        cmdStartAt = SystemClock.elapsedRealtime();
        cmdLineCount = 0;
        cmdCharCount = 0;
        pendingLine.setLength(0);
        etCmd.setEnabled(false);
        if (runBtn != null) runBtn.setEnabled(false);
        if (stopBtn != null) stopBtn.setVisibility(android.view.View.VISIBLE);
        etCmd.setText("");
        hideKeyboard();
        // 命令回显：提示符亮青、命令亮绿——像电脑终端
        appendLog(com.shuochen.util.AnsiSpannable.wrap(96, "$ ")
                + com.shuochen.util.AnsiSpannable.wrap(92, cmd));
        showExecStatus();
        // 流式输出：安装/下载/编译等长任务的每一行都实时显示，不再“点完啥也没有”
        TerminalManager.execCommandStream(ctx, cmd,
                chunk -> ctx.runOnUiThread(() -> appendChunk(chunk)),
                result -> ctx.runOnUiThread(() -> {
            try {
                appendChunk("");
                boolean ok = Boolean.TRUE.equals(result.get("ok"));
                boolean cancelled = Boolean.TRUE.equals(result.get("cancelled"));
                String out = result.get("output") == null ? "" : (String) result.get("output");
                // 某些命令不产生 chunk 回调（如只设置 shell 内建变量），用最终 output 兜底
                if (cmdCharCount == 0 && out != null && !out.isEmpty()) appendChunk(out);
                if (cancelled) {
                    appendLog(com.shuochen.util.AnsiSpannable.wrap(33, T.get(ctx, "term_stopped")));
                } else if (!ok) {
                    appendLog(com.shuochen.util.AnsiSpannable.wrap(31,
                            T.get(ctx, "common_err_prefix")
                                    + (result.get("msg") == null ? T.get(ctx, "common_exec_fail") : result.get("msg"))));
                } else if (cmdCharCount == 0) {
                    appendLog(T.get(ctx, "common_no_output"));
                }
                long sec = Math.max(1, (SystemClock.elapsedRealtime() - cmdStartAt) / 1000);
                appendLog(com.shuochen.util.AnsiSpannable.wrap(ok ? 32 : 31,
                        T.fmt(ctx, ok ? "term_done_line" : "term_fail_line", sec, cmdLineCount)));
            } finally {
                finishCommandUi();
            }
            appendLog("");
        }));
    }

    /** 把流式 chunk 按行拆开，最后不足一行的部分留在 pendingLine，等下一块/结束时再刷。 */
    private void appendChunk(String chunk) {
        if (chunk != null && !chunk.isEmpty()) {
            // 终端输出里的 \r 是“回到行首覆盖”，不是换行。旧实现把它当换行，
            // apt/pip 的进度条会刷出上百行，看起来像乱码。这里按字符处理：
            // \n 落一行，\r 清空当前未完成行，其余控制字符丢弃。
            for (int i = 0; i < chunk.length(); i++) {
                char ch = chunk.charAt(i);
                if (ch == '\r') {
                    pendingLine.setLength(0);          // 覆盖当前行
                } else if (ch == '\n') {
                    appendLog(pendingLine.toString());
                    cmdLineCount++;
                    pendingLine.setLength(0);
                } else if (ch != '\u0000' && ch != '\u0007' && ch != '\b') {
                    pendingLine.append(ch);
                    cmdCharCount++;
                }
            }
        }
        // 长时间只输出一个不带换行的进度条（pip/apt）时，也把最后一段内容实时显示出来，不吞掉
        if (pendingLine.length() > 0 && (chunk == null || chunk.isEmpty())) {
            appendLog(pendingLine.toString());
            cmdLineCount++;
            pendingLine.setLength(0);
        }
        if (execStatusText != null && commandRunning) {
            long sec = Math.max(0, (SystemClock.elapsedRealtime() - cmdStartAt) / 1000);
            execStatusText.setText(T.fmt(ctx, "term_running_line", sec, cmdLineCount));
        }
    }

    private void showExecStatus() {
        if (execStatus == null) return;
        execStatus.setVisibility(View.VISIBLE);
        if (execStatusText != null) execStatusText.setText(T.get(ctx, "term_starting_line"));
        handler.post(statusTick);
    }

    private final Runnable statusTick = new Runnable() {
        @Override public void run() {
            if (!commandRunning) return;
            if (execStatusText != null) {
                long sec = Math.max(0, (SystemClock.elapsedRealtime() - cmdStartAt) / 1000);
                execStatusText.setText(T.fmt(ctx, "term_running_line", sec, cmdLineCount));
            }
            handler.postDelayed(this, 500);
        }
    };

    private void finishCommandUi() {
        commandRunning = false;
        handler.removeCallbacks(statusTick);
        if (execStatus != null) execStatus.setVisibility(View.GONE);
        if (etCmd != null) etCmd.setEnabled(true);
        if (runBtn != null) runBtn.setEnabled(true);
        if (stopBtn != null) stopBtn.setVisibility(View.GONE);
        if (etCmd != null) etCmd.post(() -> {
            try {
                etCmd.requestFocus();
                android.view.inputmethod.InputMethodManager imm =
                        (android.view.inputmethod.InputMethodManager)
                                ctx.getSystemService(android.content.Context.INPUT_METHOD_SERVICE);
                if (imm != null) imm.showSoftInput(etCmd, android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT);
            } catch (Throwable ignored) { }
        });
    }

    private void appendLog(String line) {
        if (logView == null) return;
        String raw = line == null ? "" : line;
        logBuffer.append(raw).append('\n');
        if (logBuffer.length() > 800000) logBuffer.delete(0, logBuffer.length() - 600000);
        // 单一 TextView 保存全部历史：长按可跨行选择，再点系统“复制”，解决逐行 TextView 只能选一行的问题
        // 连续空行最多保留一行，避免每条命令之间出现大片空白。
        if (raw.trim().isEmpty() && logBuffer.length() >= 2
                && logBuffer.charAt(logBuffer.length() - 2) == '\n') {
            return;
        }
        logSpan.append(com.shuochen.util.AnsiSpannable.render(raw, COLOR_TERM_TEXT));
        logSpan.append('\n');
        if (logSpan.length() > 260000) logSpan.delete(0, logSpan.length() - 200000);
        logView.setText(logSpan, TextView.BufferType.SPANNABLE);
        handler.post(() -> {
            if (logScroll != null) logScroll.fullScroll(View.FOCUS_DOWN);
        });
    }

    // ==================== 查看文件（本地 rootfs） ====================

    private void showFiles(String path) {
        mode = "files";
        filePath = path == null ? "" : path;
        contentHost.removeAllViews();

        LinearLayout pathBar = new LinearLayout(ctx);
        pathBar.setOrientation(LinearLayout.HORIZONTAL);
        pathBar.setGravity(Gravity.CENTER_VERTICAL);
        pathBar.setPadding(dp(14), dp(6), dp(14), dp(6));
        contentHost.addView(pathBar, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView up = new TextView(ctx);
        up.setText(T.get(ctx, "common_back_up"));
        up.setTextColor(ContextCompat.getColor(ctx, R.color.primary));
        up.setTextSize(13);
        up.setPadding(0, dp(6), dp(10), dp(6));
        if (filePath.isEmpty()) up.setVisibility(View.GONE);
        up.setOnClickListener(v -> {
            String p = filePath;
            int i = p.lastIndexOf('/');
            showFiles(i < 0 ? "" : p.substring(0, i));
        });
        pathBar.addView(up);

        TextView pathTv = new TextView(ctx);
        pathTv.setText("/" + filePath);
        pathTv.setTextColor(ContextCompat.getColor(ctx, R.color.text_secondary));
        pathTv.setTextSize(13);
        pathBar.addView(pathTv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        ScrollView sv = new ScrollView(ctx);
        sv.setVerticalScrollBarEnabled(false);
        sv.setHorizontalScrollBarEnabled(false);
        LinearLayout list = new LinearLayout(ctx);
        list.setOrientation(LinearLayout.VERTICAL);
        sv.addView(list);
        contentHost.addView(sv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        List<Map<String, Object>> files = TerminalManager.listFiles(ctx, "/" + filePath);
        if (files.isEmpty()) {
            TextView empty = new TextView(ctx);
            empty.setText(T.get(ctx, "term_dir_empty"));
            empty.setGravity(Gravity.CENTER);
            empty.setTextColor(ContextCompat.getColor(ctx, R.color.text_secondary));
            empty.setPadding(0, dp(40), 0, dp(40));
            list.addView(empty, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            return;
        }
        for (int i = 0; i < files.size(); i++) {
            View row = buildFileRow(files.get(i));
            list.addView(row);
            // 文件出现动画：淡入 + 轻微上移，前几个依次错开
            Motion.enterItem(row, i, dp(10));
        }
    }

    /** 文件图标（服务端 /img 下的名称）：与"项目文件"面板一致 */
    private String fileIconName(String name, boolean dir) {
        if (dir) return "ic_file_folder";
        String n = name == null ? "" : name.toLowerCase();
        if (n.endsWith(".html") || n.endsWith(".htm")) return "ic_file_html";
        if (n.endsWith(".ppt") || n.endsWith(".pptx")) return "ic_file_ppt";
        if (n.endsWith(".txt")) return "ic_file_txt";
        return "ic_file_folder";
    }

    private View buildFileRow(Map<String, Object> f) {
        String name = (String) f.get("name");
        String path = (String) f.get("path");
        boolean dir = Boolean.TRUE.equals(f.get("dir"));
        Object sizeObj = f.get("size");
        long size = sizeObj instanceof Number ? ((Number) sizeObj).longValue() : 0L;

        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(16), dp(12), dp(16), dp(12));
        row.setBackground(ContextCompat.getDrawable(ctx, R.drawable.input_bg));
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rlp.setMargins(dp(12), dp(4), dp(12), dp(4));
        row.setLayoutParams(rlp);

        ImageView icon = new ImageView(ctx);
        RemoteAssets.get().into(icon, fileIconName(name, dir));
        row.addView(icon, new LinearLayout.LayoutParams(dp(22), dp(22)));
        TextView nameTv = new TextView(ctx);
        nameTv.setText(name);
        nameTv.setTextColor(ContextCompat.getColor(ctx, R.color.text_primary));
        nameTv.setTextSize(14);
        nameTv.setMaxLines(1);
        row.addView(nameTv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f) {{
            setMargins(dp(10), 0, 0, 0);
        }});

        if (dir) {
            row.setOnClickListener(v -> showFiles(path));
        } else {
            TextView dl = new TextView(ctx);
            dl.setText(T.get(ctx, "common_download"));
            dl.setTextColor(ContextCompat.getColor(ctx, R.color.primary));
            dl.setTextSize(12);
            dl.setPadding(dp(8), dp(4), dp(4), dp(4));
            dl.setOnClickListener(v -> {
                byte[] data = TerminalManager.readBinary(ctx, path);
                if (data != null) saveToDevice(name, data);
                else ToastUtil.show(ctx, "common_read_fail");
            });
            row.addView(dl);
            TextView sz = new TextView(ctx);
            sz.setText(fmtSize(size));
            sz.setTextColor(ContextCompat.getColor(ctx, R.color.text_secondary));
            sz.setTextSize(12);
            row.addView(sz);
        }
        return row;
    }

    private void saveToDevice(String filename, byte[] data) {
        if (filename == null || filename.isEmpty()) filename = "file";
        pendingSaveName = filename;
        pendingSaveData = data;
        if (ctx != this) {
            // 弹窗模式：结果回调走 MainActivity，用静态桥接传递数据
            bridgeData = data;
            bridgeName = filename;
        }
        android.content.Intent intent = new android.content.Intent(android.content.Intent.ACTION_CREATE_DOCUMENT);
        intent.addCategory(android.content.Intent.CATEGORY_OPENABLE);
        intent.setType("*/*");
        intent.putExtra(android.content.Intent.EXTRA_TITLE, filename);
        try {
            ctx.startActivityForResult(intent, 9001);
        } catch (Exception e) {
            ToastUtil.show(ctx, "save_no_picker");
        }
    }

    @Override protected void onActivityResult(int requestCode, int resultCode, android.content.Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == 9001 && resultCode == RESULT_OK && data != null && data.getData() != null) {
            try {
                android.net.Uri uri = data.getData();
                java.io.OutputStream os = ctx.getContentResolver().openOutputStream(uri);
                if (os != null) {
                    os.write(pendingSaveData == null ? new byte[0] : pendingSaveData);
                    os.flush();
                    os.close();
                }
                ToastUtil.showFmt(ctx, "save_to" ,pendingSaveName);
            } catch (Exception e) {
                ToastUtil.show(ctx, "save_fail");
            }
        }
    }

    // ==================== 菜单 ====================

    private void showMenu(View anchor) {
        LinearLayout content = new LinearLayout(ctx);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setBackground(ContextCompat.getDrawable(ctx, R.drawable.menu_bg));
        content.setPadding(dp(6), dp(6), dp(6), dp(6));

        final PopupWindow pw = new PopupWindow(content, dp(200), ViewGroup.LayoutParams.WRAP_CONTENT, true);
        pw.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        pw.setFocusable(true);
        pw.setAnimationStyle(R.style.PopupAnim);

        int tint = ContextCompat.getColor(ctx, R.color.nav_icon_tint);
        View files = menuItem(T.get(ctx, "term_menu_files"), R.drawable.ic_term_files, tint);
        View clear = menuItem(T.get(ctx, "term_clear"), R.drawable.ic_terminal, tint);
        View copy = menuItem(T.get(ctx, "term_copy_all"), R.drawable.ic_copy, tint);
        View paste = menuItem(T.get(ctx, "term_paste_input"), R.drawable.ic_send, tint);
        View resetCwd = menuItem(T.get(ctx, "term_reset_cwd"), R.drawable.ic_terminal, tint);
        View history = menuItem(T.get(ctx, "term_history"), R.drawable.ic_terminal, tint);
        View common = menuItem(T.get(ctx, "term_common"), R.drawable.ic_terminal, tint);
        View reinstall = menuItem(T.get(ctx, "term_menu_reinstall"), R.drawable.ic_term_reinstall, tint);
        View uninstall = menuItem(T.get(ctx, "term_menu_uninstall"), R.drawable.ic_term_uninstall, tint);
        content.addView(files);
        content.addView(clear);
        content.addView(copy);
        content.addView(paste);
        content.addView(resetCwd);
        content.addView(history);
        content.addView(common);
        content.addView(reinstall);
        content.addView(uninstall);

        pw.showAsDropDown(anchor, 0, 0);

        files.setOnClickListener(v -> { pw.dismiss(); showFiles(filePath); });
        clear.setOnClickListener(v -> { pw.dismiss(); clearLog(); });
        copy.setOnClickListener(v -> { pw.dismiss(); copyAllLog(); });
        paste.setOnClickListener(v -> { pw.dismiss(); pasteClipboard(); });
        resetCwd.setOnClickListener(v -> {
            pw.dismiss();
            TerminalManager.setCwd(ctx, "/root");
            appendLog(com.shuochen.util.AnsiSpannable.wrap(36, T.get(ctx, "term_reset_done")));
        });
        history.setOnClickListener(v -> { pw.dismiss(); showHistoryList(); });
        common.setOnClickListener(v -> { pw.dismiss(); showCommonCommands(); });
        reinstall.setOnClickListener(v -> {
            pw.dismiss();
            showConfirm(T.get(ctx, "term_menu_reinstall"), T.get(ctx, "term_reinstall_body"), () -> {
                installing = true;
                showInstall(true, 0, "", "");
                TerminalManager.reinstall(ctx, new TerminalManager.ProgressCb() {
                    @Override public void onProgress(int percent, String status) {
                        // 重装同样只显示九宫格扫光 + "正在安装中"，不显示任何进度数字
                        ctx.runOnUiThread(() -> {
                            if (percent >= 100) { installed = true; installing = false; startTerminal(); }
                        });
                    }
                    @Override public void onError(String msg) {
                        ctx.runOnUiThread(() -> { installing = false; showInstall(false, 0, "", msg); ToastUtil.showFmt(ctx, "term_reinstall_fail" ,msg); });
                    }
                });
            });
        });
        uninstall.setOnClickListener(v -> {
            pw.dismiss();
            showConfirm(T.get(ctx, "term_menu_uninstall"), T.get(ctx, "term_uninstall_body"), () -> {
                TerminalManager.uninstall(ctx);
                installed = false;
                showInstall(false, 0, "", "");
                ToastUtil.show(ctx, "term_uninstalled");
            });
        });
    }

    private void clearLog() {
        if (logView == null) return;
        logSpan.clear();
        logBuffer.setLength(0);
        appendLog("deepseek_feiwu_v1 terminal");
        appendLog("");
    }

    private void copyAllLog() {
        try {
            android.content.ClipboardManager cm = (android.content.ClipboardManager)
                    ctx.getSystemService(android.content.Context.CLIPBOARD_SERVICE);
            if (cm != null) {
                cm.setPrimaryClip(android.content.ClipData.newPlainText(
                        "terminal-log", logBuffer.toString()));
                ToastUtil.show(ctx, "term_copied");
            }
        } catch (Throwable t) {
            ToastUtil.showText(ctx, "", T.fmt(ctx, "term_copy_fail", t.getMessage() == null ? "" : t.getMessage()));
        }
    }

    private void pasteClipboard() {
        if (etCmd == null) return;
        try {
            android.content.ClipboardManager cm = (android.content.ClipboardManager)
                    ctx.getSystemService(android.content.Context.CLIPBOARD_SERVICE);
            if (cm == null || cm.getPrimaryClip() == null || cm.getPrimaryClip().getItemCount() == 0) {
                ToastUtil.show(ctx, "term_clip_empty");
                return;
            }
            CharSequence text = cm.getPrimaryClip().getItemAt(0).coerceToText(ctx);
            if (text == null || text.length() == 0) return;
            int start = Math.max(0, etCmd.getSelectionStart());
            etCmd.getText().replace(start, Math.max(start, etCmd.getSelectionEnd()), text.toString());
            etCmd.requestFocus();
        } catch (Throwable t) {
            ToastUtil.showText(ctx, "", T.fmt(ctx, "term_paste_fail", t.getMessage() == null ? "" : t.getMessage()));
        }
    }

    private void prevHistory() {
        if (cmdHistory.isEmpty() || etCmd == null) return;
        if (historyIndex < 0) historyIndex = cmdHistory.size() - 1;
        else historyIndex = Math.max(0, historyIndex - 1);
        etCmd.setText(cmdHistory.get(historyIndex));
        etCmd.setSelection(etCmd.getText().length());
    }

    private void nextHistory() {
        if (cmdHistory.isEmpty() || etCmd == null) return;
        if (historyIndex < 0) return;
        historyIndex++;
        if (historyIndex >= cmdHistory.size()) {
            historyIndex = -1;
            etCmd.setText("");
        } else {
            etCmd.setText(cmdHistory.get(historyIndex));
            etCmd.setSelection(etCmd.getText().length());
        }
    }

    private void showHistoryList() {
        if (cmdHistory.isEmpty()) {
            ToastUtil.show(ctx, "term_no_history");
            return;
        }
        java.util.List<String> rows = new java.util.ArrayList<>();
        for (int i = cmdHistory.size() - 1; i >= 0 && rows.size() < 30; i--) rows.add(cmdHistory.get(i));
        showCommandPicker(T.get(ctx, "term_history_title"), rows);
    }

    private void showCommonCommands() {
        java.util.List<String> rows = new java.util.ArrayList<>();
        rows.add("apk update");
        rows.add("apk add python3");
        rows.add("ls -la");
        rows.add("cd /sdcard");
        rows.add("df -h");
        rows.add("free -h");
        rows.add("uname -a");
        rows.add("cat /etc/os-release");
        rows.add("python3 --version");
        rows.add("clear");
        showCommandPicker(T.get(ctx, "term_common_title"), rows);
    }

    /** 现代圆角列表：命令历史 / 常用命令，点一条填入输入框，不直接执行，避免误操作。 */
    private void showCommandPicker(String title, java.util.List<String> rows) {
        LinearLayout root = new LinearLayout(ctx);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundResource(R.drawable.menu_bg);
        root.setPadding(dp(16), dp(14), dp(16), dp(8));

        TextView t = new TextView(ctx);
        t.setText(title);
        t.setTextSize(15);
        t.setTypeface(null, Typeface.BOLD);
        t.setTextColor(ContextCompat.getColor(ctx, R.color.text_primary));
        root.addView(t);

        ScrollView sv = new ScrollView(ctx);
        sv.setVerticalScrollBarEnabled(false);
        LinearLayout list = new LinearLayout(ctx);
        list.setOrientation(LinearLayout.VERTICAL);
        sv.addView(list);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        slp.topMargin = dp(8);
        root.addView(sv, slp);

        final android.app.Dialog dlg = new android.app.Dialog(ctx);
        dlg.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE);
        dlg.setContentView(root);

        for (final String cmd : rows) {
            TextView row = new TextView(ctx);
            row.setText(cmd);
            row.setTextSize(13);
            row.setTypeface(Typeface.MONOSPACE);
            row.setTextColor(ContextCompat.getColor(ctx, R.color.text_primary));
            row.setBackgroundResource(R.drawable.menu_item_bg);
            row.setPadding(dp(10), dp(10), dp(10), dp(10));
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rlp.bottomMargin = dp(3);
            row.setLayoutParams(rlp);
            row.setOnClickListener(v -> {
                if (etCmd != null) {
                    etCmd.setText(cmd);
                    etCmd.setSelection(etCmd.getText().length());
                    etCmd.requestFocus();
                }
                dlg.dismiss();
            });
            list.addView(row);
        }

        TextView cancel = new TextView(ctx);
        cancel.setText(T.get(this, "common_close"));
        cancel.setTextSize(13);
        cancel.setTextColor(ContextCompat.getColor(ctx, R.color.text_secondary));
        cancel.setGravity(Gravity.END);
        cancel.setPadding(dp(10), dp(8), dp(4), dp(6));
        cancel.setOnClickListener(v -> dlg.dismiss());
        root.addView(cancel);

        dlg.setCanceledOnTouchOutside(true);
        dlg.show();
        android.view.Window w = dlg.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            int width = (int) (ctx.getResources().getDisplayMetrics().widthPixels * 0.9f);
            w.setLayout(Math.min(width, dp(420)),
                    (int) (ctx.getResources().getDisplayMetrics().heightPixels * 0.6f));
        }
    }

    /** 菜单项：图标 + 文字，图标按主题色染色（浅色黑 / 深色白） */
    private LinearLayout menuItem(String text, int iconRes, int textColor) {
        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBackground(ContextCompat.getDrawable(ctx, R.drawable.menu_item_bg));
        row.setPadding(dp(11), dp(8), dp(14), dp(8));
        row.setMinimumHeight(dp(36));

        ImageView icon = new ImageView(ctx);
        icon.setImageResource(iconRes);
        icon.setColorFilter(textColor);
        row.addView(icon, new LinearLayout.LayoutParams(dp(16), dp(16)));

        TextView tv = new TextView(ctx);
        tv.setText(text);
        tv.setTextColor(textColor);
        tv.setTextSize(14);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tlp.leftMargin = dp(12);
        row.addView(tv, tlp);
        return row;
    }

    /** 确认框：屏幕居中（原先贴着触发点下方弹，矮屏会被挤出屏幕外点不到） */
    private void showConfirm(String title, String message, Runnable onOk) {
        LinearLayout content = new LinearLayout(ctx);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setBackground(ContextCompat.getDrawable(ctx, R.drawable.menu_bg));
        content.setPadding(dp(20), dp(16), dp(20), dp(12));

        TextView t = new TextView(ctx);
        t.setText(title);
        t.setTextColor(ContextCompat.getColor(ctx, R.color.text_primary));
        t.setTextSize(16);
        t.setTypeface(null, Typeface.BOLD);
        content.addView(t);

        TextView m = new TextView(ctx);
        m.setText(message);
        m.setTextColor(ContextCompat.getColor(ctx, R.color.text_secondary));
        m.setTextSize(14);
        m.setLineSpacing(3, 1.0f);
        content.addView(m, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT) {{
            setMargins(0, dp(10), 0, 0);
        }});

        LinearLayout btns = new LinearLayout(ctx);
        btns.setOrientation(LinearLayout.HORIZONTAL);
        btns.setGravity(Gravity.END);
        TextView cancel = new TextView(ctx);
        cancel.setText(T.get(ctx, "common_cancel"));
        Motion.pressable(cancel);
        cancel.setTextColor(ContextCompat.getColor(ctx, R.color.text_secondary));
        cancel.setTextSize(14);
        cancel.setPadding(dp(12), dp(10), dp(12), dp(10));
        btns.addView(cancel);
        TextView ok = new TextView(ctx);
        ok.setText(T.get(ctx, "common_confirm"));
        Motion.pressable(ok);
        ok.setTextColor(ContextCompat.getColor(ctx, R.color.err));
        ok.setTextSize(14);
        ok.setTypeface(null, Typeface.BOLD);
        ok.setPadding(dp(16), dp(10), dp(4), dp(10));
        btns.addView(ok);
        content.addView(btns, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT) {{
            setMargins(0, dp(6), 0, 0);
        }});

        android.app.Dialog d = new android.app.Dialog(ctx);
        d.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE);
        d.setContentView(content);
        android.view.Window w = d.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            w.setLayout((int) Math.min(ctx.getResources().getDimensionPixelSize(R.dimen.dialog_max_width),
                            ctx.getResources().getDisplayMetrics().widthPixels - dp(32)),
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            w.setGravity(Gravity.CENTER);
        }
        Motion.enterDialog(d, ctx);
        cancel.setOnClickListener(v -> d.dismiss());
        ok.setOnClickListener(v -> { d.dismiss(); onOk.run(); });
        d.show();
    }

    private String fmtSize(long b) {
        if (b < 1024) return b + " B";
        if (b < 1024 * 1024) return String.format(Locale.CHINA, "%.1f KB", b / 1024.0);
        return String.format(Locale.CHINA, "%.1f MB", b / 1048576.0);
    }

    private void hideKeyboard() {
        InputMethodManager imm = (InputMethodManager) ctx.getSystemService(INPUT_METHOD_SERVICE);
        if (imm != null && etCmd != null) imm.hideSoftInputFromWindow(etCmd.getWindowToken(), 0);
    }

    @Override protected void onDestroy() {
        super.onDestroy();
        // 离开终端时结束仍在跑的命令，避免 python/npm 在后台永久占着 proot
        TerminalManager.cancelCurrent();
        handler.removeCallbacksAndMessages(null);
    }
}
