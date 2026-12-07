package com.shuochen.ui;

import android.Manifest;
import android.animation.AnimatorListenerAdapter;
import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
import android.app.Dialog;
import android.content.BroadcastReceiver;
import android.content.ContentUris;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.LayerDrawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.ColorDrawable;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.text.InputType;
import android.util.Size;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.inputmethod.InputMethodManager;
import android.view.animation.DecelerateInterpolator;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.CheckBox;
import android.widget.PopupWindow;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.drawable.RoundedBitmapDrawable;
import androidx.core.graphics.drawable.RoundedBitmapDrawableFactory;
import androidx.drawerlayout.widget.DrawerLayout;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.shuochen.R;
import com.shuochen.api.Api;
import com.shuochen.api.Models;
import com.shuochen.local.LocalEngine;
import com.shuochen.local.LocalStore;
import com.shuochen.util.Avatar;

import com.shuochen.util.Motion;
import com.shuochen.util.Config;
import com.shuochen.util.Fullscreen;
import com.shuochen.util.Layouts;
import com.shuochen.util.RemoteAssets;
import com.shuochen.util.Rounded;
import com.shuochen.util.T;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import com.shuochen.util.ToastUtil;

public class MainActivity extends androidx.appcompat.app.AppCompatActivity {

    private DrawerLayout drawerLayout;
    /** 当前是否处于“侧栏常驻”平板布局（窗口宽度 ≥600dp），用于窗口尺寸变化时切换 */
    private boolean tabletPinned = false;
    private RecyclerView rvChat, rvConversations;
    private ChatAdapter chatAdapter;
    private final List<Models.Conversation> conversations = new ArrayList<>();
    private final List<Models.Folder> folders = new ArrayList<>();
    private final List<SidebarRow> sidebarRows = new ArrayList<>();
    private final Set<Long> expandedFolders = new HashSet<>();
    private boolean foldersInitialized = false;
    private ConversationAdapter convAdapter;
    private android.widget.EditText convSearch;
    private TextView tvConversationsTitle;
    private View btnExitSelection;
    private View sidebarSelectionBar;
    private View sidebarBottomBar;
    private TextView btnBulkPin;
    private boolean sidebarSelectionMode = false;
    private final Set<Long> selectedConversations = new HashSet<>();
    private View emptyState;
    private TextView emptyBubble;
    private com.shuochen.util.BlinkAvatar emptyAvatar;   // 欢迎页矢量头像，按时段播放欢迎动画
    private EditText etInput;
    private ValueAnimator inputHeightAnim;
    private View inputBar;
    private boolean locationPromptedThisRun = false;
    private boolean waitingLocationSend = false;
    private boolean locationDeniedThisRun = false;
    private LinearLayout interactionHost;   // 交互卡片宿主：AI 提问卡 / 高危确认卡「输入栏就地变身」的容器
    private boolean interactionCardShowing = false;  // 交互卡是否正在宿主中显示（含其生命周期内的切对话保护）
    private View bottomGlow;   // 底部柔光晕，随输入栏显隐同步淡入淡出
    private final Handler inputBarHandler = new Handler(Looper.getMainLooper());
    private boolean inputBarHiddenState = false;
    private final Runnable inputBarShowRunnable = () -> {
        // 交互卡占据输入栏位置期间，禁止滚动回调把输入栏动画唤出，避免位置/变换冲突
        if (interactionCardShowing) return;
        inputBarHiddenState = false;
        animateInputBar(true);
    };
    private ImageButton btnSend;
    private android.widget.ImageView sendGlow;          // 处理态：慢速旋转的环形光效（叠在发送按钮上）
    private ObjectAnimator sendGlowSpin;               // 光环旋转动画
    /** 深度思考状态镜像，供 ChatAdapter 决定"正在处理"加载动画用哪个图标 */
    static boolean deepThinkingState = false;
    private boolean deepThinking = false;
    private View deepPill;
    private ImageView deepPillIcon;
    private TextView deepPillText;
    private View inputModelPill;
    private ImageView inputModelIcon;
    private TextView inputModelName;
    private ImageView emptyModelBadge;
    private View modelPill;
    /** 模型胶囊内联展开：宿主容器、列表面板、列表容器 */
    private FrameLayout modelMenuHost;
    private ScrollView modelMenuPanel;
    private LinearLayout modelMenuList;
    /** 列表是否处于展开态 */
    private boolean modelMenuOpen;
    /** 展开/收起动画（重复点击时先取消上一次，避免尺寸撕裂） */
    private android.animation.ValueAnimator modelMenuAnim;
    /** 收起时复用的胶囊原始宽高（展开前测得） */
    private int modelPillW, modelPillH;
    private View rightOverlay, scrim;
    private FrameLayout panelHost;
    /** 平板端右侧内容页容器：数据管理/定时任务/广场直接切换进右侧对话区 */
    private FrameLayout contentPageHost;
    private View panelFiles, panelSettings;
    private View offlineOverlay;
    private ConnectivityManager.NetworkCallback networkCallback;
    private long currentConvId = 0;
    /** 切走的对话运行态 UI 快照（流式消息/工具段/确认卡），切回进行中任务时完整恢复 */
    private final java.util.Map<Long, List<ChatAdapter.ChatItem>> liveSnapshots = new java.util.HashMap<>();
    private Api.SseHandle currentStream = null;
    private boolean processing = false;

    /** 云端登录/恢复后刷新本地会话列表 */
    private final BroadcastReceiver cloudReloadReceiver = new BroadcastReceiver() {
        @Override public void onReceive(android.content.Context context, Intent intent) {
            try { loadConversations(); } catch (Throwable ignored) { }
        }
    };

    /** QQ 机器人后台跑完一轮后刷新会话列表/当前会话 */
    private final BroadcastReceiver qqbotReceiver = new BroadcastReceiver() {
        @Override public void onReceive(android.content.Context ctx, Intent intent) {
            if (intent == null) return;
            long convId = intent.getLongExtra("conv_id", 0L);
            loadConversations();
            // 导入完成：直接切到刚导入的会话，用户不用在长列表里翻找
            if (com.shuochen.util.DeepSeekImporter.ACTION_IMPORTED.equals(intent.getAction())) {
                com.shuochen.util.CloudSync.requestSync(MainActivity.this);
                if (convId > 0 && !processing) {
                    selectConversation(convId);
                    return;
                }
            }
            if (convId > 0 && convId == currentConvId && !processing) {
                renderLocalHistory(LocalStore.get(MainActivity.this).listMessages(convId));
                forceScrollBottom();
            }
        }
    };
    /** 跨端实时同步：订阅引擎全局事件总线，接收网页端/QQ/定时任务等其它端发起的事件 */
    private final LocalEngine.EngineListener globalEventListener = new LocalEngine.EngineListener() {
        @Override public void onEvent(Models.Evt e) {
            handler.post(() -> onGlobalEvent(e));
        }
        @Override public void onDone() { }
        @Override public void onError(String msg) { }
    };

    /** 处理其它端产生的引擎事件：数据变更刷新列表；流式事件在对端发起(本端空闲)时渲染 */
    private void onGlobalEvent(Models.Evt e) {
        if (e == null || e.type == null) return;
        if ("__data_changed__".equals(e.type)) {
            // 本端正在发起当前会话：数据变更是自己造成的，跳过避免重复刷新/历史闪烁
            if (processing && e.convId == currentConvId) return;
            try { loadConversations(); } catch (Throwable ignored) { }
            return;
        }
        // 对端发来的用户消息：本端空闲且正查看该会话时，渲染成用户气泡
        if ("__user_message__".equals(e.type)) {
            if (processing && e.convId == currentConvId) return;  // 自己发的，sendContent 已渲染
            try { loadConversations(); } catch (Throwable ignored) { }
            if (e.convId > 0 && e.convId == currentConvId) {
                long rmid = 0L;
                try { if (e.name != null) rmid = Long.parseLong(e.name); } catch (Throwable ignored) { }
                chatAdapter.addUserImage(e.text, e.summary, rmid);
                forceScrollBottom();
            }
            return;
        }
        // 跨会话过滤：只渲染当前正在查看的会话
        if (e.convId != 0 && e.convId != currentConvId) return;
        // 本端正在发起同一会话时，startLocalStream 的 listener 已在渲染，跳过副本避免重复
        if (processing) return;
        // 对端发起的流式事件：借 handleEvent 渲染到当前会话
        handleEvent(e);
    }

    private boolean networkOffline = false;
    private ImageView settingsAvatar;
    private android.app.Dialog settingsDialog;   // 平板端设置弹窗（真 Dialog，附着在主界面上）——全程只创建一次
    private SettingsUi settingsDialogUi;          // 弹窗内容构建器，用于接收头像选择回调
    private android.widget.FrameLayout settingsPageContainer;  // 弹窗内容容器，子页面以 View 压栈切换
    // 页面栈：栈底是设置主页，往上是子页面/深层页面
    private final java.util.ArrayList<SettingsPageEntry> settingsPageStack = new java.util.ArrayList<>();

    /** 设置弹窗内的一页 */
    private static class SettingsPageEntry {
        android.view.View view;
        Object inst;                 // buildDialog 返回的 View 的 tag（页面游离实例，用于清理后台）
        Class<?> pageCls;            // 页面类（反射调用清理方法）
        Runnable onPopped;           // 该页被弹出（返回）后执行，父页面可借此刷新列表
    }
    private final Handler handler = new Handler(Looper.getMainLooper());

    /* ===== 临时命令行会话：侧边栏圆形按钮 + 实时状态弹窗 ===== */
    private final com.shuochen.util.CommandSessionManager.Listener cmdSessionListener =
            this::onCmdSessionChanged;
    private android.app.Dialog cmdSessionDialog;      // 当前打开的会话弹窗（空=未打开）
    private TextView cmdSessionStatusView, cmdSessionBodyView;  // 弹窗内状态行/命令列表
    private ScrollView cmdSessionScroll;              // 弹窗滚动容器（用于自动滚到底部）
    private View cmdSessionToBottomBtn;               // 右下角「回到底部」按钮
    private boolean cmdSessionFollowBottom = true;    // 是否跟随底部（用户上滑看历史时暂停）
    private boolean cmdSessionBtnVisible = false;     // 按钮当前可见性（避免重复 setVisibility）

    private boolean scrollQueued = false;
    private boolean userTouching = false;   // 用户手指正在操作滚动（区分程序自动滚动）
    private boolean userScrolledUp = false; // 用户已上翻离开底部：自动跟随暂停，回到底部附近自动恢复
    private int density;
    private String pendingSaveName, pendingSaveContent;
    private byte[] pendingSaveData;
    private String pendingImageDataUrl;
    private FrameLayout pendingImageHost;
    private String pendingFileText = "";
    private String pendingFileName = "";
    private long pendingFileSize = 0L;
    private FrameLayout pendingFileHost;
    private Uri cameraOutputUri;
    private ActivityResultLauncher<String> photoPermLauncher;
    private ActivityResultLauncher<String> cameraPermLauncher;
    private ActivityResultLauncher<Uri> cameraLauncher;
    private ActivityResultLauncher<String[]> fileLauncher;
    private BottomSheetDialog photoSheet;
    private final java.util.concurrent.ConcurrentHashMap<Uri, Bitmap> photoCache = new java.util.concurrent.ConcurrentHashMap<>();

    @android.annotation.SuppressLint("CutPasteId")
    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        // 首次使用：先同意许可协议；必须登录/注册后才能进入主界面。
        if (!com.shuochen.util.LicenseStore.isAccepted(this)) {
            startActivity(new Intent(this, LicenseActivity.class));
            finish();
            return;
        }
        if (!com.shuochen.util.CloudSync.isLoggedIn(this)) {
            startActivity(new Intent(this, LoginActivity.class));
            finish();
            return;
        }
        // 本地模式：未配置接口且未跳过时先进配置页
        if (!Config.isConfigured(this) && !Config.isSkipped(this)) {
            startActivity(new android.content.Intent(this, ConfigActivity.class));
            finish();
            return;
        }
        setContentView(R.layout.activity_main);
        maybeAskLocationOnLaunch();
        density = Math.round(getResources().getDisplayMetrics().density);
        Fullscreen.applyIfTablet(this);   // 平板：全屏（无状态栏/导航栏）
        // 文案由服务端下发：先套已有文案，返回后再整体刷一次
        T.load(this);
        T.bind(getWindow().getDecorView());
        T.applyAppLabel(this);
        T.onReady(() -> T.applyAppLabel(MainActivity.this));
        photoPermLauncher = registerForActivityResult(
                new ActivityResultContracts.RequestPermission(), granted -> {
                    if (granted) showPhotoSheet();
                    else ToastUtil.show(this, "photo_permission_denied");
                });
        cameraPermLauncher = registerForActivityResult(
                new ActivityResultContracts.RequestPermission(), granted -> {
                    if (granted) launchCamera();
                    else ToastUtil.show(this, "没有相机权限，无法拍照");
                });
        cameraLauncher = registerForActivityResult(
                new ActivityResultContracts.TakePicture(), ok -> {
                    if (ok && cameraOutputUri != null) processImage(cameraOutputUri);
                    else ToastUtil.show(this, "已取消拍照");
                });
        fileLauncher = registerForActivityResult(
                new ActivityResultContracts.OpenDocument(), uri -> {
                    if (uri != null) handlePickedFile(uri);
                });
        // 后台任务权限一站式引导（仅首次）：通知权限 + 省电无限制（电池优化白名单）
        requestTaskPermissions();

        drawerLayout = findViewById(R.id.drawerLayout);
        rvChat = findViewById(R.id.rvChat);
        emptyState = findViewById(R.id.emptyState);
        etInput = findViewById(R.id.etInput);
        setupInputHeightAnimation();
        btnSend = findViewById(R.id.btnSend);
        deepPill = findViewById(R.id.deepPill);
        deepThinking = com.shuochen.util.Config.isDeepThinking(this);
        deepThinkingState = deepThinking;
        deepPillIcon = findViewById(R.id.deepPillIcon);
        deepPillText = findViewById(R.id.deepPillText);
        deepPill.setOnClickListener(v -> toggleDeepThinking());
        inputModelPill = findViewById(R.id.inputModelPill);
        inputModelIcon = findViewById(R.id.inputModelIcon);
        inputModelName = findViewById(R.id.inputModelName);
        emptyModelBadge = findViewById(R.id.emptyModelBadge);
        inputModelPill.setOnClickListener(v -> showInputModelPicker());
        prefetchDeepIcons();
        refreshDeepPill();
        T.onReady(() -> refreshDeepPill());
        modelPill = findViewById(R.id.modelPill);
        modelMenuHost = findViewById(R.id.modelMenuHost);
        modelMenuPanel = findViewById(R.id.modelMenuPanel);
        modelMenuPanel.setVerticalScrollBarEnabled(false);
        modelMenuList = findViewById(R.id.modelMenuList);
        findViewById(R.id.btnNewChat).setOnClickListener(v -> newConversation());
        findViewById(R.id.btnSwitchModel).setOnClickListener(v -> toggleModelMenu());
        emptyBubble = findViewById(R.id.emptyBubble);
        refreshModelPill();
        rightOverlay = findViewById(R.id.rightOverlay);
        scrim = findViewById(R.id.scrim);
        panelHost = (FrameLayout) findViewById(R.id.panelHost);
        contentPageHost = (FrameLayout) findViewById(R.id.contentPageHost);
        inputBar = findViewById(R.id.inputBar);
        // 模型胶囊放到输入栏右下角（图片/发送键左侧），符合“在输入框右下角直接切换”的使用习惯
        try {
            View modelPillView = findViewById(R.id.inputModelPill);
            View imageBtn = findViewById(R.id.btnAdd);
            if (modelPillView != null && imageBtn != null
                    && modelPillView.getParent() instanceof android.widget.LinearLayout
                    && imageBtn.getParent() == modelPillView.getParent()) {
                android.widget.LinearLayout row = (android.widget.LinearLayout) modelPillView.getParent();
                int idx = row.indexOfChild(imageBtn);
                row.removeView(modelPillView);
                row.addView(modelPillView, Math.max(0, idx - 1));
            }
        } catch (Throwable ignored) {}
        interactionHost = findViewById(R.id.interactionHost);
        bottomGlow = findViewById(R.id.bottomGlow);
        chatAdapter = new ChatAdapter();
        chatAdapter.setImageOpenListener((path, name) -> openImage(path, name));
        chatAdapter.setRegenerateListener(this::regenerateChat);
        chatAdapter.setQuoteListener(this::quoteToInput);
        // 高危命令确认：UI 按钮 -> LocalEngine 应答（跨线程解锁等待中的工具调用）
        chatAdapter.setCommandConfirmListener((cmdId, allow) -> com.shuochen.local.LocalEngine.respondShellConfirm(cmdId, allow));
        // AI 提问卡：UI 点选确定 -> LocalEngine 应答（解锁 ask_user 等待；漏接会导致提交后引擎死等）
        chatAdapter.setAskCardListener((askId, answer, isOther, otherText) ->
                com.shuochen.local.LocalEngine.respondAsk(askId, answer, isOther, otherText));
        rvChat.setLayoutManager(new LinearLayoutManager(this));
        rvChat.setAdapter(chatAdapter);
        tuneList(rvChat);
        setupChatBottomInset();
        setupInputBarScrollHide();

        rvConversations = findViewById(R.id.rvConversations);
        rvConversations.setLayoutManager(new LinearLayoutManager(this));
        tuneList(rvConversations);
        convAdapter = new ConversationAdapter();
        rvConversations.setAdapter(convAdapter);
        convSearch = findViewById(R.id.etConvSearch);
        if (convSearch != null) {
            convSearch.addTextChangedListener(new android.text.TextWatcher() {
                @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
                @Override public void onTextChanged(CharSequence s, int a, int b, int c) { }
                @Override public void afterTextChanged(android.text.Editable e) {
                    loadConversations();
                }
            });
        }

        tvConversationsTitle = findViewById(R.id.tvConversationsTitle);
        btnExitSelection = findViewById(R.id.btnExitSelection);
        sidebarSelectionBar = findViewById(R.id.sidebarSelectionBar);
        sidebarBottomBar = findViewById(R.id.sidebarBottomBar);
        btnBulkPin = findViewById(R.id.btnBulkPin);
        if (btnExitSelection != null) btnExitSelection.setOnClickListener(v -> exitSelectionMode());
        if (btnBulkPin != null) {
            btnBulkPin.setOnClickListener(v -> bulkPinSelected());
            btnBulkPin.setCompoundDrawablesRelativeWithIntrinsicBounds(R.drawable.ic_pin, 0, 0, 0);
            btnBulkPin.setCompoundDrawablePadding(dp(4));
            btnBulkPin.setCompoundDrawableTintList(android.content.res.ColorStateList.valueOf(
                    ContextCompat.getColor(this, R.color.primary)));
        }
        View btnBulkDelete = findViewById(R.id.btnBulkDelete);
        if (btnBulkDelete != null) {
            btnBulkDelete.setOnClickListener(v -> bulkDeleteSelected());
            if (btnBulkDelete instanceof TextView) {
                TextView del = (TextView) btnBulkDelete;
                del.setCompoundDrawablesRelativeWithIntrinsicBounds(R.drawable.ic_delete, 0, 0, 0);
                del.setCompoundDrawablePadding(dp(4));
                del.setCompoundDrawableTintList(android.content.res.ColorStateList.valueOf(
                        ContextCompat.getColor(this, R.color.err)));
            }
        }

        findViewById(R.id.btnMenu).setOnClickListener(v -> drawerLayout.openDrawer(androidx.core.view.GravityCompat.START));
        drawerLayout.setScrimColor(0x66000000);   // 侧边栏抽屉背后：半透明黑罩（无模糊），与右面板 scrim 同色
        findViewById(R.id.btnNavFiles).setOnClickListener(v -> { closeNav(); openFilesPanel(); });
        findViewById(R.id.btnNavSettings).setOnClickListener(v -> { closeNav(); openSettingsFullscreen(); });
        findViewById(R.id.btnNavNewChat).setOnClickListener(v -> { closeNav(); newConversation(); });
        // 侧边栏「更多」折叠：默认收起，点击展开技能广场 / 人格广场
        View navMoreToggle = findViewById(R.id.navMoreToggle);
        View navMoreExpanded = findViewById(R.id.navMoreExpanded);
        ImageView navMoreArrow = findViewById(R.id.navMoreArrow);
        if (navMoreToggle != null && navMoreExpanded != null) {
            navMoreToggle.setOnClickListener(v -> animateNavMore(navMoreExpanded, navMoreArrow));
        }
        View btnSkillPlaza = findViewById(R.id.btnSkillPlaza);
        if (btnSkillPlaza != null) btnSkillPlaza.setOnClickListener(v -> openPlaza("skill"));
        View btnPersonaPlaza = findViewById(R.id.btnPersonaPlaza);
        if (btnPersonaPlaza != null) btnPersonaPlaza.setOnClickListener(v -> openPlaza("persona"));
        // 数据管理 / 定时任务：直接入口（不折叠）
        View btnDataManager = findViewById(R.id.btnDataManager);
        if (btnDataManager != null) btnDataManager.setOnClickListener(v -> openDataManager());
        View btnScheduleShortcut = findViewById(R.id.btnScheduleShortcut);
        if (btnScheduleShortcut != null) btnScheduleShortcut.setOnClickListener(v -> openScheduler());
        // 聊天胶囊左侧图标：1200px 原图固有尺寸过大会把胶囊撑满侧边栏，此处按 18dp 缩放后注入
        try {
            TextView chatPill = findViewById(R.id.btnNavNewChat);
            if (chatPill != null) {
                Bitmap bmp = BitmapFactory.decodeResource(getResources(), R.drawable.ic_nav_chat_pill);
                if (bmp != null) {
                    int iconPx = dp(18);
                    Bitmap scaled = Bitmap.createScaledBitmap(bmp, iconPx, iconPx, true);
                    if (scaled != bmp) bmp.recycle();
                    Drawable d = new BitmapDrawable(getResources(), scaled);
                    d.setTint(ContextCompat.getColor(this, R.color.primary));
                    chatPill.setCompoundDrawablesRelativeWithIntrinsicBounds(d, null, null, null);
                    chatPill.setCompoundDrawablePadding(dp(6));
                }
            }
        } catch (Throwable ignored) {
        }
        // 临时命令会话按钮：AI 执行命令期间显示，点开实时状态弹窗
        View btnCmd = findViewById(R.id.btnCmdSession);
        if (btnCmd != null) {
            animateClick(btnCmd);
            btnCmd.setOnClickListener(v -> openCmdSessionDialog());
        }
        com.shuochen.util.CommandSessionManager.get(this).addListener(cmdSessionListener);
        showLastCrashIfAny();
        animateClick(findViewById(R.id.btnMenu));
        animateClick(findViewById(R.id.btnNavNewChat));

        applyTabletLayout();
        btnSend.setOnClickListener(v -> {
            if (processing) stopGeneration();
            else sendMessage();
        });
        scrim.setOnClickListener(v -> closePanel());
        pendingImageHost = (FrameLayout) findViewById(R.id.pendingImageHost);
        pendingFileHost = (FrameLayout) findViewById(R.id.pendingFileHost);
        findViewById(R.id.btnAdd).setOnClickListener(v -> showAttachSheet());
        // 先显示欢迎页，历史会话在后台查库，避免几百条对话把冷启动卡成“未响应”。
        loadConversationsAsync();
        selectConversation(0);
        checkUpdate(true);
        offlineOverlay = findViewById(R.id.offlineOverlay);
        findViewById(R.id.btnRetry).setOnClickListener(v -> retryNetwork());
        // 不再用覆盖层打断聊天：登录/同步自身有超时和静默重试，断网时继续展示本地历史。
        if (offlineOverlay != null) offlineOverlay.setVisibility(View.GONE);


        // 去服务端化：原“后台轮询服务端 AI 下发终端任务”的前台服务已无意义（Config.BASE 为空，
        // 轮询只会对空 URL 抛异常被吞 + 前台服务常驻通知栏 + START_STICKY 反复拉起），不再自动启动。
        // 终端功能改由 TerminalManager 在 TerminalActivity 内本地直连执行，无需该服务。

        // 欢迎页 AI 头像：自绘矢量表情（自定义眼睛），挂载后按时段播放欢迎动画
        emptyAvatar = findViewById(R.id.emptyAvatar);
        // 侧边栏标题左侧图标：使用软件图标，并按显示尺寸自动加圆角
        applyAppIconRounded(findViewById(R.id.navHomeAvatar));
        // 侧边栏品牌名 "StRCode"：仅给 "Code" 换专属打字机字体
        android.widget.TextView navBrand = findViewById(R.id.navHomeBrand);
        if (navBrand != null) navBrand.setText(com.shuochen.util.BrandFont.stylize(this, T.get(this, "app_name")));

        // 图标不内置，统一从服务端拉取
        RemoteAssets assets = RemoteAssets.get();
        // 裁掉服务端 PNG 的透明边后再按控件+padding 绘制，保证两个按钮大小稳定
        assets.intoTrimmed(findViewById(R.id.btnSend), "btn_send");        // 撑满 46dp
        initSendGlow();
        assets.into(findViewById(R.id.offlineIcon), "ic_offline");
        T.onReady(() -> chatAdapter.notifyDataSetChanged());

        // QQ 机器人回合结束广播（同包，禁止外部伪造）
        try {
            IntentFilter f = new IntentFilter(com.shuochen.local.QqBot.ACTION_TURN_DONE);
            f.addAction(com.shuochen.util.DeepSeekImporter.ACTION_IMPORTED);
            androidx.core.content.ContextCompat.registerReceiver(this, qqbotReceiver, f,
                    androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED);
            androidx.core.content.ContextCompat.registerReceiver(this, cloudReloadReceiver,
                    new IntentFilter("com.shuochen.CLOUD_RELOADED"),
                    androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED);
        } catch (Throwable ignored) { }

        // 跨端实时同步：订阅引擎全局事件总线（接收网页端等其它端发起的对话）
        try { LocalEngine.subscribe(LocalEngine.ALL_CONV, globalEventListener); } catch (Throwable ignored) { }

        // AI 文件统一存 /storage/emulated/0/deepseek_feiwu_v1：进入软件自动申请存储权限，授权后自动创建目录
        ensureStorageAccess();
    }

    @Override protected void onResume() {
        super.onResume();
        if (isFinishing()) return;
        if (!com.shuochen.util.CloudSync.isLoggedIn(this)) {
            startActivity(new Intent(this, LoginActivity.class));
            finish();
            return;
        }
        // 主题/语言切换后，底层 Activity 可能还没换资源：重建一次，避免“切了跟没切一样”
        boolean themeOld = com.shuochen.util.ThemeUtil.needsRecreate(this);
        boolean localeOld = com.shuochen.util.LocaleUtil.needsRecreate(this);
        if ((themeOld && com.shuochen.util.ThemeUtil.allowResync(this))
                || (localeOld && com.shuochen.util.LocaleUtil.allowLocaleResync(this))) {
            recreate();
            return;
        }
        refreshModelPill();
        if (com.shuochen.util.Config.getAvatar(this) != null
                && !com.shuochen.util.Config.getAvatar(this).isEmpty()) {
            applyUserAvatar(findViewById(R.id.navHomeAvatar));
        }
        // 后台（QQ 机器人）可能新建了会话，回到前台刷新列表
        try { loadConversations(); } catch (Throwable ignored) { }
        // 注销冷静期到期：联网删除云端账号与本机会话，避免用户以为账号还在。
        if (com.shuochen.util.CloudSync.deleteDue(this) > 0
                && System.currentTimeMillis() >= com.shuochen.util.CloudSync.deleteDue(this)) {
            new Thread(() -> {
                if (com.shuochen.util.CloudSync.checkDeleteDue(this)) {
                    runOnUiThread(() -> {
                        ToastUtil.showText(this, "", "账号注销冷静期已结束，云端账号已删除");
                        loadConversations();
                    });
                }
            }, "cloud-delete-due").start();
        }
        // 弹窗/其它页面关闭后系统可能把状态栏恢复出来，这里再隐一次
        Fullscreen.applyIfTablet(this);
        // 从“所有文件访问”设置页返回：已授权就补建 shuochen 目录
        if (com.shuochen.util.StoragePaths.hasFullAccess(this)) {
            com.shuochen.util.StoragePaths.ensureRoots();
        }
        // 桌面宠物：已启用且已授权悬浮窗时，回到前台确保它在运行
        try { com.shuochen.service.PetService.start(this); } catch (Throwable ignored) { }
        maybeAskPetOverlay();
        // 停在欢迎页时，每次回到前台按当前时段播放一次欢迎动画
        playWelcomeAnimation();
    }


    /** 宠物默认启用；首次回到主界面时引导一次悬浮窗授权，之后不再打扰，可从设置重新开启。 */
    private void maybeAskPetOverlay() {
        try {
            if (!com.shuochen.util.PetStore.isEnabled(this)) return;
            if (com.shuochen.service.PetService.canOverlay(this)) return;
            android.content.SharedPreferences sp = getSharedPreferences("deepseek_pet", MODE_PRIVATE);
            if (sp.getBoolean("overlay_asked_v1", false)) return;
            sp.edit().putBoolean("overlay_asked_v1", true).apply();
            com.shuochen.util.AppDialog.confirm(this, T.get(this, "settings_pet"),
                    T.get(this, "pet_overlay_body"), T.get(this, "common_cancel"), null,
                    T.get(this, "pet_overlay_go"), false, () -> {
                        try {
                            startActivity(new Intent(android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                    android.net.Uri.parse("package:" + getPackageName())));
                        } catch (Throwable t) {
                            ToastUtil.show(this, "pet_overlay_fail");
                        }
                    });
        } catch (Throwable ignored) { }
    }

    /**
     * 点击悬浮 AI 名称胶囊：胶囊原地形变展开为模型列表（不使用独立弹窗）。
     * 展开时对胶囊 -> 卡片的宽高做连续插值，胶囊文字淡出、列表淡入，视觉上胶囊自身被"拉长"成列表；
     * 收起时反过来缩回胶囊。列表最多 6 行（并受屏幕 38% 高度约束），超出滚动。
     */
    private void toggleModelMenu() {
        if (modelMenuOpen) {
            closeModelMenu(false);
        } else {
            openModelMenu();
        }
    }

    private void openModelMenu() {
        final java.util.List<String> models = Config.getModels(this);
        if (models.isEmpty()) {
            ToastUtil.show(this, "model_menu_empty");
            Intent cfg = new Intent(this, ConfigActivity.class);
            cfg.putExtra("force", true);
            startActivity(cfg);
            return;
        }
        if (modelMenuAnim != null) modelMenuAnim.cancel();
        buildModelMenuRows(models);

        // 起点取胶囊当前实际尺寸，保证形变从"胶囊"长出来而不是从零尺寸
        modelPillW = modelPill.getWidth() > 0 ? modelPill.getWidth() : dp(96);
        modelPillH = modelPill.getHeight() > 0 ? modelPill.getHeight() : dp(46);

        int screenW = getResources().getDisplayMetrics().widthPixels;
        int screenH = getResources().getDisplayMetrics().heightPixels;
        int rowH = dp(40);
        int endW = Math.max(Math.min(dp(220), Math.round(screenW * 0.62f)), modelPillW);
        int endH = Math.min(Math.min(models.size(), 6) * rowH + dp(12),
                Math.min(dp(300), Math.round(screenH * 0.38f)));
        endH = Math.max(endH, modelPillH);

        modelMenuPanel.setVisibility(View.VISIBLE);
        modelMenuPanel.setScrollY(0);
        modelMenuPanel.setAlpha(0f);
        // 面板底色与胶囊一致（纯色 + 边框），圆角从"胶囊半高"平滑收敛到卡片圆角
        android.graphics.drawable.GradientDrawable panelBg = new android.graphics.drawable.GradientDrawable();
        panelBg.setShape(android.graphics.drawable.GradientDrawable.RECTANGLE);
        panelBg.setColor(ContextCompat.getColor(this, R.color.chip_solid));
        panelBg.setStroke(dp(1), ContextCompat.getColor(this, R.color.border));
        panelBg.setCornerRadius(modelPillH / 2f);
        modelMenuPanel.setBackground(panelBg);
        modelMenuOpen = true;
        animateModelPanel(modelPillW, modelPillH, endW, endH, true);
    }

    /** 收起：面板缩回胶囊尺寸后再隐藏，胶囊文字回淡入 */
    private void closeModelMenu(boolean immediate) {
        if (!modelMenuOpen) return;
        modelMenuOpen = false;
        if (modelMenuAnim != null) modelMenuAnim.cancel();
        if (immediate) {
            modelMenuPanel.setVisibility(View.GONE);
            modelMenuPanel.setAlpha(1f);
            modelPill.setVisibility(View.VISIBLE);
            modelPill.setAlpha(1f);
            return;
        }
        int fromW = modelMenuPanel.getWidth() > 0 ? modelMenuPanel.getWidth() : dp(220);
        int fromH = modelMenuPanel.getHeight() > 0 ? modelMenuPanel.getHeight() : dp(46);
        int toW = modelPillW > 0 ? modelPillW : dp(96);
        int toH = modelPillH > 0 ? modelPillH : dp(46);
        animateModelPanel(fromW, fromH, toW, toH, false);
    }

    /**
     * 尺寸形变动画：宽高同步插值，Decelerate 插值让末端收得柔和；
     * 展开途中胶囊先淡出、面板随后淡入，避免两段文字叠在同一点位。
     */
    private void animateModelPanel(int fromW, int fromH, final int toW, final int toH, final boolean opening) {
        ViewGroup.LayoutParams lp = modelMenuPanel.getLayoutParams();
        lp.width = fromW;
        lp.height = fromH;
        modelMenuPanel.setLayoutParams(lp);
        if (opening) {
            modelPill.setVisibility(View.VISIBLE);
            modelPill.setAlpha(1f);
        }

        android.animation.ValueAnimator va = android.animation.ValueAnimator.ofFloat(0f, 1f);
        va.setDuration(opening ? 240L : 200L);
        va.setInterpolator(new android.view.animation.DecelerateInterpolator(1.7f));
        va.addUpdateListener(a -> {
            float t = (float) a.getAnimatedValue();
            ViewGroup.LayoutParams p = modelMenuPanel.getLayoutParams();
            p.width = Math.round(fromW + (toW - fromW) * t);
            p.height = Math.round(fromH + (toH - fromH) * t);
            modelMenuPanel.setLayoutParams(p);
            float rPill = (modelPillH > 0 ? modelPillH : dp(46)) / 2f;
            float rCard = dp(20);
            float r0 = opening ? rPill : rCard;
            float r1 = opening ? rCard : rPill;
            android.graphics.drawable.Drawable bg = modelMenuPanel.getBackground();
            if (bg instanceof android.graphics.drawable.GradientDrawable) {
                ((android.graphics.drawable.GradientDrawable) bg).setCornerRadius(r0 + (r1 - r0) * t);
            }
            if (opening) {
                modelPill.setAlpha(Math.max(0f, 1f - t * 2.6f));
                modelMenuPanel.setAlpha(Math.min(1f, Math.max(0f, (t - 0.15f) / 0.55f)));
            } else {
                modelMenuPanel.setAlpha(Math.max(0f, 1f - t * 1.5f));
                modelPill.setAlpha(Math.min(1f, Math.max(0f, (t - 0.5f) / 0.5f)));
            }
        });
        va.addListener(new android.animation.AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(android.animation.Animator animation) {
                ViewGroup.LayoutParams p = modelMenuPanel.getLayoutParams();
                p.width = toW;
                p.height = toH;
                modelMenuPanel.setLayoutParams(p);
                if (opening) {
                    modelPill.setVisibility(View.INVISIBLE);
                    modelMenuPanel.setAlpha(1f);
                } else {
                    modelMenuPanel.setVisibility(View.GONE);
                    modelMenuPanel.setAlpha(1f);
                    modelPill.setVisibility(View.VISIBLE);
                    modelPill.setAlpha(1f);
                }
            }
        });
        modelMenuAnim = va;
        va.start();
    }

    /** 列表行：当前模型加粗高亮，点选即切换并收起 */
    private void buildModelMenuRows(java.util.List<String> models) {
        final String cur = Config.getModel(this);
        int rowH = dp(40);
        modelMenuList.removeAllViews();
        for (final String m : models) {
            final boolean on = m.equals(cur);
            TextView row = new TextView(this);
            row.setText(m);
            row.setSingleLine(true);
            row.setEllipsize(android.text.TextUtils.TruncateAt.END);
            row.setTextSize(13);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(12), 0, dp(12), 0);
            row.setTextColor(ContextCompat.getColor(this, R.color.text_primary));
            if (on) {
                row.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
                row.setBackgroundResource(R.drawable.chat_pill_bg);
            }
            row.setOnClickListener(v -> {
                if (!m.equals(Config.getModel(this)) || Config.isLocalMode(this)) {
                    Config.setLocalModelEnabled(this, false);
                    Config.setModel(this, m);
                    applyModelChanged();
                }
                closeModelMenu(false);
            });
            LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, rowH);
            rowLp.topMargin = dp(2);
            modelMenuList.addView(row, rowLp);
        }
    }

    /** 点空白处（聊天区/输入框/侧栏）收起已展开的列表 */
    @Override
    public boolean dispatchTouchEvent(android.view.MotionEvent ev) {
        if (modelMenuOpen && ev.getAction() == android.view.MotionEvent.ACTION_DOWN
                && modelMenuHost != null) {
            int[] loc = new int[2];
            modelMenuHost.getLocationOnScreen(loc);
            float x = ev.getRawX(), y = ev.getRawY();
            boolean inside = x >= loc[0] && x <= loc[0] + modelMenuHost.getWidth()
                    && y >= loc[1] && y <= loc[1] + modelMenuHost.getHeight();
            if (!inside) closeModelMenu(false);
        }
        return super.dispatchTouchEvent(ev);
    }

    /** 悬浮模型胶囊刷新：从 Config 读取当前模型 */
    private void refreshModelPill() {
        if (emptyBubble != null) {
            try {
                int hour = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY);
                String key;
                if (hour >= 5 && hour < 12) key = "welcome_morning";       // 早上
                else if (hour >= 18 && hour < 24) key = "welcome_evening";   // 晚上
                else if (hour >= 0 && hour < 5) key = "welcome_late";        // 凌晨
                else key = "welcome_bubble";                                  // 白天：保留原问候
                emptyBubble.setText(String.format(Locale.CHINA, T.get(this, key), Config.getModel(this)));
            } catch (Exception e) {
                emptyBubble.setText(Config.getModel(this));
            }
        }
        refreshInputModel();
    }

    /** 刷新输入框左下角模型胶囊与欢迎页模型徽标 */
    private void refreshInputModel() {
        if (inputModelName == null || inputModelIcon == null) return;
        boolean local = com.shuochen.util.Config.isLocalMode(this);
        boolean configured = com.shuochen.util.Config.isModelConfigured(this) || local;
        String label;
        if (local) {
            String p = com.shuochen.util.Config.getLocalModelPath(this);
            String file = p == null ? "" : new java.io.File(p).getName();
            label = file.isEmpty() ? "本地模型未就绪" : "本地 · " + file;
        } else if (com.shuochen.util.Config.isModelConfigured(this)) {
            label = com.shuochen.util.Config.getModel(this);
        } else {
            label = "选择模型";
        }
        inputModelName.setText(label);
        inputModelName.setTextColor(ContextCompat.getColor(this,
                configured ? R.color.text_primary : R.color.text_secondary));
        int res = com.shuochen.util.ModelBrand.iconRes(this,
                com.shuochen.util.Config.getModel(this),
                com.shuochen.util.Config.isModelConfigured(this), local);
        inputModelIcon.setImageResource(res);
        if (emptyModelBadge != null) {
            emptyModelBadge.setVisibility(configured ? View.VISIBLE : View.GONE);
            emptyModelBadge.setImageResource(res);
        }
    }

    /** 输入框左下角：选择云端已保存模型或本地 GGUF */
    private void showInputModelPicker() {
        final java.util.List<String> models = com.shuochen.util.Config.getModels(this);
        final boolean localMode = com.shuochen.util.Config.isLocalMode(this);
        final String cur = com.shuochen.util.Config.getModel(this);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundResource(R.drawable.menu_bg);
        int pad = dp(16);
        root.setPadding(pad, dp(14), pad, dp(10));

        TextView title = new TextView(this);
        title.setText(T.get(this, "model_switch"));
        title.setTextSize(17);
        title.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        title.setTextColor(ContextCompat.getColor(this, R.color.text_primary));
        root.addView(title);

        TextView sub = new TextView(this);
        sub.setText(T.get(this, "model_switch_desc"));
        sub.setTextSize(11);
        sub.setTextColor(ContextCompat.getColor(this, R.color.text_secondary));
        LinearLayout.LayoutParams subLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        subLp.topMargin = dp(3);
        subLp.bottomMargin = dp(8);
        root.addView(sub, subLp);

        ScrollView sv = new ScrollView(this);
        sv.setVerticalScrollBarEnabled(false);
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        sv.addView(list, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        LinearLayout.LayoutParams svLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        root.addView(sv, svLp);

        final android.app.Dialog[] dlgRef = new android.app.Dialog[1];

        for (final String m : models) {
            boolean on = !localMode && m.equals(cur);
            list.addView(modelPickerRow(m, m, on, () -> {
                com.shuochen.util.Config.setLocalModelEnabled(this, false);
                com.shuochen.util.Config.setModel(this, m);
                applyModelChanged();
                if (dlgRef[0] != null) dlgRef[0].dismiss();
            }));
        }

        String lp = com.shuochen.util.Config.getLocalModelPath(this);
        String localFile = lp == null ? "" : new java.io.File(lp).getName();
        String localLabel = localFile.isEmpty() ? "本地模型（未选择文件）" : "本地 · " + localFile;
        list.addView(modelPickerRow(localLabel, "本地 GGUF · 离线推理",
                localMode && !localFile.isEmpty(), () -> {
                    if (localFile.isEmpty()) {
                        ToastUtil.show(this, "请先在设置中选择本地 GGUF 模型");
                        if (dlgRef[0] != null) dlgRef[0].dismiss();
                        openSettingsFullscreen();
                        return;
                    }
                    com.shuochen.util.Config.setLocalModelEnabled(this, true);
                    applyModelChanged();
                    if (dlgRef[0] != null) dlgRef[0].dismiss();
                }));

        LinearLayout footer = new LinearLayout(this);
        footer.setOrientation(LinearLayout.HORIZONTAL);
        footer.setGravity(Gravity.END);
        LinearLayout.LayoutParams footerLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        footerLp.topMargin = dp(8);
        root.addView(footer, footerLp);

        TextView manage = new TextView(this);
        manage.setText(T.get(this, "model_manage"));
        manage.setTextSize(13);
        manage.setTextColor(ContextCompat.getColor(this, R.color.text_secondary));
        manage.setPadding(dp(10), dp(9), dp(10), dp(9));
        manage.setOnClickListener(v -> {
            if (dlgRef[0] != null) dlgRef[0].dismiss();
            openConfigModel();
        });
        footer.addView(manage);

        TextView cancel = new TextView(this);
        cancel.setText(T.get(this, "common_cancel"));
        cancel.setTextSize(13);
        cancel.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        cancel.setTextColor(ContextCompat.getColor(this, R.color.text_primary));
        cancel.setPadding(dp(14), dp(9), dp(14), dp(9));
        cancel.setOnClickListener(v -> { if (dlgRef[0] != null) dlgRef[0].dismiss(); });
        footer.addView(cancel);

        android.app.Dialog dlg = new android.app.Dialog(this);
        dlg.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE);
        dlg.setContentView(root);
        dlg.setCanceledOnTouchOutside(true);
        android.view.Window w = dlg.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT));
            int width = (int) (getResources().getDisplayMetrics().widthPixels * 0.90f);
            int height = Math.min(dp(420),
                    (int) (getResources().getDisplayMetrics().heightPixels * 0.62f));
            // 必须给固定高度：ScrollView 使用 weight=1，如果对话框是 WRAP_CONTENT，
            // 它的高度会被算成 0，用户只能看到标题和底部按钮，看不到任何模型。
            w.setLayout(Math.min(width, dp(420)), height);
        }
        dlgRef[0] = dlg;
        dlg.show();
        if (w != null) {
            int width = (int) (getResources().getDisplayMetrics().widthPixels * 0.90f);
            int height = Math.min(dp(420),
                    (int) (getResources().getDisplayMetrics().heightPixels * 0.62f));
            w.setLayout(Math.min(width, dp(420)), height);
        }
    }

    private View modelPickerRow(String label, String subtitle, boolean selected, Runnable onClick) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(10), dp(9), dp(10), dp(9));
        row.setBackgroundResource(selected ? R.drawable.chat_pill_bg : android.R.color.transparent);
        row.setOnClickListener(v -> onClick.run());

        ImageView icon = new ImageView(this);
        boolean local = subtitle != null && subtitle.contains("GGUF");
        icon.setImageResource(com.shuochen.util.ModelBrand.iconRes(this,
                label.replace("本地 · ", ""), !local, local));
        row.addView(icon, new LinearLayout.LayoutParams(dp(26), dp(26)));

        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tlp.leftMargin = dp(10);
        row.addView(texts, tlp);

        TextView name = new TextView(this);
        name.setText(label);
        name.setTextSize(13);
        name.setSingleLine(true);
        name.setEllipsize(android.text.TextUtils.TruncateAt.END);
        name.setTextColor(ContextCompat.getColor(this, R.color.text_primary));
        if (selected) name.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        texts.addView(name);

        if (subtitle != null && !subtitle.isEmpty()) {
            TextView st = new TextView(this);
            st.setText(subtitle);
            st.setTextSize(10);
            st.setTextColor(ContextCompat.getColor(this, R.color.text_secondary));
            texts.addView(st);
        }

        TextView check = new TextView(this);
        check.setText(selected ? "✓" : "");
        check.setTextSize(16);
        check.setTextColor(ContextCompat.getColor(this, R.color.switch_on));
        row.addView(check);

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(2);
        row.setLayoutParams(lp);
        return row;
    }

    /** 模型切换后的统一刷新：输入栏、欢迎语、聊天头像、顶栏胶囊 */
    private void applyModelChanged() {
        try { com.shuochen.local.LocalGguf.unload(); } catch (Throwable ignored) { }
        refreshInputModel();
        refreshModelPill();
        if (chatAdapter != null) chatAdapter.notifyDataSetChanged();
    }

    /** 当前时段对应的欢迎动画槽位：早上5-12 / 中午12-18 / 晚上18-24 / 凌晨0-5 */
    private static int welcomeSlotNow() {
        int hour = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY);
        if (hour >= 5 && hour < 12)  return com.shuochen.util.BlinkAvatar.WELCOME_MORNING;
        if (hour >= 12 && hour < 18) return com.shuochen.util.BlinkAvatar.WELCOME_NOON;
        if (hour >= 18 && hour < 24) return com.shuochen.util.BlinkAvatar.WELCOME_EVENING;
        return com.shuochen.util.BlinkAvatar.WELCOME_LATE;
    }

    /** 进入欢迎页时播放一次时段动画（布局完成后再播，保证首帧可见） */
    private void playWelcomeAnimation() {
        if (emptyAvatar == null || emptyState == null) return;
        if (currentConvId != 0) return;
        if (emptyState.getVisibility() != View.VISIBLE) return;
        final int slot = welcomeSlotNow();
        emptyAvatar.post(() -> {
            if (emptyState != null && emptyState.getVisibility() == View.VISIBLE
                    && emptyAvatar != null) {
                emptyAvatar.playWelcome(slot);
            }
        });
    }

    /**
     * 模型品牌图标：按模型名关键词匹配（不区分大小写、支持中文）。
     * 未配置模型或未命中任何已知品牌时返回默认图标。
     */
    private static String modelIconName(String model, boolean configured) {
        return com.shuochen.util.ModelBrand.iconName(model);
    }

    private static boolean containsAny(String lower, String... keys) {
        for (String k : keys) if (lower.contains(k)) return true;
        return false;
    }

    /** 存储权限自动申请：Android 11+ 引导开启“所有文件访问”，旧版请求 WRITE_EXTERNAL_STORAGE */
    private void ensureStorageAccess() {
        if (Build.VERSION.SDK_INT >= 30) {
            if (android.os.Environment.isExternalStorageManager()) {
                com.shuochen.util.StoragePaths.ensureRoots();
                return;
            }
            try {
                com.shuochen.util.AppDialog.confirm(this, "需要存储权限",
                        "AI 创建/修改的文件将保存在 /storage/emulated/0/deepseek_feiwu_v1 目录（Workspace 存对话项目文件，PNG 存生成图片）。\n\n点击「去授权」，在系统页面打开「允许访问所有文件」开关。",
                        "暂不", "去授权", false,
                        this::openAllFilesSetting);
            } catch (Exception ignored) {
            }
        } else {
            if (checkSelfPermission(android.Manifest.permission.WRITE_EXTERNAL_STORAGE)
                    == android.content.pm.PackageManager.PERMISSION_GRANTED) {
                com.shuochen.util.StoragePaths.ensureRoots();
                return;
            }
            requestPermissions(new String[]{android.Manifest.permission.WRITE_EXTERNAL_STORAGE}, 1001);
        }
    }

    private void openAllFilesSetting() {
        try {
            if (android.os.Build.VERSION.SDK_INT >= 30) {
                android.content.Intent i = new android.content.Intent(
                        android.provider.Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION);
                i.setData(android.net.Uri.parse("package:" + getPackageName()));
                startActivity(i);
            } else {
                startActivity(new android.content.Intent(
                        android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        android.net.Uri.parse("package:" + getPackageName())));
            }
        } catch (Exception e) {
            try {
                startActivity(new android.content.Intent(
                        android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        android.net.Uri.parse("package:" + getPackageName())));
            } catch (Exception ignored) {
            }
        }
    }

    /** 一次性引导后台任务所需权限：通知权限（Android 13+）+ 省电无限制（电池优化白名单） */
    private void requestTaskPermissions() {
        try {
            android.content.SharedPreferences sp = getSharedPreferences("shuochen_prefs", MODE_PRIVATE);
            if (sp.getBoolean("task_perm_guided", false)) return;
            sp.edit().putBoolean("task_perm_guided", true).apply();
            new android.os.Handler(Looper.getMainLooper()).postDelayed(() -> {
                try {
                    if (Build.VERSION.SDK_INT >= 33 &&
                            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                                    != PackageManager.PERMISSION_GRANTED) {
                        requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 2002);
                    }
                    // 定位权限交给 maybeAskLocationOnLaunch 的说明弹窗申请。
                    // 旧实现在 requestPermissions 后立刻 startActivity 电池优化页，会把系统授权弹窗顶掉，
                    // 用户以为点了授权但实际没授上，附近美食就一直失败。
                    // 电池优化不自动跳设置，避免打断授权；用户可在设置里手动开。
                } catch (Exception ignored) {
                }
            }, 800);
        } catch (Exception ignored) {
        }
    }

    /** 是否已加入电池优化白名单（省电无限制） */
    private boolean isIgnoringBatteryOptimizations() {
        try {
            android.os.PowerManager pm = (android.os.PowerManager) getSystemService(POWER_SERVICE);
            if (pm == null) return true;
            if (Build.VERSION.SDK_INT >= 23) return pm.isIgnoringBatteryOptimizations(getPackageName());
        } catch (Exception ignored) {
        }
        return true;
    }

    @Override public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == 1001 && grantResults.length > 0
                && grantResults[0] == android.content.pm.PackageManager.PERMISSION_GRANTED) {
            com.shuochen.util.StoragePaths.ensureRoots();
        }
        if (requestCode == 1002) {
            boolean anyGranted = false;
            for (int g : grantResults) {
                if (g == android.content.pm.PackageManager.PERMISSION_GRANTED) { anyGranted = true; break; }
            }
            boolean granted = anyGranted || com.shuochen.util.LocationUtil.hasPermission(this);
            com.shuochen.util.AppLog.i("Location", "permission result granted=" + granted
                    + " fine=" + com.shuochen.util.LocationUtil.hasPermission(this));
            if (granted) {
                locationDeniedThisRun = false;
                if (waitingLocationSend) {
                    waitingLocationSend = false;
                    doSend();
                }
            } else {
                waitingLocationSend = false;
                locationDeniedThisRun = true;
                com.shuochen.util.AppDialog.confirm(this, T.get(this, "loc_perm_title"),
                        T.get(this, "loc_perm_denied"), T.get(this, "common_cancel"), null,
                        T.get(this, "loc_perm_settings"), false, () -> {
                            try {
                                startActivity(new android.content.Intent(
                                        android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                        android.net.Uri.parse("package:" + getPackageName())));
                            } catch (Throwable t) {
                                ToastUtil.show(this, "loc_perm_settings_fail");
                            }
                        });
            }
        }
    }

    /** 输入框多行展开/收起平滑动画：文本变化时按行数计算目标高度，ValueAnimator 插值过渡 */
    private void setupInputHeightAnimation() {
        etInput.addTextChangedListener(new android.text.TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int st, int c, int a) {}
            @Override public void onTextChanged(CharSequence s, int st, int b, int c) {}
            @Override public void afterTextChanged(android.text.Editable s) {
                etInput.post(() -> animateInputHeight());
            }
        });
    }

    private int inputMinHeightPx() {
        return Math.round(46 * getResources().getDisplayMetrics().density);
    }

    private int computeInputHeight() {
        int lines = Math.min(etInput.getLineCount(), 4);
        int h = etInput.getPaddingTop() + etInput.getPaddingBottom() + lines * etInput.getLineHeight();
        return Math.max(h, inputMinHeightPx());
    }

    private void animateInputHeight() {
        int target = computeInputHeight();
        ViewGroup.LayoutParams lp = etInput.getLayoutParams();
        if (lp.height == target) return;
        if (inputHeightAnim != null) inputHeightAnim.cancel();
        // 关键修复：inputBar 背景是 BitmapDrawable，其固有高度会把 wrap_content 的输入栏撑住，
        // 导致删行缩回时 inputBar 不跟着收回。这里把 inputBar 也切成显式高度并与 etInput 同步动画。
        final ViewGroup.LayoutParams barLp = inputBar.getLayoutParams();
        final int barFrom = inputBar.getHeight();
        final int barTo = Math.max(barFrom + (target - lp.height), inputBar.getPaddingTop()
                + inputBar.getPaddingBottom() + inputMinHeightPx());
        inputHeightAnim = ValueAnimator.ofInt(lp.height, target);
        inputHeightAnim.setDuration(220);
        inputHeightAnim.setInterpolator(new DecelerateInterpolator());
        inputHeightAnim.addUpdateListener(a -> {
            int v = (Integer) a.getAnimatedValue();
            ViewGroup.LayoutParams p = etInput.getLayoutParams();
            p.height = v;
            etInput.setLayoutParams(p);
            if (barLp != null) {
                barLp.height = Math.round(barFrom + (barTo - barFrom) * a.getAnimatedFraction());
                inputBar.setLayoutParams(barLp);
            }
        });
        inputHeightAnim.start();
    }

    /**
     * 输入栏随聊天列表滚动显隐：
     * 手指下滑（查看最新/下方内容，dy<0）→ 输入栏向下收起隐藏；
     * 手指上滑（查看更早消息，dy>0）→ 输入栏带动画回来；
     * 停止滚动后停留 2 秒自动出现。
     */
    /** 聊天列表底部内边距跟随悬浮输入栏真实高度，避免最后一条被输入栏永久遮住 */
    private void setupChatBottomInset() {
        View dock = findViewById(R.id.bottomDock);
        if (dock == null || rvChat == null) return;
        // 关键：clipToPadding=true 时 RecyclerView 才会把底部 padding 计入可滚动范围，
        // 最后一条消息的底边才能停在输入栏上方；false 时内容会画进 padding，被输入栏永久遮住。
        rvChat.setClipToPadding(true);
        dock.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            int h = b - t;
            if (h <= 0) return;
            int inset = h + dp(18);
            if (rvChat.getPaddingBottom() != inset) {
                rvChat.setPadding(rvChat.getPaddingLeft(), rvChat.getPaddingTop(),
                        rvChat.getPaddingRight(), inset);
                // padding 改变后滚动范围也变了，保持贴底
                rvChat.post(this::scrollBottom);
            }
        });
    }

    private void setupInputBarScrollHide() {
        rvChat.addOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override public void onScrolled(@NonNull RecyclerView rv, int dx, int dy) {
                inputBarHandler.removeCallbacks(inputBarShowRunnable);
                // 交互卡显示期间输入栏处于隐藏态，跳过滚动显隐，避免卡片还在时输入栏被唤出
                if (interactionCardShowing) return;
                // 仅在滑动方向发生变化时发起一次动画，避免 onScrolled 每帧 cancel 重启动画导致动画停在中途
                // 只在用户手指拖动时收起输入栏；程序自动滚到底（长回复）不应把输入栏藏掉
                boolean wantHide = userTouching && dy < 0;
                if (wantHide != inputBarHiddenState) {
                    inputBarHiddenState = wantHide;
                    animateInputBar(!wantHide);
                }
                // 自动跟随状态：用户上翻离开底部 -> 暂停；滚回底部附近 -> 恢复
                if (userTouching && dy > 0) {
                    userScrolledUp = true;
                }
                int n = chatAdapter.getItemCount();
                if (n > 0) {
                    int last = lastVisiblePos();
                    if (last >= 0 && n - 1 - last <= 2) userScrolledUp = false;
                }
            }
            @Override public void onScrollStateChanged(@NonNull RecyclerView rv, int newState) {
                inputBarHandler.removeCallbacks(inputBarShowRunnable);
                if (newState == RecyclerView.SCROLL_STATE_DRAGGING) {
                    userTouching = true;
                } else if (newState == RecyclerView.SCROLL_STATE_IDLE) {
                    userTouching = false;
                    inputBarHandler.postDelayed(inputBarShowRunnable, 2000);
                }
            }
        });
        etInput.setOnFocusChangeListener((v, hasFocus) -> {
            if (hasFocus) {
                inputBarHandler.removeCallbacks(inputBarShowRunnable);
                inputBarHiddenState = false;
                animateInputBar(true);
            }
        });
    }

    /** 输入栏向下滑出屏幕收起 / 滑回复现：收起时不只是下滑，还会整体缩小；回来时放大回原尺寸 */
    private void animateInputBar(boolean show) {
        if (inputBar == null) return;
        float density = getResources().getDisplayMetrics().density;
        // 向下平移（Y 轴正方向）：高度 + marginBottom(10dp) + 20dp 保险，保证完全滑出屏幕底
        float hideY = Math.max(inputBar.getHeight(), dp(86)) + Math.round(30 * density);
        float target = show ? 0f : hideY;
        // 收起后再 GONE，让 bottomDock 真正矮下去，避免输入栏滑出屏幕后留下一条空白带。
        if (show && inputBar.getVisibility() != View.VISIBLE) {
            inputBar.setVisibility(View.VISIBLE);
            inputBar.setAlpha(0f);
            inputBar.setTranslationY(hideY);
            inputBar.setScaleX(0.85f);
            inputBar.setScaleY(0.85f);
        }

        // 底部柔光晕：与输入栏同一时机、同时长、同插值器淡入淡出（alpha 为主 + 轻微下滑），
        // 视觉上跟输入栏一起隐藏/出现；放在早退判断之前，保证状态总能被正确同步。
        if (bottomGlow != null) {
            float glowHideY = Math.round(24 * density);
            bottomGlow.animate().cancel();
            bottomGlow.animate()
                    .alpha(show ? 1f : 0f)
                    .translationY(show ? 0f : glowHideY)
                    .setDuration(220)
                    .setInterpolator(new DecelerateInterpolator())
                    .start();
        }

        // 发送键光环：仅在处理态存在。这里不能用「当前 visibility」作外层判断——
        // 收起时光环已被置为 GONE，若以 VISIBLE 为门槛，重新显示时整个分支会被跳过，
        // else if (processing) 永远执行不到，光环就再也不会出现。
        if (sendGlow != null) {
            if (!show) {
                sendGlow.animate().cancel();
                sendGlow.animate().alpha(0f).setDuration(150)
                        .withEndAction(() -> {
                            // 复查：仅当输入栏仍处于收起态才真正隐藏，
                            // 避免淡出途中输入栏又出现时，旧回调把刚恢复的光环再次藏掉
                            if (inputBarHiddenState && sendGlow != null) {
                                sendGlow.setVisibility(android.view.View.GONE);
                            }
                        }).start();
            } else if (processing) {
                relayoutSendGlow();
                sendGlow.setVisibility(android.view.View.VISIBLE);
                sendGlow.animate().cancel();
                sendGlow.animate().alpha(1f).setDuration(150).start();
                if (sendGlowSpin != null && !sendGlowSpin.isRunning()) sendGlowSpin.start();
            }
        }

        if (Math.abs(inputBar.getTranslationY() - target) < 1f
                && Math.abs(inputBar.getScaleY() - (show ? 1f : 0.85f)) < 0.01f) return;
        inputBar.setPivotX(inputBar.getWidth() / 2f);
        inputBar.setPivotY(inputBar.getHeight());   // 底部锚点：收起时向屏幕外缩小滑出，视觉是“整体缩小”
        inputBar.animate().cancel();
        inputBar.animate()
                .translationY(target)
                .scaleX(show ? 1f : 0.85f)
                .scaleY(show ? 1f : 0.85f)
                .alpha(show ? 1f : 0f)
                .setDuration(220)
                .setInterpolator(new DecelerateInterpolator())
                .withEndAction(() -> {
                    inputBar.setTranslationY(target);
                    inputBar.setScaleX(show ? 1f : 0.85f);
                    inputBar.setScaleY(show ? 1f : 0.85f);
                    inputBar.setAlpha(show ? 1f : 0f);
                    if (show) {
                        relayoutSendGlow();
                    } else if (!interactionCardShowing) {
                        inputBar.setVisibility(View.GONE);
                    }
                })
                .start();
    }

    // ==================== 交互卡片：AI 提问 / 高危确认「输入栏就地变身」 ====================

    /**
     * 输入栏就地变成交互卡：隐藏输入栏（保留底部蓝色柔光晕），在原位置显示提问卡/确认卡。
     * 卡片由 ChatAdapter 以「宿主模式」构建，应答后会回调 dismissInteractionCard 恢复输入栏。
     */
    private void showInteractionCard(View card) {
        if (interactionHost == null || card == null) return;
        // 先取消输入栏滚动显隐的排队回调，避免卡片显示期间输入栏被重新唤出
        inputBarHandler.removeCallbacks(inputBarShowRunnable);
        inputBarHiddenState = false;
        interactionCardShowing = true;

        if (inputBar != null) {
            // 复位一切位移动画基线：避免残留的 translationY/scale 在恢复时被误读成“从上方回落”
            resetInputBarTransform();
            inputBar.setVisibility(View.GONE);
        }
        if (bottomGlow != null) {
            // 卡片出现时保留底部蓝色光效：它绘制在交互卡下层，卡片半透明背景可透出光晕，
            // 与输入栏形态保持一致，避免卡片弹出时光效突然熄灭、收起又亮起的跳变。
            bottomGlow.animate().cancel();
            bottomGlow.setTranslationY(0f);
            bottomGlow.setAlpha(1f);
            bottomGlow.setVisibility(View.VISIBLE);
        }

        interactionHost.removeAllViews();
        interactionHost.addView(card, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        interactionHost.setVisibility(View.VISIBLE);
        interactionHost.setAlpha(0f);
        interactionHost.setTranslationY(dp(14));
        interactionHost.animate().cancel();
        interactionHost.animate()
                .alpha(1f)
                .translationY(0f)
                .setDuration(280)
                .setInterpolator(new DecelerateInterpolator())
                .start();
        scrollBottom();
    }

    /** 复位输入栏的滚动显隐变换到“原位干净态”。交互卡显示/收起都调用，杜绝位移动画残留。 */
    private void resetInputBarTransform() {
        if (inputBar == null) return;
        inputBar.animate().cancel();
        inputBar.setPivotX(inputBar.getWidth() / 2f);
        inputBar.setPivotY(inputBar.getHeight());
        inputBar.setTranslationY(0f);
        inputBar.setScaleX(1f);
        inputBar.setScaleY(1f);
        inputBar.setAlpha(1f);
    }

    /** 应答完成 / 任务结束 / 切对话：收起交互卡，输入栏原地淡入回来（不带上/下位移） */
    private void dismissInteractionCard() {
        if (interactionHost == null) return;
        interactionCardShowing = false;
        interactionHost.animate().cancel();
        interactionHost.removeAllViews();
        interactionHost.setVisibility(View.GONE);

        if (inputBar != null) {
            // 关键：先彻底复位滚动显隐遗留的 translationY/scale/pivot，再显示。
            // 之前直接 setTranslationY(0)+scale(1) 但 pivot 还停在底部锚点，
            // 配合未取消的 endAction，会让输入栏看起来“从上方滑落到底部”。
            resetInputBarTransform();
            inputBar.setVisibility(View.VISIBLE);
            inputBar.setAlpha(0f);
            inputBar.animate().alpha(1f).setDuration(200)
                    .setInterpolator(new DecelerateInterpolator()).start();
        }
        if (bottomGlow != null) {
            bottomGlow.animate().cancel();
            bottomGlow.setTranslationY(0f);
            bottomGlow.setAlpha(1f);
            bottomGlow.setVisibility(View.VISIBLE);
        }
        inputBarHiddenState = false;
    }

    /** 切回进行中对话时：按引擎 pending 状态，在输入栏宿主重建尚未应答的确认卡/提问卡 */
    private void restorePendingInteractionCard(long convId) {
        LocalEngine.PendingConfirm pc = LocalEngine.getPendingConfirm(convId);
        if (pc != null) {
            Models.Seg s = new Models.Seg();
            s.type = "cmd_confirm";
            s.name = pc.cmdId;
            s.text = pc.command;
            s.summary = pc.risk;
            showInteractionCard(chatAdapter.buildConfirmCard(this, s, this::dismissInteractionCard));
            return;
        }
        LocalEngine.PendingAsk pa = LocalEngine.getPendingAsk(convId);
        if (pa != null) {
            Models.Seg s = new Models.Seg();
            s.type = "ask_card";
            s.name = pa.askId;
            s.text = pa.question;
            s.options = pa.options;
            showInteractionCard(chatAdapter.buildAskCard(this, s, this::dismissInteractionCard));
        }
    }

    private float dp(float v) {
        return v * getResources().getDisplayMetrics().density;
    }


    // ==================== 对话 ====================

    private void loadConversations() {
        LocalStore store = LocalStore.get(this);
        List<Models.Conversation> cs = store.listConversations();
        String q = convSearch == null || convSearch.getText() == null ? ""
                : convSearch.getText().toString().trim();
        if (!q.isEmpty()) {
            java.util.Set<Long> hit = store.searchConversationIds(q);
            java.util.Iterator<Models.Conversation> it = cs.iterator();
            while (it.hasNext()) {
                if (!hit.contains(it.next().id)) it.remove();
            }
        }
        List<Models.Folder> fs = store.listFolders();
        applySidebarData(cs, fs);
    }

    /** 冷启动不阻塞主线程：先显示界面，再后台查会话/文件夹并刷新侧栏。 */
    private void loadConversationsAsync() {
        new Thread(() -> {
            LocalStore store = LocalStore.get(getApplicationContext());
            List<Models.Conversation> cs;
            List<Models.Folder> fs;
            try {
                cs = store.listConversations();
                String q = convSearch == null || convSearch.getText() == null ? ""
                        : convSearch.getText().toString().trim();
                if (!q.isEmpty()) {
                    java.util.Set<Long> hit = store.searchConversationIds(q);
                    java.util.Iterator<Models.Conversation> it = cs.iterator();
                    while (it.hasNext()) {
                        if (!hit.contains(it.next().id)) it.remove();
                    }
                }
                fs = store.listFolders();
            } catch (Throwable t) {
                cs = new ArrayList<>();
                fs = new ArrayList<>();
            }
            final List<Models.Conversation> fcs = cs;
            final List<Models.Folder> ffs = fs;
            runOnUiThread(() -> applySidebarData(fcs, ffs));
        }, "load-conversations").start();
    }

    private void applySidebarData(List<Models.Conversation> cs, List<Models.Folder> fs) {
        conversations.clear();
        conversations.addAll(cs);
        folders.clear();
        folders.addAll(fs);
        if (!foldersInitialized) {
            for (Models.Folder f : folders) expandedFolders.add(f.id);
            foldersInitialized = true;
        } else {
            Set<Long> alive = new HashSet<>();
            for (Models.Folder f : folders) alive.add(f.id);
            expandedFolders.retainAll(alive);
        }
        if (sidebarSelectionMode) {
            Set<Long> aliveConvs = new HashSet<>();
            for (Models.Conversation c : conversations) aliveConvs.add(c.id);
            selectedConversations.retainAll(aliveConvs);
            if (selectedConversations.isEmpty()) sidebarSelectionMode = false;
        }
        rebuildSidebarRows();
        if (convAdapter != null) convAdapter.notifyDataSetChanged();
        updateSelectionUi();
        // 当前会话可能已被「数据管理」删除：自愈回到欢迎页，避免停留在空白会话
        String searchNow = convSearch == null || convSearch.getText() == null ? ""
                : convSearch.getText().toString().trim();
        if (currentConvId != 0 && searchNow.isEmpty()) {
            boolean exists = false;
            for (com.shuochen.api.Models.Conversation c : conversations) {
                if (c.id == currentConvId) { exists = true; break; }
            }
            if (!exists) {
                liveSnapshots.remove(currentConvId);
                selectConversation(0);
            }
        }
    }

    /**
     * 新建对话：先回到“未选中会话”的欢迎页（与点侧栏朔辰时看到的那个气泡一致），
     * 服务端会话等到用户真正发出第一句话时再由 createThenSend() 建立，
     * 避免点一下新建就留下一条空对话。
     */
    private void newConversation() {
        if (sidebarSelectionMode) exitSelectionMode();
        // 平板端：若右侧正停留在数据管理/广场等内容页，先切回 AI 对话区
        closeContentPage();
        if (currentConvId == 0) {
            // 已经在欢迎页：保持现状（selectConversation 对同一 id 会直接返回）
            emptyState.setVisibility(View.VISIBLE);
            playWelcomeAnimation();
            return;
        }
        selectConversation(0);
    }

    private void selectConversation(long convId) {
        // 平板端：点侧栏对话时若右侧正停留内容页，先切回 AI 对话区
        closeContentPage();
        if (convId == currentConvId) {
            // 某些机型上第一次点击已把 currentConvId 设好、消息还在后台查库，
            // 第二次点击若直接 return 会让用户觉得“必须点两下”。空列表时补一次加载。
            if (convId != 0 && chatAdapter != null && chatAdapter.getItemCount() == 0) {
                loadConversation(convId);
            }
            return;
        }
        // 切走前保存当前对话运行态快照（流式文本/工具段/确认卡/日志卡），切回进行中任务时完整恢复
        if (currentConvId > 0) {
            liveSnapshots.put(currentConvId, chatAdapter.snapshotItems());
        }
        // 切对话：立即停止当前朗读，避免别的对话内容继续被读出
        com.shuochen.util.Speaker.stop();
        // 输入栏交互卡属于当前对话：切走时收起、恢复输入栏，避免卡片串到别的对话
        if (interactionCardShowing) dismissInteractionCard();
        closeStream();
        currentConvId = convId;
        if (convAdapter != null) convAdapter.notifyDataSetChanged();   // 刷新当前会话描边
        chatAdapter.clear();
        if (convId == 0) {
            emptyState.setVisibility(View.VISIBLE);
            setProcessing(false);
            playWelcomeAnimation();
            return;
        }
        emptyState.setVisibility(View.GONE);
        if (emptyAvatar != null) emptyAvatar.stopWelcome();
        if (LocalEngine.isRunning(convId)) {
            // 任务仍在后台跑：直接恢复完整快照（历史已含在内），避免流式消息/确认卡丢失
            chatAdapter.hideLoading();
            List<ChatAdapter.ChatItem> snap = liveSnapshots.get(convId);
            if (snap != null && !snap.isEmpty()) {
                chatAdapter.setHistory(snap);
            } else {
                loadConversation(convId);   // 无快照兜底走本地历史
            }
            // 与引擎 pending 状态对齐：若仍有等待应答的确认/提问，在输入栏宿主重建对应卡片
            restorePendingInteractionCard(convId);
            setProcessing(true);
            forceScrollBottom();
            return;
        }
        chatAdapter.showLoading();   // 历史加载动画（骨架条），数据到了再淡出
        loadConversation(convId);
    }

    /** 加载会话历史（本地存储，放到后台线程，避免几百条消息/导入数据把主线程卡住）。 */
    private void loadConversation(long convId) {
        new Thread(() -> {
            List<Models.Msg> list;
            try {
                list = LocalStore.get(getApplicationContext()).listMessages(convId);
            } catch (Throwable t) {
                list = new ArrayList<>();
            }
            final List<Models.Msg> data = list;
            runOnUiThread(() -> {
                // 用户可能已经切到别的会话：丢弃过期结果，避免串台/“点两次才生效”。
                if (currentConvId != convId) return;
                renderLocalHistory(data);
            });
        }, "load-conversation").start();
    }

    private void renderLocalHistory(List<Models.Msg> list) {
        chatAdapter.hideLoading();
        List<ChatAdapter.ChatItem> historyItems = new ArrayList<>();
        for (Models.Msg m : list) {
            try {
                historyItems.add(ChatAdapter.fromHistory(m));
            } catch (Exception ignored) {}
        }
        chatAdapter.setHistory(historyItems);
        setProcessing(false);
        forceScrollBottom();
    }

    // ==================== 发送 / 流式 ====================

    private String deepIconOff() {
        String v = T.get(this, "deep_pill_icon_off");
        return (v == null || v.trim().isEmpty() || v.equals("deep_pill_icon_off")) ? null : v.trim();
    }

    private String deepIconOn() {
        String v = T.get(this, "deep_pill_icon_on");
        return (v == null || v.trim().isEmpty() || v.equals("deep_pill_icon_on")) ? null : v.trim();
    }

    private void refreshDeepPill() {
        deepPillText.setText(T.get(this, "deep_thinking"));
        String icon = deepThinking ? deepIconOn() : deepIconOff();
        if (icon == null) {
            deepPillIcon.setImageDrawable(null);
            deepPillIcon.setTag(R.id.remote_icon, null);
        } else {
            // 图标已预加载进缓存（prefetchDeepIcons），此处同步取缓存，不再有解码卡顿
            RemoteAssets.get().intoTrimmed(deepPillIcon, icon);
        }
        deepPillIcon.setColorFilter(deepThinking ? getColor(R.color.blue) : getColor(R.color.deep_icon_off_filter));
        deepPillText.setTextColor(deepThinking ? getColor(R.color.blue) : getColor(R.color.text_secondary));
        deepPill.setBackgroundResource(deepThinking ? R.drawable.deep_pill_bg_on : R.drawable.deep_pill_bg_off);
        // 取消上一次可能仍在运行的旋转动画，避免动画叠加导致卡顿
        deepPillIcon.animate().cancel();
        if (deepThinking) {
            deepPillIcon.setRotation(0f);
            deepPillIcon.animate().rotation(360f).setDuration(350)
                    .setInterpolator(new DecelerateInterpolator()).start();
        } else {
            deepPillIcon.setRotation(0f);
        }
    }

    /** 预加载深度思考开/关两个图标到内存缓存，避免首次点击时在 UI 线程解码 */
    private void prefetchDeepIcons() {
        try {
            RemoteAssets.get().into(new ImageView(this), deepIconOn());
        } catch (Throwable ignored) {
        }
        try {
            RemoteAssets.get().into(new ImageView(this), deepIconOff());
        } catch (Throwable ignored) {
        }
    }

    private void toggleDeepThinking() {
        boolean wasOn = deepThinking;
        deepThinking = !deepThinking;
        deepThinkingState = deepThinking;
        com.shuochen.util.Config.setDeepThinking(this, deepThinking);
        refreshDeepPill();
        // 激活瞬间：蓝色光晕亮起后丝滑消失（仅在开启时触发）
        if (!wasOn && deepThinking) {
            playDeepPillGlow();
        }
    }

    /** 深度思考激活光效：蓝色径向光晕瞬间亮起，随后 alpha 平滑衰减到 0 */
    private ValueAnimator deepGlowAnim;
    private void playDeepPillGlow() {
        if (deepPill == null) return;
        // 先取消上一次动画（其回调会把 foreground 置空），再挂上本次全新的扫光 Drawable
        if (deepGlowAnim != null) deepGlowAnim.cancel();
        float stroke = 3f * getResources().getDisplayMetrics().density; // 3dp 描边
        DeepPillSweepDrawable sweep = new DeepPillSweepDrawable(
                ContextCompat.getColor(this, R.color.blue), stroke);
        // 用 foreground 而非 background：描边只画在按钮边缘，不遮挡中间的图标和文字
        deepPill.setForeground(sweep);
        deepGlowAnim = ValueAnimator.ofFloat(0f, 1f);
        deepGlowAnim.setDuration(900);
        deepGlowAnim.setInterpolator(new DecelerateInterpolator());
        deepGlowAnim.addUpdateListener(a -> sweep.setProgress((Float) a.getAnimatedValue()));
        deepGlowAnim.addListener(new android.animation.AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(android.animation.Animator a) {
                deepPill.setForeground(null); // 结束后移除，不残留
            }
            @Override public void onAnimationCancel(android.animation.Animator a) {
                deepPill.setForeground(null);
            }
        });
        deepGlowAnim.start();
    }

    private void sendMessage() {
        // 空内容（且无图片）直接忽略：避免在欢迎页误点发送时先建了空会话、
        // 隐藏了欢迎页，却因 doSend 的空判断而不发消息，留下一个空白对话。
        String content = etInput.getText().toString().trim();
        String img = pendingImageDataUrl;
        if (content.isEmpty() && (img == null || img.isEmpty())
                && (pendingFileText == null || pendingFileText.isEmpty())) return;
        if (currentConvId == 0) {
            // 没有会话时自动新建
            createThenSend();
            return;
        }
        doSend();
    }

    private void createThenSend() {
        long id = LocalStore.get(this).createConversation();
        currentConvId = id;
        loadConversationsAsync();
        emptyState.setVisibility(View.GONE);
        if (emptyAvatar != null) emptyAvatar.stopWelcome();
        doSend();
    }

    private boolean blockedByDeleteCooling() {
        if (!com.shuochen.util.CloudSync.isAiBlocked(this)) return false;
        com.shuochen.util.AppDialog.confirm(this, "账号注销冷静期",
                com.shuochen.util.CloudSync.aiBlockedText(this),
                null, "知道了", false, null);
        return true;
    }

    private void doSend() {
        if (blockedByDeleteCooling()) return;
        if (processing) return;
        String typed = etInput.getText().toString().trim();
        final String img = pendingImageDataUrl;
        String fileText = pendingFileText == null ? "" : pendingFileText;
        String content = fileText.isEmpty() ? typed
                : (typed.isEmpty() ? fileText : fileText + "\n\n" + typed);
        if (content.isEmpty() && (img == null || img.isEmpty())) return;
        // 首条消息直接本地生成会话标题：不再等 AI 是否记得调用隐藏的 generate_title，
        // 避免侧栏永远显示“新对话”。AI 稍后仍可用 generate_title 覆盖成更准确标题。
        ensureConversationTitle(typed.isEmpty() ? pendingFileName : typed);
        // 附近/路线/天气类请求需要定位：没有权限先申请，授权后自动继续本次发送，避免“定位失败”。
        // 即使设置了默认城市也要先申请真实定位——默认城市只是兜底，不能拿城市中心冒充“附近”。
        if (needsLocation(content) && !com.shuochen.util.LocationUtil.hasPermission(this)
                && !locationDeniedThisRun) {
            waitingLocationSend = true;
            requestLocationPermission();
            return;
        }
        sendContent(content, img, 0L);
        clearPendingFile();
    }

    /** 首条消息兜底命名：把用户第一句话压缩成 4~14 个字的会话标题。 */
    private void ensureConversationTitle(String content) {
        try {
            if (currentConvId <= 0 || content == null) return;
            String old = LocalStore.get(this).getConversationTitle(currentConvId);
            if (old != null && !old.trim().isEmpty() && !"新对话".equals(old.trim())) return;
            String t = com.shuochen.util.SessionTitle.suggest(content);
            if (!t.isEmpty() && !"新对话".equals(t)) {
                LocalStore.get(this).renameConversation(currentConvId, t);
                loadConversationsAsync();
            }
        } catch (Throwable ignored) { }
    }

    private boolean needsLocation(String text) {
        if (text == null || text.isEmpty()) return false;
        String t = text.toLowerCase(java.util.Locale.ROOT);
        String[] keys = {"附近", "周围", "周边", "定位", "导航", "路线", "怎么走", "多远",
                "美食", "吃什么", "吃的", "饭店", "餐厅", "餐馆", "小吃", "扫描",
                "nearby", "location", "route", "navigate", "weather", "food near"};
        for (String k : keys) if (t.contains(k)) return true;
        return false;
    }

    private void requestLocationPermission() {
        if (android.os.Build.VERSION.SDK_INT < 23) return;
        try {
            requestPermissions(new String[]{android.Manifest.permission.ACCESS_FINE_LOCATION,
                    android.Manifest.permission.ACCESS_COARSE_LOCATION}, 1002);
        } catch (Throwable t) {
            com.shuochen.util.AppLog.e("Location", "request permission failed", t);
            waitingLocationSend = false;
        }
    }

    private void maybeAskLocationOnLaunch() {
        if (android.os.Build.VERSION.SDK_INT < 23) return;
        if (com.shuochen.util.LocationUtil.hasPermission(this)) return;
        android.content.SharedPreferences sp = getSharedPreferences("shuochen_location", MODE_PRIVATE);
        if (sp.getBoolean("asked", false)) return;
        sp.edit().putBoolean("asked", true).apply();
        new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(() -> {
            if (isFinishing() || locationPromptedThisRun) return;
            locationPromptedThisRun = true;
            com.shuochen.util.AppDialog.confirm(this, T.get(this, "loc_perm_title"),
                    T.get(this, "loc_perm_body"), T.get(this, "loc_perm_later"), null,
                    T.get(this, "loc_perm_grant"), false, this::requestLocationPermission);
        }, 1200);
    }

    /** 提交一条消息给 AI：本地存储用户消息后启动本地流式对话；anchor>0 时先截断该轮起历史（重新生成用） */
    private void sendContent(final String content, final String img, final long anchor) {
        if (processing) return;
        if (LocalEngine.isRunning(currentConvId)) {
            ToastUtil.show(this, "chat_busy");
            return;
        }
        if (anchor > 0L) {
            LocalStore.get(this).truncateFrom(currentConvId, anchor);
        }
        long userMsgId = LocalStore.get(this).addMessage(currentConvId, "user", content, img, null);
        // 用户消息（含图片）先上云；即使 AI 中途失败/被杀，换机也能看到刚发的图。
        com.shuochen.util.CloudSync.requestSync(this);
        // 【最近对话】用户一发消息，立刻重排列表：当前会话凭借最新的用户消息时间排到第一位。
        // 只刷新侧栏会话列表，不影响正在构建的聊天流；高亮仍按 currentConvId 判断。
        loadConversationsAsync();
        try { LocalEngine.notifyUserMessage(currentConvId, userMsgId, content, img); } catch (Throwable ignored) { }
        etInput.setText("");
        hideKeyboard();
        clearPendingImage();
        chatAdapter.addUserImage(content, img, userMsgId);
        chatAdapter.addAssistant(deepThinking);   // 固化发起时的深度思考状态，"正在处理"图标据此稳定显示
        setProcessing(true);
        forceScrollBottom();
        // 新一轮语音会话：打断上一条未播完的朗读，防止串台
        com.shuochen.util.Speaker.begin(this);
        startLocalStream();
    }

    /** AI 消息"重新生成"：定位触发它的用户消息，删除该轮及之后旧消息，重新提交 */
    private void regenerateChat(ChatAdapter.ChatItem aiItem) {
        if (blockedByDeleteCooling()) return;
        if (processing) {
            ToastUtil.show(this, "chat_busy");
            return;
        }
        int i = chatAdapter.indexOf(aiItem);
        if (i < 0) return;
        // 向上找最近一条用户消息
        int j = -1;
        for (int k = i - 1; k >= 0; k--) {
            ChatAdapter.ChatItem m = chatAdapter.itemAt(k);
            if (m != null && "user".equals(m.role)) { j = k; break; }
        }
        if (j < 0) {
            ToastUtil.show(this, "chat_nothing_to_regenerate");
            return;
        }
        ChatAdapter.ChatItem userMsg = chatAdapter.itemAt(j);
        final String content = (userMsg == null || userMsg.text == null) ? "" : userMsg.text;
        final String img = (userMsg == null) ? null : userMsg.image;
        // 锚点：最近用户消息的服务端 id；>0 时服务端会删除锚点起的旧轮，刷新历史不会留新旧两条
        final long anchor = (userMsg == null) ? 0L : userMsg.msgId;
        // 本地清除该轮及其后的旧消息，再重新提交
        chatAdapter.removeFrom(j);
        forceScrollBottom();
        sendContent(content, img, anchor);
    }

    private void startLocalStream() {
        closeStream();
        setProcessing(true);   // 确保发送键切到处理态图标（closeStream 已不再改动处理态）
        LocalEngine.start(this, currentConvId, new LocalEngine.EngineListener() {
            @Override public void onEvent(Models.Evt e) {
                handler.post(() -> handleEvent(e));
            }
            @Override public void onDone() {
                // done 事件已由 handleEvent 处理
            }
            @Override public void onError(String msg) {
                handler.post(() -> {
                    if (processing) {
                        if (interactionCardShowing) dismissInteractionCard();
                        chatAdapter.finishAssistant("error", 0, msg);
                        com.shuochen.util.Speaker.stop();
                        setProcessing(false);
                    }
                });
            }
        });
    }

    private void handleEvent(Models.Evt e) {
        try {
        if (e == null || e.type == null) return;
        // 跨对话任务：只渲染当前正在查看的对话流；其它对话的事件由引擎后台落库
        if (e.convId != 0 && e.convId != currentConvId) return;
        switch (e.type) {
            case "text":
                chatAdapter.appendText(e.text);
                // 流式朗读：边生成边播，首句一到即开始朗读（语音未启用时内部空操作）
                com.shuochen.util.Speaker.feed(this, e.text);
                break;
            case "reasoning":
                chatAdapter.appendReasoning(e.reasoning != null ? e.reasoning : e.text);
                break;
            case "tool": {
                Models.Seg s = new Models.Seg();
                s.type = "tool";
                s.name = e.name;
                s.success = e.success;
                s.summary = e.summary;
                s.path = e.path;
                s.action = e.action;
                s.ratio = e.ratio;
                s.model = e.model;
                chatAdapter.appendTool(s);
                break;
            }
            case "cmd_confirm": {
                // 高危命令确认卡：输入栏就地变成确认卡，等待用户点允许/拒绝
                Models.Seg s = new Models.Seg();
                s.type = "cmd_confirm";
                s.name = e.name;
                s.text = e.text;
                s.summary = e.summary;
                showInteractionCard(chatAdapter.buildConfirmCard(this, s, this::dismissInteractionCard));
                break;
            }
            case "ask_card": {
                // AI 提问卡：输入栏就地变成提问卡，等待用户点选确定
                Models.Seg s = new Models.Seg();
                s.type = "ask_card";
                s.name = e.name;
                s.text = e.text;
                s.options = e.options;
                showInteractionCard(chatAdapter.buildAskCard(this, s, this::dismissInteractionCard));
                break;
            }
            case "cmd_log": {
                // 实时终端日志：累积进当前命令的日志小卡
                chatAdapter.appendCommandLog(e.name, e.text);
                break;
            }
            case "cmd_closed": {
                // 终端命令结束：自动关闭日志小卡
                chatAdapter.closeCommandLog(e.name, e.success);
                break;
            }
            case "image_progress": {
                // 生成图片：占位卡片按目标比例展示（进度仅用于进入生图态）
                // 生图是真实任务：只要引擎在跑生图，就强制锁定发送键（处理态），
                // 直到 done/error 才解锁。避免"图在生成、发送键却能点"的矛盾。
                if (!processing) setProcessing(true);
                chatAdapter.updateImageProgress(e.name, e.percent, e.ratio, e.model, e.stage);
                break;
            }
            case "done": {
                if (interactionCardShowing) dismissInteractionCard();
                chatAdapter.finishAssistant("done", e.pointsCost, null, e.tokenUsed);
                // 收尾朗读：把末尾不足一句的半句也读出（流式句子此前已边生成边播）
                com.shuochen.util.Speaker.finish(this);
                setProcessing(false);
                closeStream();
                com.shuochen.util.CloudSync.requestSync(this);
                break;
            }
            case "error": {
                if (interactionCardShowing) dismissInteractionCard();
                chatAdapter.finishAssistant("error", 0, e.msg);
                com.shuochen.util.Speaker.stop();
                setProcessing(false);
                closeStream();
                com.shuochen.util.CloudSync.requestSync(this);
                break;
            }
            case "notice": {
                // 非终态轻提示（如工具参数出错后自动重试）：只弹 toast，
                // 不 finishAssistant、不 setProcessing(false)、不 closeStream——后台任务仍在继续，
                // 否则会误报"暂时无法响应"并打断正在进行的处理。
                String hint = e.msg != null && !e.msg.isEmpty() ? e.msg : e.text;
                com.shuochen.util.ToastUtil.showText(this, "", hint);
                break;
            }
        }
        scrollBottom();
        } catch (Throwable ignored) {
            // 事件处理防御：单个事件异常不拖垮整个会话线程
        }
    }

    private void closeStream() {
        // 切对话 / 后台 / 任务结束：先落盘当前任务进度，再解除 UI 持有（不终止后台任务）
        try {
            LocalEngine.checkpoint(currentConvId);
        } catch (Throwable ignored) {
        }
        if (currentStream != null) {
            currentStream.close();
            currentStream = null;
        }
        // 不要在这里重置处理态：startLocalStream() 开头就会调用本方法，
        // 一旦置 false 会把刚设置的处理中图标打回默认，处理态由调用方各自显式设置
    }

    private void setProcessing(boolean p) {
        if (btnSend == null) return;
        processing = p;
        // 处理中不置灰：按钮变为“停止”，用户随时可以中断输出
        btnSend.setEnabled(true);
        if (p) {
            btnSend.setImageResource(R.drawable.ic_stop_send);
            btnSend.setBackgroundResource(R.drawable.circle_send);
            btnSend.setAlpha(1f);
            btnSend.setContentDescription("停止生成");
        } else {
            btnSend.setBackground(null);
            RemoteAssets.get().intoTrimmed(btnSend, "btn_send");
            btnSend.setAlpha(1f);
            btnSend.setContentDescription(getString(R.string.send));
        }
        updateSendGlow(p);
    }

    /** 用户主动停止本轮输出并保留已生成内容 */
    private void stopGeneration() {
        try { com.shuochen.util.Speaker.stop(); } catch (Throwable ignored) { }
        try { com.shuochen.local.LocalGguf.cancel(); } catch (Throwable ignored) { }
        try { com.shuochen.util.TerminalManager.cancelCurrent(); } catch (Throwable ignored) { }
        try { com.shuochen.local.LocalEngine.stop(currentConvId); } catch (Throwable ignored) { }
        try { if (chatAdapter != null) chatAdapter.finishAssistant("paused", 0); } catch (Throwable ignored) { }
        setProcessing(false);
        com.shuochen.util.CloudSync.requestSync(this);
        ToastUtil.show(this, "chat_stopped");
    }

    /** 建立发送按钮的环形光效：ViewOverlay 叠加，不占布局、不被父容器裁剪 */
    private void initSendGlow() {
        if (sendGlow != null) return;
        btnSend.post(() -> {
            try {
                int w = btnSend.getWidth();
                int h = btnSend.getHeight();
                if (w <= 0 || h <= 0) return;
                sendGlow = new android.widget.ImageView(MainActivity.this);
                sendGlow.setImageResource(R.drawable.send_glow_ring);
                sendGlow.setScaleType(android.widget.ImageView.ScaleType.FIT_CENTER);
                android.view.ViewGroup parent = (android.view.ViewGroup) btnSend.getParent();
                if (parent == null) { sendGlow = null; return; }
                parent.getOverlay().add(sendGlow);
                relayoutSendGlow();
                sendGlow.setAlpha(0f);
                sendGlow.setVisibility(android.view.View.GONE);

                sendGlowSpin = ObjectAnimator.ofFloat(sendGlow, "rotation", 0f, 360f);
                sendGlowSpin.setDuration(3600L);   // 慢速旋转：一圈 3.6 秒
                sendGlowSpin.setRepeatCount(ObjectAnimator.INFINITE);
                sendGlowSpin.setInterpolator(new android.view.animation.LinearInterpolator());
            } catch (Throwable ignored) { }
        });
    }

    /** 光环图片里高亮圆环「外缘」半径占图片半宽的比例（测得亮环外沿约165px，图半宽288px） */
    private static final float GLOW_OUTER_RATIO = 165f / 288f;

    /**
     * 按发送按钮当前位置重新定位光环。
     * 放大整张图使那圈高亮环的「外缘」恰好贴合按钮内缘，整圈光效落在按钮内部边缘；
     * 坐标换算到父容器 overlay 坐标系。
     * 每次显示前、以及窗口尺寸/平板布局切换后都要调用，避免按钮移动后光环留在旧位置。
     */
    private void relayoutSendGlow() {
        if (sendGlow == null || btnSend == null) return;
        try {
            int w = btnSend.getWidth();
            int h = btnSend.getHeight();
            if (w <= 0 || h <= 0) return;
            int btnR = Math.max(w, h) / 2;
            // 亮环外缘 = size/2 * GLOW_OUTER_RATIO；令其 = 按钮半径 - 1dp，使光环贴合按钮内部边缘
            float targetOuterR = Math.max(4f, btnR - dp(1));
            int size = Math.round(targetOuterR * 2f / GLOW_OUTER_RATIO);
            int cx = btnSend.getLeft() + w / 2;
            int cy = btnSend.getTop() + h / 2;
            int l = cx - size / 2;
            int t = cy - size / 2;
            android.view.ViewGroup parent = (android.view.ViewGroup) btnSend.getParent();
            if (parent == null) return;
            if (sendGlow.getParent() != parent.getOverlay()) {
                android.view.ViewGroup old = sendGlow.getParent() instanceof android.view.ViewGroup
                        ? (android.view.ViewGroup) sendGlow.getParent() : null;
                if (old != null) old.getOverlay().remove(sendGlow);
                parent.getOverlay().add(sendGlow);
            }
            sendGlow.layout(l, t, l + size, t + size);
        } catch (Throwable ignored) { }
    }

    /** 处理态显示光环并旋转；回到可点击态时淡出（不是缩小），淡出后隐藏并停转 */
    private void updateSendGlow(final boolean processing) {
        if (sendGlow == null) return;
        try {
            if (processing) {
                relayoutSendGlow();
                if (sendGlowSpin != null && !sendGlowSpin.isRunning()) sendGlowSpin.start();
                sendGlow.setVisibility(android.view.View.VISIBLE);
                sendGlow.animate().cancel();
                sendGlow.animate().alpha(1f).setDuration(220)
                        .setInterpolator(new DecelerateInterpolator()).start();
            } else {
                sendGlow.animate().cancel();
                sendGlow.animate().alpha(0f).setDuration(300)
                        .setInterpolator(new DecelerateInterpolator())
                        .withEndAction(() -> {
                            if (sendGlow != null) {
                                sendGlow.setVisibility(android.view.View.GONE);
                                sendGlow.setRotation(0f);
                            }
                            if (sendGlowSpin != null) sendGlowSpin.cancel();
                        }).start();
            }
        } catch (Throwable ignored) { }
    }

    /** 统一列表动画：只保留交叉淡入与轻微上移，去掉会让内容“跳一下”的 change 动画 */
    private void tuneList(androidx.recyclerview.widget.RecyclerView rv) {
        androidx.recyclerview.widget.RecyclerView.ItemAnimator ia = rv.getItemAnimator();
        if (ia instanceof androidx.recyclerview.widget.SimpleItemAnimator) {
            ((androidx.recyclerview.widget.SimpleItemAnimator) ia).setSupportsChangeAnimations(false);
            ia.setAddDuration(Motion.ITEM_MS);
            ia.setRemoveDuration(180);
            ia.setMoveDuration(200);
        }
        rv.setItemViewCacheSize(12);
    }

    /** 当前列表最后可见项 position；无布局时返回 -1 */
    private int lastVisiblePos() {
        androidx.recyclerview.widget.RecyclerView.LayoutManager lm = rvChat.getLayoutManager();
        if (lm instanceof androidx.recyclerview.widget.LinearLayoutManager) {
            return ((androidx.recyclerview.widget.LinearLayoutManager) lm)
                    .findLastVisibleItemPosition();
        }
        return -1;
    }

    /** 滚动到列表底部；流式事件高频触发时合并（80ms 窗口），避免每事件一次滚动拖垮主线程。
     *  用户已上翻阅读（userScrolledUp）时不强行拉回底部；贴底跟随用瞬时滚动，
     *  避免流式期间反复启动 smoothScroll 动画造成界面上下抽搐。 */
    private void scrollBottom() {
        if (scrollQueued) return;
        scrollQueued = true;
        handler.postDelayed(() -> {
            scrollQueued = false;
            int n = chatAdapter.getItemCount();
            if (n <= 0) return;
            int last = lastVisiblePos();
            if (userScrolledUp && last >= 0 && n - 1 - last > 2) return;
            // scrollToPosition 会把最后一条的“顶部”对齐列表顶部；AI 长回复比屏幕高时，
            // 底部仍落在输入栏下面，用户怎么滑都看不到结尾。这里再补一次 scrollBy，
            // 把最后一条的“底边”对齐到可视区底部（减去悬浮输入栏的内边距）。
            final int target = n - 1;
            androidx.recyclerview.widget.RecyclerView.LayoutManager lm = rvChat.getLayoutManager();
            if (lm instanceof androidx.recyclerview.widget.LinearLayoutManager) {
                // 先让最后一条的底部进入布局，再用两帧校正，避免 post 一次时 child 仍为 null
                ((androidx.recyclerview.widget.LinearLayoutManager) lm)
                        .scrollToPositionWithOffset(target, 0);
            } else {
                rvChat.scrollToPosition(target);
            }
            rvChat.post(() -> {
                if (rvChat == null) return;
                scrollLastItemBottom(target);
                rvChat.post(() -> {
                    if (!userScrolledUp) scrollLastItemBottom(target);
                });
            });
        }, 80);
    }

    /** 把指定条目的底边滚到可视区底部，解决超长 AI 回复“顶部对齐、结尾在屏幕外”的问题 */
    private void scrollLastItemBottom(int position) {
        if (rvChat == null) return;
        androidx.recyclerview.widget.RecyclerView.LayoutManager lm = rvChat.getLayoutManager();
        if (lm == null) return;
        View child = lm.findViewByPosition(position);
        if (child == null) return;
        int visibleBottom = rvChat.getHeight() - rvChat.getPaddingBottom();
        int dy = child.getBottom() - visibleBottom;
        if (dy > 0) rvChat.scrollBy(0, dy);
    }

    /** 用户主动操作（切换会话/发送消息/重新生成）后：恢复自动跟随并直接回底 */
    private void forceScrollBottom() {
        userTouching = false;
        userScrolledUp = false;
        scrollBottom();
    }

    /** 长按/按钮“引用”：把选中消息带引用符号放进输入框，不直接发送。 */
    private void quoteToInput(String text) {
        if (text == null) return;
        String q = text.trim();
        if (q.length() > 1200) q = q.substring(0, 1200) + "…";
        q = q.replace("\r", "").replace("\n", "\n> ");
        String cur = etInput.getText().toString();
        String prefix = cur.trim().isEmpty() ? "" : cur + "\n";
        String quoted = prefix + "> " + q + "\n\n";
        etInput.setText(quoted);
        etInput.setSelection(quoted.length());
        etInput.requestFocus();
        try {
            android.view.inputmethod.InputMethodManager imm = (android.view.inputmethod.InputMethodManager)
                    getSystemService(INPUT_METHOD_SERVICE);
            if (imm != null) imm.showSoftInput(etInput, android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT);
        } catch (Throwable ignored) { }
    }

    private void hideKeyboard() {
        InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        if (imm != null) imm.hideSoftInputFromWindow(etInput.getWindowToken(), 0);
    }

    // ==================== 保存文件到设备 ====================

    /** 下载项目文件（整个二进制文件）并保存到设备 */
    private void downloadWorkspaceFile(String path, String name) {
        try {
            java.io.File f = new java.io.File(workspaceDir(), path);
            if (!f.exists() || f.isDirectory()) { ToastUtil.show(this, "common_no_content"); return; }
            byte[] data;
            try (java.io.FileInputStream in = new java.io.FileInputStream(f)) {
                data = readAllBytes(in);
            }
            saveToDeviceBytes(name, data);
        } catch (Exception e) {
            ToastUtil.show(this, "upload_fail");
        }
    }

    /** 点击生成的图片：弹窗查看大图并支持保存到设备 */
    private void openImage(String path, String name) {
        try {
            // 导入对话里的远程图片：后台下载后再全屏显示，避免主线程 NetworkOnMainThread。
            if (path != null && (path.startsWith("http://") || path.startsWith("https://"))) {
                ToastUtil.show(this, "正在加载图片…");
                new Thread(() -> {
                    try {
                        okhttp3.OkHttpClient client = new okhttp3.OkHttpClient.Builder()
                                .connectTimeout(10, java.util.concurrent.TimeUnit.SECONDS)
                                .readTimeout(30, java.util.concurrent.TimeUnit.SECONDS).build();
                        okhttp3.Request req = new okhttp3.Request.Builder().url(path)
                                .header("User-Agent", "DeepSeekFeiwu-Android").get().build();
                        try (okhttp3.Response resp = client.newCall(req).execute()) {
                            if (resp.isSuccessful() && resp.body() != null) {
                                byte[] data = resp.body().bytes();
                                runOnUiThread(() -> showImageBytes(data, name));
                                return;
                            }
                        }
                    } catch (Throwable ignored) { }
                    runOnUiThread(() -> ToastUtil.show(MainActivity.this, "img_open_fail"));
                }, "open-remote-image").start();
                return;
            }
            // 用户上传的图片在消息里存的是 data URL；直接解码全屏查看，不再当成文件路径。
            if (path != null && path.startsWith("data:")) {
                int comma = path.indexOf(',');
                if (comma > 0) {
                    byte[] data = android.util.Base64.decode(path.substring(comma + 1), android.util.Base64.DEFAULT);
                    showImageBytes(data, name);
                    return;
                }
            }
            // 本地生成的图片（云端生图/本地生图）返回的都是绝对路径（如 StRCode/PNG/xxx.png）。
            // 与缩略图渲染保持一致（buildImageReadyView 里用 path.startsWith("/") 判定本地文件）：
            // 绝对路径必须直接读取，不能再当成相对路径拼到 workspaceDir() 下，否则路径变成
            // StRCode/Workspace//storage/... 而找不到文件，误报"图片打开失败"。
            java.io.File f = (path != null && path.startsWith("/"))
                    ? new java.io.File(path)
                    : new java.io.File(workspaceDir(), path);
            if (!f.exists() || f.isDirectory()) { ToastUtil.show(MainActivity.this, "img_open_fail"); return; }
            byte[] data;
            try (java.io.FileInputStream in = new java.io.FileInputStream(f)) {
                data = readAllBytes(in);
            }
            showImageBytes(data, name);
        } catch (Exception ex) {
            ToastUtil.show(MainActivity.this, "img_open_fail");
        }
    }

    private void showImageBytes(byte[] data, String name) {
        try {
            // 8K 图片不能整张解码进内存（单张约 130MB，真机会直接闪退）。
            // 全屏查看按屏幕需要降采样，保存时仍用原始文件，画质不丢。
            android.graphics.BitmapFactory.Options bounds = new android.graphics.BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            android.graphics.BitmapFactory.decodeByteArray(data, 0, data.length, bounds);
            int sample = 1;
            while (bounds.outWidth / (sample * 2) > 2560 && bounds.outHeight / (sample * 2) > 2560) sample *= 2;
            android.graphics.BitmapFactory.Options opt = new android.graphics.BitmapFactory.Options();
            opt.inSampleSize = sample;
            opt.inPreferredConfig = android.graphics.Bitmap.Config.ARGB_8888;
            android.graphics.Bitmap bmp = android.graphics.BitmapFactory.decodeByteArray(data, 0, data.length, opt);
            if (bmp == null) { ToastUtil.show(MainActivity.this, "img_open_fail"); return; }

            // 全屏查看器：双指缩放 / 双击放大 / 单指拖动。旧实现是固定 ImageView，
            // 图片被 maxWidth/maxHeight 压小后无法放大，用户看不到细节。
            LinearLayout root = new LinearLayout(MainActivity.this);
            root.setOrientation(LinearLayout.VERTICAL);
            root.setBackgroundColor(0xFF000000);

            TextView hint = new TextView(MainActivity.this);
            hint.setText("双指缩放 · 双击放大 · 拖动查看");
            hint.setTextColor(0xB3FFFFFF);
            hint.setTextSize(12);
            hint.setGravity(Gravity.CENTER);
            hint.setPadding(dp(8), dp(12), dp(8), dp(6));
            root.addView(hint, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

            ZoomImageView iv = new ZoomImageView(MainActivity.this);
            iv.setImageBitmap(bmp);
            FrameLayout host = new FrameLayout(MainActivity.this);
            host.addView(iv, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            LinearLayout.LayoutParams hp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
            root.addView(host, hp);

            LinearLayout bar = new LinearLayout(MainActivity.this);
            bar.setOrientation(LinearLayout.HORIZONTAL);
            bar.setGravity(Gravity.CENTER);
            bar.setPadding(dp(12), dp(10), dp(12), dp(20));

            TextView saveBtn = new TextView(MainActivity.this);
            saveBtn.setText(T.get(MainActivity.this, "save_image"));
            saveBtn.setTextColor(ContextCompat.getColor(MainActivity.this, R.color.on_primary));
            saveBtn.setTextSize(15);
            saveBtn.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
            saveBtn.setGravity(Gravity.CENTER);
            saveBtn.setPadding(dp(22), dp(11), dp(22), dp(11));
            GradientDrawable saveBg = new GradientDrawable();
            saveBg.setCornerRadius(dp(22));
            saveBg.setColor(ContextCompat.getColor(MainActivity.this, R.color.primary));
            saveBtn.setBackground(saveBg);

            TextView closeBtn = new TextView(MainActivity.this);
            closeBtn.setText("关闭");
            closeBtn.setTextColor(0xFFFFFFFF);
            closeBtn.setTextSize(15);
            closeBtn.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
            closeBtn.setGravity(Gravity.CENTER);
            closeBtn.setPadding(dp(22), dp(11), dp(22), dp(11));
            GradientDrawable closeBg = new GradientDrawable();
            closeBg.setCornerRadius(dp(22));
            closeBg.setColor(0x33FFFFFF);
            closeBtn.setBackground(closeBg);

            LinearLayout.LayoutParams b1 = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            b1.rightMargin = dp(12);
            bar.addView(saveBtn, b1);
            bar.addView(closeBtn, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            root.addView(bar, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

            final android.app.Dialog d = new android.app.Dialog(MainActivity.this);
            d.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE);
            d.setContentView(root);
            android.view.Window w = d.getWindow();
            if (w != null) {
                w.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(0xFF000000));
                w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
                w.setGravity(Gravity.CENTER);
                w.setDimAmount(0f);
            }
            saveBtn.setOnClickListener(v -> { saveToDeviceBytes(name, data); d.dismiss(); });
            closeBtn.setOnClickListener(v -> d.dismiss());
            d.show();
            if (w != null) w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        } catch (Throwable ex) {
            ToastUtil.show(MainActivity.this, "img_open_fail");
        }
    }

    /** 通过系统文件选择器把文本文件保存到设备任意位置（无需存储权限） */
    private void saveToDevice(String filename, String content) {
        saveToDeviceBytes(filename, content == null ? new byte[0] : content.getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }

    private void saveToDeviceBytes(String filename, byte[] data) {
        if (filename == null || filename.isEmpty()) filename = "shuochen.txt";
        pendingSaveName = filename;
        pendingSaveData = data;
        android.content.Intent intent = new android.content.Intent(android.content.Intent.ACTION_CREATE_DOCUMENT);
        intent.addCategory(android.content.Intent.CATEGORY_OPENABLE);
        intent.setType("*/*");
        intent.putExtra(android.content.Intent.EXTRA_TITLE, filename);
        try {
            startActivityForResult(intent, 9001);
        } catch (Exception e) {
            ToastUtil.show(this, "save_no_picker");
        }
    }

    @Override protected void onActivityResult(int requestCode, int resultCode, android.content.Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == 9001 && resultCode == RESULT_OK && data != null && data.getData() != null) {
            try {
                android.net.Uri uri = data.getData();
                java.io.OutputStream os = getContentResolver().openOutputStream(uri);
                // 终端弹窗另存文件走静态桥接；否则用主界面自己的待存数据
                byte[] payload = TerminalActivity.bridgeData != null ? TerminalActivity.bridgeData : pendingSaveData;
                String saveName = TerminalActivity.bridgeName != null ? TerminalActivity.bridgeName : pendingSaveName;
                if (os != null) {
                    if (payload != null) os.write(payload);
                    else os.write(pendingSaveContent == null ? new byte[0] : pendingSaveContent.getBytes("UTF-8"));
                    os.flush();
                    os.close();
                }
                TerminalActivity.bridgeData = null; TerminalActivity.bridgeName = null;
                ToastUtil.showFmt(this, "save_to", saveName != null ? saveName : "");
            } catch (Exception e) {
                ToastUtil.show(this, "save_fail");
            }
        } else if (requestCode == 1002 && resultCode == RESULT_OK && data != null && data.getData() != null) {
            processImage(data.getData());
        } else if (requestCode == 1005 && resultCode == RESULT_OK && data != null && data.getData() != null) {
            if (settingsDialogUi != null) settingsDialogUi.onImportZip(data.getData());
        } else if (requestCode == 1007 && resultCode == RESULT_OK && data != null && data.getData() != null) {
            if (settingsDialogUi != null) settingsDialogUi.onPetImagePicked(data.getData());
        } else if (requestCode == 1003 && resultCode == RESULT_OK && data != null && data.getData() != null) {
            saveAvatarFromUri(data.getData());
        } else if (requestCode == 1013 && resultCode == RESULT_OK && data != null && data.getData() != null) {
            // 平板设置弹窗里选的头像
            if (settingsDialogUi != null) settingsDialogUi.onAvatarPicked(data.getData());
        } else if (requestCode == 1004 && resultCode == RESULT_OK && data != null && data.getData() != null) {
            uploadPickedFile(data.getData());
        } else if (requestCode == 1006 && resultCode == RESULT_OK && data != null && data.getData() != null) {
            if (settingsDialogUi != null) settingsDialogUi.onGgufPicked(data.getData());
        }
    }

    // ==================== 拍照 / 文件上传 ====================

    private void pickCamera() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA)
                != PackageManager.PERMISSION_GRANTED) {
            cameraPermLauncher.launch(Manifest.permission.CAMERA);
            return;
        }
        launchCamera();
    }

    private void launchCamera() {
        try {
            java.io.File dir = new java.io.File(getCacheDir(), "camera");
            if (!dir.exists() && !dir.mkdirs()) throw new Exception("无法创建缓存目录");
            java.io.File out = java.io.File.createTempFile("shot_", ".jpg", dir);
            cameraOutputUri = androidx.core.content.FileProvider.getUriForFile(this,
                    getPackageName() + ".fileprovider", out);
            cameraLauncher.launch(cameraOutputUri);
        } catch (Throwable t) {
            ToastUtil.show(this, "无法打开相机：" + brief(t));
        }
    }

    private static String brief(Throwable t) {
        String m = t == null ? "" : t.getMessage();
        if (m == null || m.trim().isEmpty()) m = t == null ? "未知错误" : t.getClass().getSimpleName();
        return m.length() > 100 ? m.substring(0, 100) : m;
    }

    private static boolean blockedFile(String name) {
        String n = name == null ? "" : name.toLowerCase(java.util.Locale.ROOT);
        return n.endsWith(".apk") || n.endsWith(".exe") || n.endsWith(".ipa")
                || n.endsWith(".app") || n.endsWith(".dmg") || n.endsWith(".msi")
                || n.endsWith(".dex") || n.endsWith(".so");
    }

    private void handlePickedFile(Uri uri) {
        String name = "文件";
        long size = 0L;
        try (android.database.Cursor c = getContentResolver().query(uri,
                new String[]{android.provider.OpenableColumns.DISPLAY_NAME,
                        android.provider.OpenableColumns.SIZE}, null, null, null)) {
            if (c != null && c.moveToFirst()) {
                int ni = c.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME);
                int si = c.getColumnIndex(android.provider.OpenableColumns.SIZE);
                if (ni >= 0 && !c.isNull(ni)) name = c.getString(ni);
                if (si >= 0 && !c.isNull(si)) size = c.getLong(si);
            }
        } catch (Throwable ignored) { }
        String mime = "";
        try { mime = getContentResolver().getType(uri); } catch (Throwable ignored) { }
        String m = mime == null ? "" : mime.toLowerCase(java.util.Locale.ROOT);
        if (blockedFile(name) || m.contains("android.package-archive")
                || m.contains("x-msdownload") || m.contains("application/exe")
                || m.contains("ios.app")) {
            ToastUtil.show(this, "不支持 APK / EXE / iOS 安装包");
            return;
        }
        if (m.startsWith("image/") || isImageFile(name)) {
            processImage(uri);
            return;
        }
        if (size > 30L * 1024 * 1024) {
            ToastUtil.show(this, "文件太大，最大支持 30MB");
            return;
        }
        final String fname = name;
        final long fsize = size;
        ToastUtil.show(this, "正在读取文件…");
        new Thread(() -> {
            try {
                String text = extractFileText(uri, fname);
                if (text == null || text.trim().isEmpty()) {
                    runOnUiThread(() -> ToastUtil.show(this, "这个文件没有可读取的文字内容"));
                    return;
                }
                final String out = text;
                runOnUiThread(() -> {
                    pendingFileText = out;
                    pendingFileName = fname;
                    pendingFileSize = fsize;
                    showPendingFile();
                });
            } catch (Throwable t) {
                runOnUiThread(() -> ToastUtil.show(this, "文件读取失败：" + brief(t)));
            }
        }, "file-extract").start();
    }

    private static boolean isImageFile(String name) {
        String n = name == null ? "" : name.toLowerCase(java.util.Locale.ROOT);
        return n.endsWith(".jpg") || n.endsWith(".jpeg") || n.endsWith(".png")
                || n.endsWith(".webp") || n.endsWith(".gif") || n.endsWith(".bmp")
                || n.endsWith(".heic") || n.endsWith(".heif");
    }

    private String extractFileText(Uri uri, String name) throws Exception {
        String lower = name == null ? "" : name.toLowerCase(java.util.Locale.ROOT);
        try (java.io.InputStream in = getContentResolver().openInputStream(uri)) {
            if (in == null) throw new Exception("无法打开文件");
            if (lower.endsWith(".pptx")) return officeText(in, "pptx");
            if (lower.endsWith(".docx")) return officeText(in, "docx");
            if (lower.endsWith(".xlsx")) return officeText(in, "xlsx");
            if (lower.endsWith(".odt")) return officeText(in, "odt");
            if (lower.endsWith(".ods")) return officeText(in, "ods");
            if (lower.endsWith(".odp")) return officeText(in, "odp");
            if (lower.endsWith(".epub")) return officeText(in, "epub");
            if (lower.endsWith(".zip")) return zipText(in);
            if (lower.endsWith(".tar.gz") || lower.endsWith(".tgz")) return tarText(in, true);
            if (lower.endsWith(".tar")) return tarText(in, false);
            if (lower.endsWith(".gz")) return gzipText(in);
            if (lower.endsWith(".pdf")) return pdfText(in, name);
            if (lower.endsWith(".rtf")) return rtfText(in, name);
            if (lower.endsWith(".doc") || lower.endsWith(".ppt") || lower.endsWith(".xls")
                    || lower.endsWith(".wps") || lower.endsWith(".et") || lower.endsWith(".dps")) {
                return legacyOfficeText(in, name);
            }
            if (lower.endsWith(".7z")) return sevenZText(in, name);
            if (lower.endsWith(".rar")) return rarText(in, name);
            if (isTextFile(lower)) return "【用户发送的文件：" + name + "】\n" + readText(in, 20000);
            return "【用户发送的文件：" + name + "】\n（该类型暂不支持提取正文，只能看到文件名）";
        }
    }

    /** 7z：仅读取文本/Office/PDF 条目，限制条目数与总输出，避免压缩炸弹。 */
    private String sevenZText(java.io.InputStream in, String name) throws Exception {
        java.io.File tmp = java.io.File.createTempFile("dw7z", ".7z", getCacheDir());
        try {
            try (java.io.OutputStream out = new java.io.FileOutputStream(tmp)) {
                byte[] buf = new byte[8192];
                int n, total = 0;
                while ((n = in.read(buf)) != -1) {
                    total += n;
                    if (total > 80 * 1024 * 1024) throw new Exception("7z 文件过大");
                    out.write(buf, 0, n);
                }
            }
            StringBuilder sb = new StringBuilder();
            int count = 0;
            try (org.apache.commons.compress.archivers.sevenz.SevenZFile z =
                         new org.apache.commons.compress.archivers.sevenz.SevenZFile(tmp)) {
                org.apache.commons.compress.archivers.sevenz.SevenZArchiveEntry e;
                while ((e = z.getNextEntry()) != null && count < 60 && sb.length() < 24000) {
                    if (e.isDirectory()) continue;
                    String n = e.getName() == null ? "" : e.getName();
                    String lo = n.toLowerCase(java.util.Locale.ROOT);
                    if (!isTextFile(lo) && !lo.endsWith(".pdf") && !lo.endsWith(".docx")
                            && !lo.endsWith(".pptx") && !lo.endsWith(".xlsx")) continue;
                    java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
                    byte[] b = new byte[8192];
                    int r, total = 0;
                    while ((r = z.read(b)) != -1) {
                        total += r;
                        if (total > 2 * 1024 * 1024) break;
                        bos.write(b, 0, r);
                    }
                    String txt;
                    if (lo.endsWith(".docx") || lo.endsWith(".pptx") || lo.endsWith(".xlsx")) {
                        txt = "[二进制 Office 文件，请单独发送]";
                    } else if (lo.endsWith(".pdf")) {
                        txt = "[PDF 文件，请单独发送]";
                    } else {
                        txt = new String(bos.toByteArray(), java.nio.charset.StandardCharsets.UTF_8);
                    }
                    if (txt.trim().isEmpty()) continue;
                    sb.append("\n--- ").append(n).append(" ---\n").append(txt.trim()).append('\n');
                    count++;
                }
            }
            if (sb.length() == 0) return "【用户发送的 7Z：" + name + "】\n（压缩包里没有可读取的文本文件）";
            if (sb.length() > 24000) sb.setLength(24000);
            return "【用户发送的 7Z：" + name + "】" + sb;
        } finally {
            try { tmp.delete(); } catch (Throwable ignored) { }
        }
    }

    /** RAR：读取文本条目；加密/固实压缩包给出明确提示，不执行任何文件。 */
    private String rarText(java.io.InputStream in, String name) throws Exception {
        java.io.File tmp = java.io.File.createTempFile("dwrar", ".rar", getCacheDir());
        try {
            try (java.io.OutputStream out = new java.io.FileOutputStream(tmp)) {
                byte[] buf = new byte[8192];
                int n, total = 0;
                while ((n = in.read(buf)) != -1) {
                    total += n;
                    if (total > 80 * 1024 * 1024) throw new Exception("RAR 文件过大");
                    out.write(buf, 0, n);
                }
            }
            StringBuilder sb = new StringBuilder();
            try (com.github.junrar.Archive a = new com.github.junrar.Archive(tmp)) {
                int count = 0;
                for (com.github.junrar.rarfile.FileHeader h : a.getFileHeaders()) {
                    if (h == null || h.isDirectory() || count >= 60 || sb.length() > 24000) continue;
                    String n = h.getFileName() == null ? "" : h.getFileName();
                    String lo = n.toLowerCase(java.util.Locale.ROOT);
                    if (!isTextFile(lo)) continue;
                    try (java.io.InputStream is = a.getInputStream(h)) {
                        String txt = readText(is, 20000);
                        if (!txt.trim().isEmpty()) {
                            sb.append("\n--- ").append(n).append(" ---\n").append(txt.trim()).append('\n');
                            count++;
                        }
                    } catch (Throwable ignored) { }
                }
            }
            if (sb.length() == 0) return "【用户发送的 RAR：" + name + "】\n（压缩包里没有可读取的文本文件，或使用了加密/固实压缩）";
            if (sb.length() > 24000) sb.setLength(24000);
            return "【用户发送的 RAR：" + name + "】" + sb;
        } finally {
            try { tmp.delete(); } catch (Throwable ignored) { }
        }
    }

    private String pdfText(java.io.InputStream in, String name) throws Exception {
        try {
            com.tom_roush.pdfbox.android.PDFBoxResourceLoader.init(getApplicationContext());
        } catch (Throwable ignored) { }
        com.tom_roush.pdfbox.pdmodel.PDDocument doc = null;
        try {
            doc = com.tom_roush.pdfbox.pdmodel.PDDocument.load(in);
            com.tom_roush.pdfbox.text.PDFTextStripper stripper =
                    new com.tom_roush.pdfbox.text.PDFTextStripper();
            stripper.setSortByPosition(true);
            String text = stripper.getText(doc);
            if (text == null) text = "";
            text = text.trim();
            if (text.length() > 20000) text = text.substring(0, 20000) + "\n…（内容过长已截断）";
            if (text.isEmpty()) return "【用户发送的 PDF：" + name + "】\n（PDF 没有可提取的文字，可能是扫描件/纯图片）";
            return "【用户发送的 PDF：" + name + "】\n" + text;
        } finally {
            if (doc != null) try { doc.close(); } catch (Throwable ignored) { }
        }
    }

    private String rtfText(java.io.InputStream in, String name) throws Exception {
        String raw = readText(in, 120000);
        String text = raw.replaceAll("\\\\'[0-9a-fA-F]{2}", " ")
                .replaceAll("\\\\u-?[0-9]+\\??", " ")
                .replaceAll("\\\\[a-zA-Z]+-?[0-9]* ?", " ")
                .replace("{", "").replace("}", "").replace("\\r", "\n").replace("\\n", "\n");
        text = text.replaceAll("[ \t]{2,}", " ").trim();
        if (text.length() > 20000) text = text.substring(0, 20000) + "\n…（内容过长已截断）";
        return "【用户发送的 RTF：" + name + "】\n" + text;
    }

    private String legacyOfficeText(java.io.InputStream in, String name) throws Exception {
        byte[] bytes = readAllBytes(in);
        StringBuilder out = new StringBuilder();
        // 旧版 Office 多为 OLE 二进制，正文常见 UTF-16LE 片段；这里做尽力提取并标明可能不完整。
        String utf16 = new String(bytes, java.nio.charset.StandardCharsets.UTF_16LE);
        String ascii = new String(bytes, java.nio.charset.StandardCharsets.ISO_8859_1);
        collectReadable(utf16, out);
        collectReadable(ascii, out);
        String text = out.toString().replaceAll("[ \t]{2,}", " ").trim();
        if (text.length() > 20000) text = text.substring(0, 20000) + "\n…（内容过长已截断）";
        if (text.isEmpty()) return "【用户发送的旧版办公文件：" + name + "】\n（没有提取到可读文字，建议另存为 docx/pptx/xlsx 后发送）";
        return "【用户发送的旧版办公文件：" + name + "】\n（二进制格式，提取文本可能不完整）\n" + text;
    }

    private static void collectReadable(String src, StringBuilder out) {
        StringBuilder run = new StringBuilder();
        for (int i = 0; i < src.length() && out.length() < 24000; i++) {
            char c = src.charAt(i);
            if (c == '\n' || c == '\r' || c == '\t' || (c >= 32 && c < 0x7f)
                    || (c >= 0x4e00 && c <= 0x9fff)) {
                run.append(c);
                if (c == '\n' || c == '\r') {
                    if (run.length() >= 4) out.append(run).append('\n');
                    run.setLength(0);
                }
            } else {
                if (run.length() >= 4) out.append(run).append('\n');
                run.setLength(0);
            }
        }
        if (run.length() >= 4) out.append(run).append('\n');
    }

    private String gzipText(java.io.InputStream in) throws Exception {
        try (java.util.zip.GZIPInputStream gz = new java.util.zip.GZIPInputStream(in)) {
            return "【GZIP 文本内容】\n" + readText(gz, 20000);
        }
    }

    private String tarText(java.io.InputStream raw, boolean gzip) throws Exception {
        java.io.InputStream in = gzip ? new java.util.zip.GZIPInputStream(raw) : raw;
        StringBuilder out = new StringBuilder("【TAR 内容清单】\n");
        byte[] header = new byte[512];
        try {
            while (in.read(header) == 512) {
                String entry = new String(header, 0, 100, java.nio.charset.StandardCharsets.UTF_8)
                        .replace("\u0000", "").trim();
                if (entry.isEmpty()) break;
                long size = 0;
                try {
                    String sz = new String(header, 124, 12, java.nio.charset.StandardCharsets.US_ASCII)
                            .replace("\u0000", "").trim();
                    size = Long.parseLong(sz, 8);
                } catch (Throwable ignored) { }
                out.append("- ").append(entry).append('\n');
                long left = size;
                java.io.ByteArrayOutputStream body = new java.io.ByteArrayOutputStream();
                byte[] buf = new byte[4096];
                while (left > 0) {
                    int n = in.read(buf, 0, (int) Math.min(buf.length, left));
                    if (n < 0) break;
                    body.write(buf, 0, n);
                    left -= n;
                }
                int pad = (int) ((512 - (size % 512)) % 512);
                byte[] skip = new byte[pad];
                int off = 0;
                while (off < pad) {
                    int n = in.read(skip, off, pad - off);
                    if (n < 0) break;
                    off += n;
                }
                String lower = entry.toLowerCase(java.util.Locale.ROOT);
                if (isTextFile(lower) && out.length() < 20000) {
                    String t = new String(body.toByteArray(), java.nio.charset.StandardCharsets.UTF_8);
                    if (!t.trim().isEmpty()) out.append("  ┌ ").append(t.substring(0, Math.min(t.length(), 4000))
                            .replace("\n", "\n  │ ")).append('\n');
                }
            }
        } finally {
            if (gzip) try { in.close(); } catch (Throwable ignored) { }
        }
        return out.toString();
    }

    private static boolean isTextFile(String n) {
        return n.endsWith(".txt") || n.endsWith(".md") || n.endsWith(".csv")
                || n.endsWith(".tsv") || n.endsWith(".json") || n.endsWith(".xml")
                || n.endsWith(".html") || n.endsWith(".htm") || n.endsWith(".java")
                || n.endsWith(".kt") || n.endsWith(".py") || n.endsWith(".js")
                || n.endsWith(".ts") || n.endsWith(".jsx") || n.endsWith(".tsx")
                || n.endsWith(".vue") || n.endsWith(".css") || n.endsWith(".scss")
                || n.endsWith(".log") || n.endsWith(".yml") || n.endsWith(".yaml")
                || n.endsWith(".toml") || n.endsWith(".ini") || n.endsWith(".cfg")
                || n.endsWith(".conf") || n.endsWith(".gradle") || n.endsWith(".properties")
                || n.endsWith(".c") || n.endsWith(".cpp") || n.endsWith(".h")
                || n.endsWith(".hpp") || n.endsWith(".go") || n.endsWith(".rs")
                || n.endsWith(".sql") || n.endsWith(".sh") || n.endsWith(".bat")
                || n.endsWith(".ps1") || n.endsWith(".lua") || n.endsWith(".php")
                || n.endsWith(".rb") || n.endsWith(".swift") || n.endsWith(".dart")
                || n.endsWith(".m") || n.endsWith(".mm") || n.endsWith(".pl")
                || n.endsWith(".r") || n.endsWith(".tex") || n.endsWith(".diff")
                || n.endsWith(".patch") || n.endsWith(".srt") || n.endsWith(".vtt")
                || n.endsWith(".ass") || n.endsWith(".eml") || n.endsWith(".vcf");
    }

    /** 读取 ZIP 当前条目，不关闭外层 ZipInputStream。 */
    private static String readEntry(java.io.InputStream in, int max) throws Exception {
        StringBuilder sb = new StringBuilder();
        java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
        byte[] buf = new byte[4096];
        int n;
        while ((n = in.read(buf)) > 0 && bos.size() < max) {
            bos.write(buf, 0, Math.min(n, max - bos.size()));
        }
        return new String(bos.toByteArray(), java.nio.charset.StandardCharsets.UTF_8);
    }

    private static String readText(java.io.InputStream in, int max) throws Exception {
        StringBuilder sb = new StringBuilder();
        try (java.io.Reader r = new java.io.InputStreamReader(in, java.nio.charset.StandardCharsets.UTF_8)) {
            char[] buf = new char[4096];
            int n;
            while ((n = r.read(buf)) > 0 && sb.length() < max) {
                sb.append(buf, 0, Math.min(n, max - sb.length()));
            }
        }
        return sb.toString();
    }

    private static String xmlText(String xml, String tag) {
        StringBuilder sb = new StringBuilder();
        try {
            java.util.regex.Matcher m = java.util.regex.Pattern.compile(
                    "<" + tag + "(?:\\s[^>]*)?>(.*?)</" + tag + ">",
                    java.util.regex.Pattern.DOTALL).matcher(xml);
            while (m.find()) {
                String t = m.group(1).replaceAll("<[^>]+>", " ")
                        .replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">")
                        .replace("&quot;", "\"").replace("&#39;", "'").trim();
                if (!t.isEmpty()) sb.append(t).append('\n');
            }
        } catch (Throwable ignored) { }
        return sb.toString();
    }

    private String officeText(java.io.InputStream in, String kind) throws Exception {
        StringBuilder out = new StringBuilder();
        try (java.util.zip.ZipInputStream zip = new java.util.zip.ZipInputStream(in)) {
            java.util.zip.ZipEntry e;
            int slide = 0;
            while ((e = zip.getNextEntry()) != null && out.length() < 20000) {
                String n = e.getName();
                if (e.isDirectory()) continue;
                boolean take = ("pptx".equals(kind) && n.startsWith("ppt/slides/slide") && n.endsWith(".xml"))
                        || ("docx".equals(kind) && "word/document.xml".equals(n))
                        || ("xlsx".equals(kind) && (n.equals("xl/sharedStrings.xml")
                        || (n.startsWith("xl/worksheets/sheet") && n.endsWith(".xml"))))
                        || (("odt".equals(kind) || "ods".equals(kind) || "odp".equals(kind))
                        && "content.xml".equals(n))
                        || ("epub".equals(kind) && (n.endsWith(".xhtml") || n.endsWith(".html")
                        || n.endsWith(".htm")));
                if (!take) continue;
                String xml = readEntry(zip, 200000);
                if ("pptx".equals(kind)) {
                    slide++;
                    String t = xmlText(xml, "a:t");
                    if (!t.isEmpty()) out.append("【第").append(slide).append("页】\n").append(t).append('\n');
                } else if ("docx".equals(kind)) {
                    String t = xmlText(xml, "w:t");
                    if (!t.isEmpty()) out.append(t).append('\n');
                } else if ("odt".equals(kind) || "ods".equals(kind) || "odp".equals(kind)) {
                    String t = xmlText(xml, "text:p");
                    if (t.isEmpty()) t = xmlText(xml, "text:h");
                    if (!t.isEmpty()) out.append(t).append('\n');
                } else if ("epub".equals(kind)) {
                    String t = xml.replaceAll("<[^>]+>", " ")
                            .replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">")
                            .replace("&quot;", "\"").replace("&#39;", "'")
                            .replaceAll("[ \t]{2,}", " ").trim();
                    if (!t.isEmpty()) out.append(t).append('\n');
                } else {
                    String t = xmlText(xml, "t");
                    if (t.isEmpty()) t = xmlText(xml, "v");
                    if (!t.isEmpty()) out.append(t).append('\n');
                }
            }
        }
        String s = out.toString().trim();
        if (s.length() > 20000) s = s.substring(0, 20000) + "\n…（内容过长已截断）";
        return s.isEmpty() ? "（这个办公文件没有可提取的文字，可能是纯图片/扫描件）" : "【办公文件文字内容】\n" + s;
    }

    private String zipText(java.io.InputStream in) throws Exception {
        StringBuilder out = new StringBuilder("【ZIP 内容清单】\n");
        try (java.util.zip.ZipInputStream zip = new java.util.zip.ZipInputStream(in)) {
            java.util.zip.ZipEntry e;
            int count = 0;
            while ((e = zip.getNextEntry()) != null && count < 200) {
                String n = e.getName();
                if (e.isDirectory()) continue;
                count++;
                out.append("- ").append(n).append('\n');
                String lower = n.toLowerCase(java.util.Locale.ROOT);
                if (isTextFile(lower) && out.length() < 20000) {
                    String t = readEntry(zip, Math.min(3000, Math.max(0, 20000 - out.length())));
                    if (!t.trim().isEmpty()) out.append("  ┌ ").append(t.replace("\n", "\n  │ ")).append('\n');
                }
            }
        }
        return out.toString();
    }

    private void showPendingFile() {
        if (pendingFileHost == null) return;
        pendingFileHost.animate().cancel();
        pendingFileHost.removeAllViews();
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        ImageView icon = new ImageView(this);
        icon.setImageResource(R.drawable.ic_file);
        row.addView(icon, new LinearLayout.LayoutParams(dp(26), dp(26)));
        LinearLayout info = new LinearLayout(this);
        info.setOrientation(LinearLayout.VERTICAL);
        info.setPadding(dp(10), 0, 0, 0);
        TextView n = new TextView(this);
        n.setText(pendingFileName);
        n.setTextColor(ContextCompat.getColor(this, R.color.text_primary));
        n.setTextSize(13);
        n.setSingleLine(true);
        n.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
        info.addView(n);
        TextView sz = new TextView(this);
        sz.setText(pendingFileSize > 0 ? (pendingFileSize / 1024 + " KB · 点击右侧 × 移除") : "点击右侧 × 移除");
        sz.setTextColor(ContextCompat.getColor(this, R.color.text_secondary));
        sz.setTextSize(11);
        info.addView(sz);
        row.addView(info, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView close = new TextView(this);
        close.setText("×");
        close.setTextSize(22);
        close.setTextColor(ContextCompat.getColor(this, R.color.text_secondary));
        close.setGravity(Gravity.CENTER);
        close.setOnClickListener(v -> clearPendingFile());
        row.addView(close, new LinearLayout.LayoutParams(dp(32), dp(32)));
        pendingFileHost.addView(row);
        pendingFileHost.setVisibility(View.VISIBLE);
        pendingFileHost.setAlpha(0f);
        pendingFileHost.setTranslationY(dp(8));
        pendingFileHost.animate().alpha(1f).translationY(0f).setDuration(180).start();
    }

    private void clearPendingFile() {
        pendingFileText = "";
        pendingFileName = "";
        pendingFileSize = 0L;
        if (pendingFileHost == null) return;
        pendingFileHost.animate().cancel();
        pendingFileHost.animate().alpha(0f).translationY(dp(8)).setDuration(150)
                .withEndAction(() -> {
                    pendingFileHost.removeAllViews();
                    pendingFileHost.setVisibility(View.GONE);
                }).start();
    }

    // ==================== 图片上传 ====================

    /** 唯一“+”入口：拍照 / 上传图片 / 添加文件统一收进 iOS 风底部弹窗。 */
    private void showAttachSheet() {
        final Dialog d = new Dialog(this);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(10), dp(10), dp(10), dp(14));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.WHITE);
        bg.setCornerRadii(new float[]{dp(24), dp(24), dp(24), dp(24), dp(24), dp(24), dp(24), dp(24)});
        root.setBackground(bg);

        TextView title = new TextView(this);
        title.setText("添加");
        title.setTextColor(0xFF6B7280);
        title.setTextSize(13);
        title.setGravity(Gravity.CENTER);
        title.setPadding(0, dp(8), 0, dp(8));
        root.addView(title);

        root.addView(attachRow("拍照", R.drawable.ic_camera, () -> {
            d.dismiss();
            pickCamera();
        }));
        root.addView(attachRow("上传图片", R.drawable.ic_image, () -> {
            d.dismiss();
            pickImage();
        }));
        root.addView(attachRow("添加文件", R.drawable.ic_attach, () -> {
            d.dismiss();
            fileLauncher.launch(new String[]{"*/*"});
        }));

        TextView cancel = new TextView(this);
        cancel.setText("取消");
        cancel.setTextColor(0xFF17171A);
        cancel.setTextSize(16);
        cancel.setTypeface(null, Typeface.BOLD);
        cancel.setGravity(Gravity.CENTER);
        cancel.setPadding(0, dp(15), 0, dp(15));
        GradientDrawable cbg = new GradientDrawable();
        cbg.setColor(0xFFF4F4F6);
        cbg.setCornerRadius(dp(18));
        cancel.setBackground(cbg);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        clp.topMargin = dp(8);
        root.addView(cancel, clp);
        cancel.setOnClickListener(v -> d.dismiss());

        d.setContentView(root);
        Window w = d.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            w.setDimAmount(0.28f);
            w.addFlags(android.view.WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            w.setGravity(Gravity.BOTTOM);
            w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        }
        Motion.enterDialog(d, this);
        d.show();
    }

    private View attachRow(String label, int icon, Runnable action) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(18), dp(14), dp(18), dp(14));
        row.setBackgroundResource(R.drawable.conv_row_bg);
        ImageView iv = new ImageView(this);
        iv.setImageResource(icon);
        iv.setColorFilter(ContextCompat.getColor(this, R.color.text_primary));
        row.addView(iv, new LinearLayout.LayoutParams(dp(22), dp(22)));
        TextView tv = new TextView(this);
        tv.setText(label);
        tv.setTextColor(ContextCompat.getColor(this, R.color.text_primary));
        tv.setTextSize(16);
        tv.setPadding(dp(14), 0, 0, 0);
        row.addView(tv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        row.setOnClickListener(v -> action.run());
        return row;
    }

    /** 图片按钮：弹出底部设备照片面板（自动申请相册权限），不再走系统文件选择器 */
    private void pickImage() {
        String perm = photoPermission();
        if (ContextCompat.checkSelfPermission(this, perm) == PackageManager.PERMISSION_GRANTED) {
            showPhotoSheet();
        } else {
            photoPermLauncher.launch(perm);
        }
    }

    private static String photoPermission() {
        return Build.VERSION.SDK_INT >= 33
                ? Manifest.permission.READ_MEDIA_IMAGES
                : Manifest.permission.READ_EXTERNAL_STORAGE;
    }

    /** 底部照片面板：标题 + 4 列正方形圆角缩略图，点击选中 */
    private void showPhotoSheet() {
        if (photoSheet != null && photoSheet.isShowing()) return;
        final BottomSheetDialog dialog = new BottomSheetDialog(this);
        photoSheet = dialog;
        if (dialog.getWindow() != null) {
            dialog.getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        }

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        int radius = dp(20);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(ContextCompat.getColor(this, R.color.surface_variant));
        bg.setCornerRadii(new float[]{radius, radius, radius, radius, 0, 0, 0, 0});
        root.setBackground(bg);
        root.setPadding(dp(16), dp(18), dp(16), dp(28));

        TextView tvTitle = new TextView(this);
        tvTitle.setText(T.get(this, "pick_image"));
        tvTitle.setTextColor(ContextCompat.getColor(this, R.color.text_primary));
        tvTitle.setTextSize(16);
        tvTitle.setTypeface(tvTitle.getTypeface(), Typeface.BOLD);
        tvTitle.setPadding(0, 0, 0, dp(12));
        root.addView(tvTitle);

        final RecyclerView rv = new RecyclerView(this);
        rv.setLayoutManager(new GridLayoutManager(this, 4));
        rv.setOverScrollMode(View.OVER_SCROLL_NEVER);
        root.addView(rv);

        int sheetH = Math.round(getResources().getDisplayMetrics().heightPixels * 0.62f);
        dialog.setContentView(root, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, sheetH));

        // 等布局完成后按面板实际宽度计算格子尺寸，任意分辨率都是正方形网格
        rv.post(() -> {
            int spacing = dp(2);
            int usableW = rv.getWidth() - rv.getPaddingLeft() - rv.getPaddingRight();
            int c = (usableW - spacing * 3) / 4;
            final int cell = c > 0 ? c : dp(80);
            loadPhotos(list -> {
                PhotoAdapter ad = new PhotoAdapter(list, cell, dp(10));
                ad.setOnPick(uri -> {
                    dialog.dismiss();
                    processImage(uri);
                });
                rv.addItemDecoration(new GridGap(spacing));
                rv.setAdapter(ad);
                if (list.isEmpty()) ToastUtil.show(this, "photo_empty");
            });
        });
        dialog.show();
    }

    private interface PhotoLoader { void onLoaded(List<Uri> uris); }

    /** 后台查询设备照片（MediaStore，时间倒序，最多 400 张） */
    private void loadPhotos(final PhotoLoader cb) {
        new Thread(() -> {
            final List<Uri> list = new ArrayList<>();
            try {
                Uri collection = MediaStore.Images.Media.EXTERNAL_CONTENT_URI;
                String[] proj = {MediaStore.Images.Media._ID};
                try (Cursor c = getContentResolver().query(collection, proj, null, null,
                        MediaStore.Images.Media.DATE_ADDED + " DESC")) {
                    if (c != null) {
                        int idCol = c.getColumnIndexOrThrow(MediaStore.Images.Media._ID);
                        while (c.moveToNext() && list.size() < 400) {
                            list.add(ContentUris.withAppendedId(collection, c.getLong(idCol)));
                        }
                    }
                }
            } catch (Exception ignored) {
            }
            runOnUiThread(() -> cb.onLoaded(list));
        }).start();
    }

    /** 缩略图（带内存缓存）：API29+ 用系统 loadThumbnail，低版本走采样解码 */
    private Bitmap photoThumb(final Uri uri) {
        Bitmap cached = photoCache.get(uri);
        if (cached != null) return cached;
        try {
            Bitmap b;
            if (Build.VERSION.SDK_INT >= 29) {
                b = getContentResolver().loadThumbnail(uri, new Size(320, 320), null);
            } else {
                b = decodeSampled(uri, 320, 320);
            }
            b = centerSquare(b, 320);
            if (b != null) photoCache.put(uri, b);
            return b;
        } catch (Exception e) {
            return null;
        }
    }

    /** 中心裁剪为正方形并缩放到 target 边长；任何比例/分辨率的图都得到正方形位图 */
    private Bitmap centerSquare(Bitmap src, int target) {
        if (src == null || target <= 0) return src;
        try {
            int w = src.getWidth(), h = src.getHeight();
            if (w <= 0 || h <= 0) return src;
            int s = Math.min(w, h);
            Bitmap sq = (w == h) ? src : Bitmap.createBitmap(src, (w - s) / 2, (h - s) / 2, s, s);
            if (s == target) return sq;
            Bitmap out = Bitmap.createScaledBitmap(sq, target, target, true);
            if (out != sq) sq.recycle();
            return out;
        } catch (Exception e) {
            return src;
        }
    }

    /** 压缩并转 base64 data URL，显示预览；解码/压缩全部放到后台，避免大图卡死主线程。 */
    private void processImage(android.net.Uri uri) {
        ToastUtil.show(this, "图片处理中…");
        new Thread(() -> {
            try {
                android.graphics.Bitmap bmp = decodeSampled(uri, 1600, 1600);
                if (bmp == null) {
                    runOnUiThread(() -> ToastUtil.show(this, "image_read_fail"));
                    return;
                }
                java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
                int q = 90;
                bmp.compress(android.graphics.Bitmap.CompressFormat.JPEG, q, bos);
                while (bos.size() > 2_400_000 && q > 45) {
                    bos.reset();
                    q -= 12;
                    bmp.compress(android.graphics.Bitmap.CompressFormat.JPEG, q, bos);
                }
                final String data = "data:image/jpeg;base64,"
                        + android.util.Base64.encodeToString(bos.toByteArray(), android.util.Base64.NO_WRAP);
                runOnUiThread(() -> {
                    pendingImageDataUrl = data;
                    showPendingImage(bmp);
                });
            } catch (Throwable t) {
                runOnUiThread(() -> ToastUtil.show(this, "image_process_fail"));
            }
        }, "image-compress").start();
    }

    private android.graphics.Bitmap decodeSampled(android.net.Uri uri, int reqW, int reqH) throws Exception {
        android.graphics.BitmapFactory.Options o = new android.graphics.BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        try (java.io.InputStream in = getContentResolver().openInputStream(uri)) {
            android.graphics.BitmapFactory.decodeStream(in, null, o);
        }
        int be = 1;
        while (o.outWidth / be > reqW * 2 || o.outHeight / be > reqH * 2) be *= 2;
        android.graphics.BitmapFactory.Options o2 = new android.graphics.BitmapFactory.Options();
        o2.inSampleSize = be;
        android.graphics.Bitmap bmp;
        try (java.io.InputStream in = getContentResolver().openInputStream(uri)) {
            bmp = android.graphics.BitmapFactory.decodeStream(in, null, o2);
        }
        return applyExifRotation(uri, bmp);
    }

    /** 相机/相册图片常带 EXIF 旋转信息；不转正会让模型看歪，也会让预览方向错误。 */
    private android.graphics.Bitmap applyExifRotation(android.net.Uri uri, android.graphics.Bitmap bmp) {
        if (bmp == null) return null;
        try (java.io.InputStream in = getContentResolver().openInputStream(uri)) {
            android.media.ExifInterface exif = new android.media.ExifInterface(in);
            int o = exif.getAttributeInt(android.media.ExifInterface.TAG_ORIENTATION,
                    android.media.ExifInterface.ORIENTATION_NORMAL);
            int deg = 0;
            boolean flip = false;
            switch (o) {
                case android.media.ExifInterface.ORIENTATION_ROTATE_90: deg = 90; break;
                case android.media.ExifInterface.ORIENTATION_ROTATE_180: deg = 180; break;
                case android.media.ExifInterface.ORIENTATION_ROTATE_270: deg = 270; break;
                case android.media.ExifInterface.ORIENTATION_FLIP_HORIZONTAL: flip = true; break;
                case android.media.ExifInterface.ORIENTATION_FLIP_VERTICAL: flip = true; deg = 180; break;
                default: break;
            }
            if (deg == 0 && !flip) return bmp;
            android.graphics.Matrix m = new android.graphics.Matrix();
            if (flip) m.postScale(-1, 1);
            if (deg != 0) m.postRotate(deg);
            android.graphics.Bitmap out = android.graphics.Bitmap.createBitmap(
                    bmp, 0, 0, bmp.getWidth(), bmp.getHeight(), m, true);
            if (out != bmp) bmp.recycle();
            return out;
        } catch (Throwable t) {
            return bmp;
        }
    }

    private void showPendingImage(android.graphics.Bitmap bmp) {
        // 先取消可能还在跑的消失动画，避免其结束回调清掉新内容
        pendingImageHost.animate().cancel();
        pendingImageHost.removeAllViews();
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, 0, 0, 0);

        final int radius = dp(12);
        FrameLayout box = new FrameLayout(this);
        box.setTag("hidden");

        final ImageView iv = new ImageView(this);
        iv.setImageBitmap(Rounded.crop(bmp, radius));      // 只裁显示，发给 AI 的原图不变
        iv.setAdjustViewBounds(true);
        iv.setMaxWidth(dp(140));
        iv.setMaxHeight(dp(140));
        iv.setOnClickListener(v -> toggleRemoveBadge(box));
        box.addView(iv, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(120)));

        ImageView badge = new ImageView(this);
        badge.setImageResource(R.drawable.ic_badge_close);
        badge.setContentDescription(T.get(this, "desc_remove_image"));
        badge.setAlpha(0f);
        badge.setVisibility(View.GONE);
        badge.setOnClickListener(v -> clearPendingImage());
        FrameLayout.LayoutParams bpp = new FrameLayout.LayoutParams(dp(26), dp(26), Gravity.TOP | Gravity.END);
        bpp.setMargins(dp(4), dp(4), dp(4), dp(4));
        box.addView(badge, bpp);

        row.addView(box, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(120)));
        pendingImageHost.addView(row);
        // 出现动画：平滑淡入 + 轻微上移（无弹性回弹）
        pendingImageHost.setVisibility(View.VISIBLE);
        pendingImageHost.setAlpha(0f);
        pendingImageHost.setTranslationY(dp(8));
        pendingImageHost.animate()
                .alpha(1f).translationY(0f)
                .setDuration(180)
                .setInterpolator(new android.view.animation.DecelerateInterpolator())
                .start();
    }

    /** 待发送图片的移除徽标：默认隐藏，点一下图片淡入，再点淡出 */
    private void toggleRemoveBadge(FrameLayout box) {
        View badge = box.getChildAt(1);
        if (badge == null) return;
        boolean hidden = "hidden".equals(box.getTag());
        box.setTag(hidden ? "shown" : "hidden");
        if (hidden) {
            badge.setVisibility(View.VISIBLE);
            badge.animate().alpha(1f).setDuration(140).start();
        } else {
            badge.animate().alpha(0f).setDuration(140)
                    .withEndAction(() -> badge.setVisibility(View.GONE)).start();
        }
    }

    private void clearPendingImage() {
        pendingImageDataUrl = null;
        if (pendingImageHost.getVisibility() != View.VISIBLE) {
            pendingImageHost.removeAllViews();
            return;
        }
        // 消失动画：淡出 + 缩放收回，结束后才清空并隐藏
        pendingImageHost.animate().cancel();
        pendingImageHost.animate()
                .alpha(0f).scaleX(0.88f).scaleY(0.88f).translationY(dp(8))
                .setDuration(160)
                .setInterpolator(new android.view.animation.DecelerateInterpolator())
                .withEndAction(() -> {
                    pendingImageHost.removeAllViews();
                    pendingImageHost.setVisibility(View.GONE);
                })
                .start();
    }

    // ==================== 右侧面板 ====================

    private void openFilesPanel() {
        // 每次打开都重新构建，确保显示当前对话最新的文件列表
        filesPath = "";
        panelFiles = buildFilesPanel();
        showPanel(panelFiles);
    }

    /** 打开设置：手机端全屏 Activity；平板端弹真 Dialog（附着在本界面，背后可见） */
    private void openSettingsFullscreen() {
        try {
            if (Layouts.pinNav(this)) {
                showSettingsDialog();
            } else {
                startActivity(new android.content.Intent(this, SettingsActivity.class));
            }
        } catch (Throwable ignored) {
        }
    }

    /** 侧边栏「更多」展开/收起：高度 + 透明度滑动动画 */
    private android.animation.ValueAnimator navMoreAnim;
    private void animateNavMore(final View panel, final ImageView arrow) {
        if (panel == null) return;
        final boolean opening = panel.getVisibility() != View.VISIBLE;
        if (navMoreAnim != null) navMoreAnim.cancel();

        final ViewGroup.LayoutParams lp = panel.getLayoutParams();
        final int targetH;
        if (opening) {
            // 测量展开后的真实高度：临时以 WRAP_CONTENT 测量
            int saved = lp.height;
            lp.height = ViewGroup.LayoutParams.WRAP_CONTENT;
            panel.setVisibility(View.VISIBLE);
            panel.measure(View.MeasureSpec.makeMeasureSpec(panel.getParent() instanceof View
                    ? ((View) panel.getParent()).getWidth() : getResources().getDisplayMetrics().widthPixels,
                    View.MeasureSpec.AT_MOST), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
            targetH = panel.getMeasuredHeight();
            lp.height = saved;
        } else {
            targetH = 0;
        }
        final int fromH = panel.getHeight();
        if (fromH == targetH) {
            panel.setVisibility(opening ? View.VISIBLE : View.GONE);
            return;
        }

        lp.height = Math.max(1, fromH);
        panel.setLayoutParams(lp);
        if (opening) panel.setAlpha(0f);

        navMoreAnim = android.animation.ValueAnimator.ofFloat(0f, 1f);
        navMoreAnim.setDuration(opening ? 260L : 220L);
        navMoreAnim.setInterpolator(new android.view.animation.DecelerateInterpolator(1.4f));
        navMoreAnim.addUpdateListener(a -> {
            float t = (float) a.getAnimatedValue();
            ViewGroup.LayoutParams p = panel.getLayoutParams();
            p.height = Math.max(1, Math.round(fromH + (targetH - fromH) * t));
            panel.setLayoutParams(p);
            panel.setAlpha(opening ? Math.min(1f, t * 1.6f) : Math.max(0f, 1f - t * 1.3f));
        });
        navMoreAnim.addListener(new android.animation.AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(android.animation.Animator animation) {
                ViewGroup.LayoutParams p = panel.getLayoutParams();
                p.height = opening ? ViewGroup.LayoutParams.WRAP_CONTENT : 0;
                panel.setLayoutParams(p);
                panel.setAlpha(1f);
                panel.setVisibility(opening ? View.VISIBLE : View.GONE);
            }
        });
        navMoreAnim.start();

        if (arrow != null) {
            arrow.animate().rotation(opening ? 180f : 0f).setDuration(220)
                    .setInterpolator(new android.view.animation.DecelerateInterpolator(1.4f)).start();
        }
    }

    /** 打开技能广场 / 人格广场：平板端切进右侧对话区，手机端全屏 Activity */
    private void openPlaza(String type) {
        closeNav();
        if (Layouts.pinNav(this)) {
            openContentPage(PlazaActivity.buildDialog(this, type, this::closeContentPage, true));
            return;
        }
        try {
            android.content.Intent i = new android.content.Intent(this, PlazaActivity.class);
            i.putExtra(PlazaActivity.EXTRA_TYPE, type);
            startActivity(i);
        } catch (Throwable ignored) {
        }
    }

    /** 打开数据管理：平板端切进右侧对话区，手机端全屏 Activity */
    private void openDataManager() {
        closeNav();
        if (Layouts.pinNav(this)) {
            openContentPage(DataManagerActivity.buildDialog(this, this::closeContentPage, true));
            return;
        }
        try { startActivity(new android.content.Intent(this, DataManagerActivity.class)); }
        catch (Throwable ignored) {}
    }

    /** 打开定时任务：平板端切进右侧对话区，手机端沿用设置子页打开方式 */
    private void openScheduler() {
        closeNav();
        if (Layouts.pinNav(this)) {
            openContentPage(SchedulerActivity.buildDialog(this, this::closeContentPage));
            return;
        }
        openSubPage(SchedulerActivity.class);
    }

    /** 平板端：把子页面 View 铺到右侧对话区（左侧常驻侧栏不动）。无动画，直接出现，
     *  避免动画期间透出底下欢迎页、以及用户在动画中操作导致页面状态错乱。 */
    private void openContentPage(View page) {
        if (contentPageHost == null || page == null) return;
        contentPageHost.clearAnimation();
        if (page.getParent() != null) ((ViewGroup) page.getParent()).removeView(page);
        contentPageHost.removeAllViews();
        contentPageHost.addView(page, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        page.setTranslationX(0f);
        contentPageHost.setAlpha(1f);
        contentPageHost.setVisibility(View.VISIBLE);
    }

    /** 平板端：关闭右侧内容页，回到 AI 对话。无动画，立即彻底移除。 */
    private void closeContentPage() {
        if (contentPageHost == null) return;
        contentPageHost.clearAnimation();
        contentPageHost.setVisibility(View.GONE);
        contentPageHost.removeAllViews();
        contentPageHost.setAlpha(1f);
    }

    private boolean contentPageShowing() {
        return contentPageHost != null && contentPageHost.getVisibility() == View.VISIBLE;
    }

    /** 平板端设置弹窗：真 Dialog，全程只创建/show 一次（进入动画与遮罩只播一次）。
     *  内容是一个 FrameLayout 容器，设置主页与子页面以 View 压栈/出栈切换，返回时 pop 回父页面。 */
    private void showSettingsDialog() {
        if (settingsDialog != null && settingsDialog.isShowing()) return;

        // 内容容器：所有页面叠加其中，统一 24dp 圆角裁剪
        android.widget.FrameLayout container = new android.widget.FrameLayout(this);
        final float radius = dp(24);
        container.setOutlineProvider(new android.view.ViewOutlineProvider() {
            @Override public void getOutline(android.view.View v, android.graphics.Outline o) {
                o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), radius);
            }
        });
        container.setClipToOutline(true);
        settingsPageContainer = container;
        settingsPageStack.clear();

        android.app.Dialog d = new android.app.Dialog(this, android.R.style.Theme_Material_Dialog_NoActionBar);
        d.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE);
        d.setContentView(container);
        android.view.Window w = d.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT));
            w.setGravity(android.view.Gravity.CENTER);
            int widthPx = Math.min(getResources().getDisplayMetrics().widthPixels, dp(600));
            int heightPx = Math.round(getResources().getDisplayMetrics().heightPixels * 0.86f);
            w.setLayout(widthPx, heightPx);
        }
        settingsDialog = d;
        Motion.enterDialog(d, this);
        // 物理返回键：栈内还有父页面时先返回父页面，而不是直接关掉整个设置
        d.setOnKeyListener((dl, keyCode, event) -> {
            if (event.getAction() == android.view.KeyEvent.ACTION_UP
                    && keyCode == android.view.KeyEvent.KEYCODE_BACK
                    && settingsPageStack.size() > 1) {
                popSettingsPage();
                return true;
            }
            return false;
        });
        d.setOnDismissListener(dl -> {
            // 弹窗真正关闭时清理所有页面后台并复位
            for (SettingsPageEntry e : settingsPageStack) cleanupPage(e);
            settingsPageStack.clear();
            settingsDialog = null;
            settingsPageContainer = null;
            settingsDialogUi = null;
        });
        d.show();

        // 栈底：设置主页。返回=关闭弹窗；导航=压入子页面
        settingsDialogUi = new SettingsUi(this,
                this::dismissSettingsDialog,
                intent -> pushSettingsPage(intent, null),
                true, 1013);
        settingsDialogUi.setOnConversationsChanged(this::loadConversations);
        pushView(settingsDialogUi.build(), null, SettingsUi.class, null);
    }

    /** 从主界面直接打开一个设置子页面：平板端弹设置弹窗并压入该页；手机端全屏 Activity */
    private void openSubPage(Class<?> target) {
        if (com.shuochen.util.Layouts.pinNav(this)) {
            // 确保设置弹窗已建立（栈底为主页），再压入目标页
            if (settingsDialog == null || !settingsDialog.isShowing()) showSettingsDialog();
            pushSettingsPage(new android.content.Intent(this, target), null);
        } else {
            startActivity(new android.content.Intent(this, target));
        }
    }

    /** 关闭整个设置弹窗（主页返回按钮） */
    private void dismissSettingsDialog() {
        if (settingsDialog != null) settingsDialog.dismiss();
    }

    /** 把一页 View 压入弹窗容器并显示（置于栈顶） */
    private void pushView(android.view.View view, Object inst, Class<?> pageCls, Runnable onPopped) {
        if (settingsPageContainer == null || view == null) return;
        SettingsPageEntry entry = new SettingsPageEntry();
        entry.view = view;
        entry.inst = inst != null ? inst : view.getTag();
        entry.pageCls = pageCls;
        entry.onPopped = onPopped;
        settingsPageStack.add(entry);
        // 平板弹窗：子页面必须拦截落在自身空白区的点击，否则事件穿透到下层卡片
        //（ScrollView 默认会消费，但 Terminal/Config 等用 LinearLayout 作根的页面不会）。
        view.setClickable(true);
        settingsPageContainer.addView(view, new android.widget.FrameLayout.LayoutParams(
                android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                android.view.ViewGroup.LayoutParams.MATCH_PARENT));
    }

    /** 清理一页的后台任务（终端 handler / QQ机器人轮询等） */
    private void cleanupPage(SettingsPageEntry e) {
        if (e == null || e.inst == null || e.pageCls == null) return;
        for (String meth : new String[]{"onDialogDismiss", "stopPoller"}) {
            try { e.pageCls.getMethod(meth).invoke(e.inst); break; } catch (Throwable ignored) {}
        }
    }

    /** 弹出栈顶页面，回到父页面；若栈空则关闭弹窗 */
    private void popSettingsPage() {
        if (settingsPageStack.isEmpty()) {
            dismissSettingsDialog();
            return;
        }
        SettingsPageEntry top = settingsPageStack.remove(settingsPageStack.size() - 1);
        cleanupPage(top);
        if (settingsPageContainer != null) settingsPageContainer.removeView(top.view);
        if (top.onPopped != null) top.onPopped.run();
        if (settingsPageStack.isEmpty()) dismissSettingsDialog();
    }

    /** 平板端打开设置子页面：压入现有设置弹窗的页面栈（不新建 Dialog，避免动画/遮罩重播）。 */
    private void showSubPageDialog(android.content.Intent intent) {
        pushSettingsPage(intent, null);
    }

    /** 供设置子页面在弹窗模式下继续打开更深层页面（MCP 编辑 / 定时任务编辑 / 隐私政策）。
     *  onPopped 在深层页返回后回调，父页面可借此刷新列表。 */
    public void showDeepPageDialog(android.content.Intent intent, Runnable onPopped) {
        pushSettingsPage(intent, onPopped);
    }

    /** 统一的分页压栈：构建目标页 View 并压入设置弹窗容器。
     *  约定：页面提供 public static View buildDialog(Activity, Runnable)，
     *  需要 Intent 参数的页面（如编辑页）可提供 buildDialog(Activity, Runnable, Intent)。 */
    private void pushSettingsPage(android.content.Intent intent, final Runnable onPopped) {
        try {
            String cls = intent.getComponent() != null ? intent.getComponent().getClassName() : "";
            if (cls.isEmpty()) throw new IllegalArgumentException("no component");
            final Class<?> page = Class.forName(cls);
            // 该页的返回动作 = 弹出自己，回到父页面
            Runnable closer = this::popSettingsPage;
            android.view.View content;
            // 优先三参数契约（带 Intent，深层编辑页需要 server_id / job_id）
            try {
                java.lang.reflect.Method m3 = page.getMethod("buildDialog",
                        android.app.Activity.class, Runnable.class, android.content.Intent.class);
                content = (android.view.View) m3.invoke(null, this, closer, intent);
            } catch (NoSuchMethodException e2) {
                java.lang.reflect.Method m2 = page.getMethod("buildDialog",
                        android.app.Activity.class, Runnable.class);
                content = (android.view.View) m2.invoke(null, this, closer);
            }
            if (content == null) throw new IllegalStateException("null content");
            pushView(content, content.getTag(), page, onPopped);
        } catch (Throwable t) {
            // 页面未适配弹窗或构建失败：关闭设置弹窗，回退为普通全屏 Activity，保证功能可用
            dismissSettingsDialog();
            try { startActivity(intent); } catch (Throwable ignored) {}
        }
    }

    private void openSettingsPanel() {
        if (panelSettings == null) panelSettings = buildSettingsPanel();
        showPanel(panelSettings);
    }

    /** 上次崩溃堆栈（App 崩溃时写入 SharedPreferences）：弹窗展示 + 一键复制，可截图发给开发者 */
    private void showLastCrashIfAny() {
        try {
            final String last = getSharedPreferences("shuochen_crash", MODE_PRIVATE).getString("last", "");
            if (last.isEmpty()) return;
            getSharedPreferences("shuochen_crash", MODE_PRIVATE).edit().remove("last").apply();
            // 双重保险：启动时再复制一次（崩溃瞬间可能受系统剪贴板限制）
            com.shuochen.util.CrashLog.copy(this, last);
            String show = last.length() > 12000 ? last.substring(0, 12000) + "\n…（日志过长已截断，复制的是完整版）" : last;
            com.shuochen.util.AppDialog.confirm(this, T.get(this, "crash_title"),
                    "崩溃日志已自动复制到剪贴板，可直接粘贴发给开发者。\n\n" + show,
                    "复制并反馈", () -> {
                        com.shuochen.util.CrashLog.copy(this, last);
                        ToastUtil.show(this, "crash_copy_hint");
                        try {
                            android.content.Intent mail = new android.content.Intent(
                                    android.content.Intent.ACTION_SENDTO,
                                    android.net.Uri.parse("mailto:2416444244@qq.com"));
                            mail.putExtra(android.content.Intent.EXTRA_SUBJECT,
                                    "deepseek_feiwu_v1 崩溃日志");
                            mail.putExtra(android.content.Intent.EXTRA_TEXT, last);
                            startActivity(android.content.Intent.createChooser(mail, "发送崩溃日志"));
                        } catch (Throwable ignored) { }
                    },
                    T.get(this, "common_ok"), false, null);
        } catch (Exception ignored) { }
    }

    /** 右上角三点菜单：项目文件 / 设置（触发点下方弹出） */
    private void showMoreMenu(View anchor) {
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setBackground(ContextCompat.getDrawable(this, R.drawable.menu_bg));
        content.setPadding(dp(6), dp(6), dp(6), dp(6));

        PopupWindow pw = new PopupWindow(content, dp(200), ViewGroup.LayoutParams.WRAP_CONTENT, true);
        pw.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        pw.setFocusable(true);
        pw.setAnimationStyle(R.style.PopupAnim);
        pw.setElevation(dp(12));

        content.addView(makeMenuItem(T.get(this, "project_files"), R.drawable.ic_folder,
                ContextCompat.getColor(this, R.color.text_primary),
                () -> { pw.dismiss(); openFilesPanel(); }));
        content.addView(makeMenuItem(T.get(this, "settings"), R.drawable.ic_settings,
                ContextCompat.getColor(this, R.color.text_primary),
                () -> { pw.dismiss(); openSettingsFullscreen(); }));

        pw.showAsDropDown(anchor, 0, 0);
    }

    /** 菜单弹入动画由 PopupWindow 的 PopupAnim 统一负责，避免与窗口动画叠加 */

    /** Win11 风格菜单项：图标 + 文字，圆角按压态，行高≥40dp */
    private LinearLayout makeMenuItem(String text, int iconRes, int textColor, Runnable onClick) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBackground(ContextCompat.getDrawable(this, R.drawable.menu_item_bg));
        row.setPadding(dp(11), dp(8), dp(14), dp(8));
        row.setMinimumHeight(dp(36));

        ImageView icon = new ImageView(this);
        icon.setImageResource(iconRes);
        icon.setColorFilter(textColor);
        row.addView(icon, new LinearLayout.LayoutParams(dp(16), dp(16)));

        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextColor(textColor);
        tv.setTextSize(14);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tlp.leftMargin = dp(12);
        row.addView(tv, tlp);

        row.setOnClickListener(v -> onClick.run());
        return row;
    }

    private void showPanel(View panel) {
        if (panel.getParent() != null) ((ViewGroup) panel.getParent()).removeView(panel);
        panelHost.removeAllViews();
        panelHost.addView(panel);
        rightOverlay.setVisibility(View.VISIBLE);
        panel.setTranslationX(panelSlide());
        panel.animate().translationX(0).setDuration(Motion.PANEL_MS)
                .setInterpolator(Motion.EASE_IN_OUT).start();
        scrim.setAlpha(0f);
        scrim.animate().alpha(1f).setDuration(Motion.PANEL_MS).setInterpolator(Motion.EASE_IN_OUT).start();
        if (panel instanceof ViewGroup) Motion.enterChildren((ViewGroup) panel, 28, dp(10));  // 条目依次入场
    }

    /**
     * 按当前窗口宽度切换布局：平板（≥600dp）与网页版一致，左侧栏常驻且不可收回，
     * 隐藏汉堡键；小窗口回归手机抽屉式布局，侧栏收回抽屉、显示汉堡键。
     * 自由窗口 / 分屏调整大小时由 onConfigurationChanged 调用，幂等可反复执行。
     */
    private void applyTabletLayout() {
        boolean pin = Layouts.pinNav(this);
        tabletPinned = pin;
        // 切到手机模式时，若在平板显示着右侧内容页，立即清除（手机走全屏 Activity，不留覆盖层）
        if (!pin && contentPageHost != null && contentPageHost.getVisibility() == View.VISIBLE) {
            contentPageHost.clearAnimation();
            contentPageHost.setVisibility(View.GONE);
            contentPageHost.removeAllViews();
            contentPageHost.setAlpha(1f);
        }
        View sidebar = findViewById(R.id.sidebar);
        FrameLayout host = findViewById(R.id.navHost);
        if (pin) {
            // 平板：侧栏从抽屉取出，放进两列容器的左列，变成固定列
            findViewById(R.id.btnMenu).setVisibility(View.GONE);
            if (sidebar != null) {
                // 顺序很关键：先无动画关抽屉并强制清掉 ViewDragHelper 的 SETTLING 状态，再锁抽屉。
                // 否则若上次退出时抽屉是打开的（冷启动被系统恢复），setDrawerLockMode(LOCKED_CLOSED)
                // 会触发一次带动画 close，ViewDragHelper 进入 SETTLING 并捕获 sidebar；随后 sidebar
                // 被搬进 FrameLayout 换成 FrameLayout.LayoutParams，下一帧 computeScroll 继续 settle
                // 时对旧 captured view 强转 DrawerLayout.LayoutParams 就会 ClassCastException 崩溃。
                if (sidebar.getParent() == drawerLayout && drawerLayout.isDrawerOpen(androidx.core.view.GravityCompat.START)) {
                    drawerLayout.closeDrawer(androidx.core.view.GravityCompat.START, false);   // 无动画收拢
                }
                cancelDrawerSettle();                                 // 清掉 ViewDragHelper 残留 settle
                drawerLayout.setDrawerLockMode(DrawerLayout.LOCK_MODE_LOCKED_CLOSED);
                sidebar.animate().cancel();
                sidebar.clearAnimation();
                if (host != null && sidebar.getParent() != host) {
                    ViewGroup old = (ViewGroup) sidebar.getParent();
                    if (old != null) old.removeView(sidebar);
                    host.addView(sidebar, new FrameLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
                }
                // 无条件清掉抽屉动画残留的平移/透明/缩放变换并强制可见（即使 sidebar 已在
                // host 中也要执行，防止旧抽屉状态把内容画到屏幕外/置为不可见）
                sidebar.setTranslationX(0f);
                sidebar.setTranslationY(0f);
                sidebar.setX(0f);
                sidebar.setY(0f);
                sidebar.setScaleX(1f);
                sidebar.setScaleY(1f);
                sidebar.setAlpha(1f);
                sidebar.setVisibility(View.VISIBLE);
                // DrawerLayout 的 settle 帧可能晚于本帧，下一帧及动画结束后再兜底清变换并强制布局
                sidebar.post(() -> clearSidebarSettle(sidebar, host));
                sidebar.postDelayed(() -> clearSidebarSettle(sidebar, host), 320);
            }
        } else {
            // 手机：侧栏移回抽屉，恢复汉堡键与抽屉开合能力
            findViewById(R.id.btnMenu).setVisibility(View.VISIBLE);
            cancelDrawerSettle();   // 先清 settle，避免切换瞬间残留状态
            drawerLayout.setDrawerLockMode(DrawerLayout.LOCK_MODE_UNLOCKED);
            if (sidebar != null) {
                sidebar.animate().cancel();
                sidebar.clearAnimation();
                if (host != null && sidebar.getParent() == host) {
                    ((ViewGroup) sidebar.getParent()).removeView(sidebar);
                    sidebar.setTranslationX(0f);
                    sidebar.setTranslationY(0f);
                    sidebar.setX(0f);
                    sidebar.setY(0f);
                    sidebar.setScaleX(1f);
                    sidebar.setScaleY(1f);
                    sidebar.setAlpha(1f);
                    sidebar.setVisibility(View.VISIBLE);
                    DrawerLayout.LayoutParams slp = new DrawerLayout.LayoutParams(
                            getResources().getDimensionPixelSize(R.dimen.nav_width),
                            ViewGroup.LayoutParams.MATCH_PARENT, Gravity.START);
                    drawerLayout.addView(sidebar, slp);
                }
            }
        }
        // navHost 占位列宽：平板取资源断点（w600/w960 随窗口宽度命中），手机 0dp 不占空间
        if (host != null) {
            int w = pin ? getResources().getDimensionPixelSize(R.dimen.nav_host_width) : 0;
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    w, ViewGroup.LayoutParams.MATCH_PARENT);
            host.setLayoutParams(lp);
        }
    }

    /** 强制清掉 DrawerLayout 内部 ViewDragHelper 的拖动/settle 状态，避免侧栏被搬出抽屉后
     *  残留的 settle 帧仍持有 sidebar 并读取其 LayoutParams 而崩溃（ClassCastException）。
     *  用反射访问 DrawerLayout 私有的 mLeftDragger/mRightDragger，任何失败都静默忽略。 */
    private void cancelDrawerSettle() {
        try {
            for (String field : new String[]{"mLeftDragger", "mRightDragger"}) {
                java.lang.reflect.Field f = DrawerLayout.class.getDeclaredField(field);
                f.setAccessible(true);
                Object dragger = f.get(drawerLayout);
                if (dragger != null) {
                    java.lang.reflect.Method m = dragger.getClass().getMethod("cancel");
                    m.setAccessible(true);
                    m.invoke(dragger);
                }
            }
        } catch (Throwable ignored) {
            // 反射不可用时忽略：DrawerLayout 版本差异不影响主流程
        }
    }

    /** 兜底清理：DrawerLayout 抽屉动画（ViewDragHelper settle）若残留在 sidebar 上，
     *  会在移入 navHost 后的后续帧里继续写 translationX，把侧栏推出可视区域，表现为侧栏空白。
     *  这里在切换后下一帧 / 动画时长后各清一次变换并强制布局。 */
    private void clearSidebarSettle(View sidebar, FrameLayout host) {
        cancelDrawerSettle();   // 双保险：后续帧再清一次 settle，防止延迟触发
        if (sidebar == null || sidebar.getParent() != host) return;
        sidebar.setTranslationX(0f);
        sidebar.setTranslationY(0f);
        sidebar.setX(0f);
        sidebar.setY(0f);
        sidebar.setScaleX(1f);
        sidebar.setScaleY(1f);
        sidebar.setAlpha(1f);
        sidebar.setVisibility(View.VISIBLE);
        sidebar.requestLayout();
        if (host != null) host.requestLayout();
    }

    /**
     * 窗口尺寸变化（自由窗口 / 分屏缩放）：按新窗口宽度重新切换平板/手机布局，
     * 并刷新所有由资源断点驱动的控件尺寸（对话区留白、输入栏边距、气泡宽度等）。
     */
    @Override
    public void onConfigurationChanged(android.content.res.Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        boolean pin = Layouts.pinNav(this);
        boolean changed = pin != tabletPinned;
        // 先切换布局（侧栏搬移/汉堡键/尺寸刷新），再做全屏切换，避免两套状态交错执行
        applyTabletLayout();
        refreshResourceDimens();
        if (chatAdapter != null) chatAdapter.notifyDataSetChanged();
        // 布局切换后输入栏/按钮位置会变，下一帧按新位置重新定位光环，避免它留在旧位置而“消失”
        if (btnSend != null) btnSend.post(this::relayoutSendGlow);
        if (changed) {
            Fullscreen.applyIfTablet(this);
        }
    }

    /** 资源断点（w600/w960）随窗口切换后，手动刷新已 inflate 的控件尺寸 */
    private void refreshResourceDimens() {
        if (rvChat == null) return;
        int sidePad = getResources().getDimensionPixelSize(R.dimen.chat_side_padding);
        // 底部留白跟随底部输入栏真实高度；不要写死 84dp，否则输入栏/图片卡片变高后仍会遮住最后一条
        View dock = findViewById(R.id.bottomDock);
        int bottomInset = dock != null && dock.getHeight() > 0 ? dock.getHeight() + dp(18) : dp(84);
        rvChat.setPaddingRelative(sidePad, dp(72), sidePad, bottomInset);
        int hMargin = getResources().getDimensionPixelSize(R.dimen.input_bar_margin_h);
        ViewGroup.MarginLayoutParams ilp =
                (ViewGroup.MarginLayoutParams) inputBar.getLayoutParams();
        ilp.setMarginStart(hMargin);
        ilp.setMarginEnd(hMargin);
        inputBar.setLayoutParams(ilp);
        ViewGroup.MarginLayoutParams plp =
                (ViewGroup.MarginLayoutParams) pendingImageHost.getLayoutParams();
        plp.setMarginStart(hMargin);
        plp.setMarginEnd(hMargin);
        pendingImageHost.setLayoutParams(plp);
        etInput.setMinWidth(getResources().getDimensionPixelSize(R.dimen.input_bar_input_min));
    }

    /** 右侧面板滑入/滑出的位移量（比面板本身略宽，避免露边） */
    private int panelSlide() {
        return getResources().getDimensionPixelSize(R.dimen.side_panel_width) + dp(20);
    }

    /** 收起侧栏：平板上侧栏常驻，什么都不做 */
    private void closeNav() {
        if (sidebarSelectionMode) exitSelectionMode();
        if (!Layouts.pinNav(this)) drawerLayout.closeDrawers();
    }

    private void closePanel() {
        if (rightOverlay.getVisibility() != View.VISIBLE) return;
        if (panelHost.getChildCount() > 0) {
            View p = panelHost.getChildAt(0);
            p.animate().translationX(panelSlide()).setDuration(Motion.PANEL_MS - 40)
                    .setInterpolator(Motion.EASE_IN).withEndAction(() -> {
                rightOverlay.setVisibility(View.GONE);
                panelHost.removeAllViews();
            }).start();
            scrim.animate().alpha(0f).setDuration(Motion.PANEL_MS - 40)
                    .setInterpolator(Motion.EASE_IN).start();
        }
    }

    /** 通用面板骨架 */
    private LinearLayout panelSkeleton(String title) {
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setBackgroundResource(R.drawable.panel_bg);   // 只圆左侧两角，贴边不露底
        panel.setElevation(dp(12));   // 只用阴影分层；不 clipToOutline：
                                      // 背景是“仅左侧圆角”的非对称形状，裁剪会把右侧也切圆、平板贴边露底
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                getResources().getDimensionPixelSize(R.dimen.side_panel_width),
                ViewGroup.LayoutParams.MATCH_PARENT, Gravity.END);
        panel.setLayoutParams(lp);

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(8), dp(8), dp(12), dp(8));

        ImageButton back = new ImageButton(this);
        back.setImageResource(R.drawable.ic_back);
        back.setBackground(ContextCompat.getDrawable(this, R.drawable.icon_bg_solid));
        back.setOnClickListener(v -> closePanel());
        header.addView(back);

        TextView t = new TextView(this);
        t.setText(title);
        t.setTextColor(ContextCompat.getColor(this, R.color.text_primary));
        t.setTextSize(17);
        t.setTypeface(null, Typeface.BOLD);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tlp.setMargins(dp(10), 0, 0, 0);
        header.addView(t, tlp);
        panel.addView(header);
        return panel;
    }

    // ---- 项目文件面板（文件夹导航） ----
    private RecyclerView filesRv;
    private TextView filesPathTv;
    private View filesUpBtn;
    private String filesPath = "";

    private LinearLayout buildFilesPanel() {
        LinearLayout panel = panelSkeleton(T.get(this, "project_files"));
        // 项目文件是全局公共工作区，与是否选中对话无关：无需选择/新建对话即可直接浏览与上传
        // 路径栏
        LinearLayout pathBar = new LinearLayout(this);
        pathBar.setOrientation(LinearLayout.HORIZONTAL);
        pathBar.setGravity(Gravity.CENTER_VERTICAL);
        pathBar.setPadding(dp(14), dp(4), dp(14), dp(4));
        TextView up = new TextView(this);
        up.setText(T.get(this, "common_back_up"));
        up.setTextColor(ContextCompat.getColor(this, R.color.primary));
        up.setTextSize(13);
        up.setPadding(0, dp(6), dp(10), dp(6));
        pathBar.addView(up);
        filesUpBtn = up;
        TextView pathTv = new TextView(this);
        pathTv.setText("/");
        pathTv.setTextColor(ContextCompat.getColor(this, R.color.text_secondary));
        pathTv.setTextSize(13);
        pathTv.setPadding(dp(4), 0, 0, 0);
        pathBar.addView(pathTv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        // 右上角加号：上传本地文件到当前文件夹
        TextView plus = new TextView(this);
        plus.setText("+");
        plus.setTextColor(ContextCompat.getColor(this, R.color.primary));
        plus.setTextSize(22);
        plus.setGravity(Gravity.CENTER);
        plus.setTypeface(null, Typeface.BOLD);
        plus.setPadding(dp(12), dp(2), dp(4), dp(2));
        plus.setOnClickListener(v -> pickFileToUpload());
        pathBar.addView(plus);
        panel.addView(pathBar);
        filesPathTv = pathTv;

        RecyclerView rv = new RecyclerView(this);
        rv.setLayoutManager(new LinearLayoutManager(this));
        filesRv = rv;
        panel.addView(rv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        up.setOnClickListener(v -> {
            if (filesPath.contains("/")) filesPath = filesPath.substring(0, filesPath.lastIndexOf('/'));
            else filesPath = "";
            refreshFiles();
        });
        refreshFiles();
        return panel;
    }

    private void refreshFiles() {
        if (filesRv == null) return;
        filesPathTv.setText(filesPath.isEmpty() ? "/" : "/" + filesPath);
        filesUpBtn.setVisibility(filesPath.isEmpty() ? View.GONE : View.VISIBLE);
        java.io.File base = new java.io.File(workspaceDir(), filesPath);
        if (!base.exists()) base.mkdirs();
        java.io.File[] kids = base.listFiles();
        List<Models.FileItem> children = new ArrayList<>();
        if (kids != null) {
            java.util.Arrays.sort(kids, (a, b) -> {
                if (a.isDirectory() != b.isDirectory()) return a.isDirectory() ? -1 : 1;
                return a.getName().compareToIgnoreCase(b.getName());
            });
            for (java.io.File k : kids) {
                Models.FileItem fi = new Models.FileItem();
                fi.name = k.getName();
                fi.path = (filesPath.isEmpty() ? "" : filesPath + "/") + k.getName();
                fi.dir = k.isDirectory();
                if (!k.isDirectory()) fi.size = k.length();
                children.add(fi);
            }
        }
        filesRv.setAdapter(new FilesTreeAdapter(children));
    }

    private String parentOf(String path) {
        if (path == null) return "";
        int i = path.lastIndexOf('/');
        return i < 0 ? "" : path.substring(0, i);
    }

    // ---- 项目文件：上传本地文件（右上角加号） ----

    private void pickFileToUpload() {
        android.content.Intent intent = new android.content.Intent(android.content.Intent.ACTION_GET_CONTENT);
        intent.setType("*/*");
        intent.addCategory(android.content.Intent.CATEGORY_OPENABLE);
        try {
            startActivityForResult(android.content.Intent.createChooser(intent, T.get(this, "pick_upload_file")), 1004);
        } catch (Exception e) {
            ToastUtil.show(this, "picker_open_fail");
        }
    }

    private void uploadPickedFile(android.net.Uri uri) {
        try {
            java.io.InputStream is = getContentResolver().openInputStream(uri);
            if (is == null) { ToastUtil.show(this, "upload_read_fail"); return; }
            java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = is.read(buf)) != -1) bos.write(buf, 0, n);
            is.close();
            byte[] data = bos.toByteArray();
            String raw = queryDisplayName(uri);
            final String name = (raw == null || raw.isEmpty()) ? "upload.bin" : raw;
            final String folder = filesPath;
            try {
                java.io.File dir = new java.io.File(workspaceDir(), folder);
                if (!dir.exists()) dir.mkdirs();
                java.io.FileOutputStream fos = new java.io.FileOutputStream(new java.io.File(dir, name));
                fos.write(data);
                fos.close();
                ToastUtil.showFmt(MainActivity.this, "upload_ok" ,name);
                refreshFiles();
            } catch (Exception ex) {
                ToastUtil.showFmt(MainActivity.this, "upload_fail_with_msg" ,ex.getMessage() == null ? "IO" : ex.getMessage());
            }
        } catch (Exception e) {
            ToastUtil.show(this, "upload_fail");
        }
    }

    private String queryDisplayName(android.net.Uri uri) {
        String name = null;
        try (android.database.Cursor c = getContentResolver().query(uri, null, null, null, null)) {
            if (c != null && c.moveToFirst()) {
                int idx = c.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME);
                if (idx >= 0) name = c.getString(idx);
            }
        } catch (Exception ignored) {}
        return name;
    }

    // ---- 设置面板（卡片式，带头像） ----
    private LinearLayout buildSettingsPanel() {
        LinearLayout panel = panelSkeleton(T.get(this, "settings"));
        ScrollView sv = new ScrollView(this);
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(dp(20), dp(8), dp(20), dp(24));
        sv.addView(body);
        panel.addView(sv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        // 顶部用户卡片（带头像）—— Material3 卡片
        com.google.android.material.card.MaterialCardView userCard = new com.google.android.material.card.MaterialCardView(this);
        userCard.setRadius(dp(18));
        userCard.setCardBackgroundColor(ContextCompat.getColor(this, R.color.surface_variant));
        userCard.setCardElevation(dp(0));
        LinearLayout.LayoutParams uclp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        uclp.bottomMargin = dp(16);
        body.addView(userCard, uclp);

        LinearLayout userRow = new LinearLayout(this);
        userRow.setOrientation(LinearLayout.HORIZONTAL);
        userRow.setGravity(Gravity.CENTER_VERTICAL);
        userRow.setPadding(dp(16), dp(16), dp(16), dp(16));
        userCard.addView(userRow, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        ImageView avatar = new ImageView(this);
        applyUserAvatar(avatar);
        settingsAvatar = avatar;
        avatar.setOnClickListener(v -> showAvatarChooser(avatar));
        userRow.addView(avatar, new LinearLayout.LayoutParams(dp(52), dp(52)));

        LinearLayout userInfo = new LinearLayout(this);
        userInfo.setOrientation(LinearLayout.VERTICAL);
        userInfo.setPadding(dp(14), 0, 0, 0);
        TextView name = new TextView(this);
        name.setText(T.get(this, "settings_model"));
        name.setTextColor(ContextCompat.getColor(this, R.color.text_primary));
        name.setTextSize(16);
        name.setTypeface(null, Typeface.BOLD);
        userInfo.addView(name);
        String curModel = Config.getModel(this);
        // 当前模型行：品牌图标（按模型名自动识别）+ 模型名
        LinearLayout modelRow = new LinearLayout(this);
        modelRow.setOrientation(LinearLayout.HORIZONTAL);
        modelRow.setGravity(Gravity.CENTER_VERTICAL);
        ImageView modelLogo = new ImageView(this);
        RemoteAssets.get().into(modelLogo, modelIconName(curModel, Config.isModelConfigured(this)));
        modelRow.addView(modelLogo, new LinearLayout.LayoutParams(dp(18), dp(18)));
        TextView email = new TextView(this);
        email.setText(curModel == null || curModel.isEmpty() ? T.get(this, "common_loading") : curModel);
        email.setTextColor(ContextCompat.getColor(this, R.color.text_secondary));
        email.setTextSize(12);
        email.setPadding(dp(6), 0, 0, 0);
        modelRow.addView(email);
        userInfo.addView(modelRow);
        userRow.addView(userInfo, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        // 配置模型入口（点击进入接口/模型配置页；保持原 ic_pts 图标）
        String curModel2 = Config.getModel(this);
        clickableSettingsCard(body, "ic_pts", T.get(this, "settings_config_model"),
                curModel2 == null || curModel2.isEmpty() ? T.get(this, "common_loading") : curModel2,
                () -> openConfigModel());

        // 终端卡片（命令行）
        clickableSettingsCard(body, "ic_terminal", T.get(this, "nav_terminal"), T.get(this, "settings_terminal_val"),
                () -> openSubPage(TerminalActivity.class));

        // 版本卡片
        settingsCard(body, "ic_version", T.get(this, "settings_version"), currentVersion());
        clickableSettingsCard(body, "ic_qqgroup", T.get(this, "settings_qqgroup"), "",
                () -> openSubPage(AboutActivity.class));

        // 检查更新
        clickableSettingsCard(body, "ic_update", T.get(this, "settings_update"), T.get(this, "settings_update_val"), () -> checkUpdate(false));

        return panel;
    }

    /** 打开接口/模型配置页（设置面板入口：不清理当前配置，已配置也强制进入） */
    private void openConfigModel() {
        try {
            android.content.Intent i = new android.content.Intent(this, ConfigActivity.class);
            i.putExtra("force", true);
            if (com.shuochen.util.Layouts.pinNav(this)) {
                if (settingsDialog == null || !settingsDialog.isShowing()) showSettingsDialog();
                pushSettingsPage(i, null);
            } else {
                startActivity(i);
            }
        } catch (Throwable ignored) {
        }
    }

    /** 设置项卡片：左侧彩色图标块 + 标题 + 右侧值。iconName 为内置 drawable/<名称>.png */
    private TextView settingsCard(LinearLayout body, String iconName, String title, String value) {
        com.google.android.material.card.MaterialCardView card = new com.google.android.material.card.MaterialCardView(this);
        card.setRadius(getResources().getDimensionPixelSize(R.dimen.radius_card));
        card.setCardBackgroundColor(ContextCompat.getColor(this, R.color.surface_variant));
        card.setCardElevation(dp(0));
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        clp.bottomMargin = dp(10);
        body.addView(card, clp);

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(16), dp(14), dp(16), dp(14));
        card.addView(row, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // 左侧图标（服务端下发，加载中/失败时显示占位图形）
        ImageView icon = new ImageView(this);
        RemoteAssets.get().into(icon, iconName);
        row.addView(icon, new LinearLayout.LayoutParams(dp(36), dp(36)));

        TextView tv = new TextView(this);
        tv.setText(title);
        tv.setTextColor(ContextCompat.getColor(this, R.color.text_primary));
        tv.setTextSize(15);
        tv.setPadding(dp(12), 0, 0, 0);
        row.addView(tv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView val = new TextView(this);
        val.setText(value);
        val.setTextColor(ContextCompat.getColor(this, R.color.text_secondary));
        val.setTextSize(14);
        row.addView(val);
        return val;
    }

    /** 可点击的设置项卡片（整卡片响应点击） */
    private void clickableSettingsCard(LinearLayout body, String iconName, String title, String value, Runnable onClick) {
        settingsCard(body, iconName, title, value);
        int n = body.getChildCount();
        if (n > 0) {
            View card = body.getChildAt(n - 1);
            card.setClickable(true);
            card.setOnClickListener(v -> onClick.run());
            Motion.pressable(card);
        }
    }

    // ==================== 检查更新 ====================

    /**
     * 检查更新。
     * @param silentIfLatest 为 true 时若无更新不提示（用于启动时自动检查）
     */
    private void checkUpdate(boolean silentIfLatest) {
        // 正式检查更新：请求官方接口，对比版本后弹更新对话框
        com.shuochen.util.UpdateChecker.check(this, silentIfLatest);
    }

    /** 当前应用版本号（如 1.0.0） */
    private String currentVersion() {
        try {
            return getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (Exception e) {
            return "";
        }
    }

    /** 版本比较：a > b 返回正数，相等返回 0，否则负数 */
    private int compareVersion(String a, String b) {
        String[] pa = a.split("\\."), pb = b.split("\\.");
        int n = Math.max(pa.length, pb.length);
        for (int i = 0; i < n; i++) {
            int va = i < pa.length ? parseInt0(pa[i]) : 0;
            int vb = i < pb.length ? parseInt0(pb[i]) : 0;
            if (va != vb) return Integer.compare(va, vb);
        }
        return 0;
    }

    private int parseInt0(String s) {
        try { return Integer.parseInt(s.trim()); } catch (Exception e) { return 0; }
    }

    // ==================== 用户头像（本地存储） ====================

    /** 头像选择菜单：本地图片 / 默认头像 / 输入URL */
    private void showAvatarChooser(View anchor) {
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setBackground(ContextCompat.getDrawable(this, R.drawable.menu_bg));
        content.setPadding(dp(6), dp(6), dp(6), dp(6));

        final PopupWindow pw = new PopupWindow(content, dp(200), ViewGroup.LayoutParams.WRAP_CONTENT, true);
        pw.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        pw.setFocusable(true);
        pw.setAnimationStyle(R.style.PopupAnim);

        int tint = ContextCompat.getColor(this, R.color.nav_icon_tint);
        content.addView(makeMenuItem(T.get(this, "avatar_local"), R.drawable.ic_avatar_local, tint,
                () -> { pw.dismiss(); pickAvatarLocal(); }));
        content.addView(makeMenuItem(T.get(this, "avatar_default"), R.drawable.ic_avatar_default, tint,
                () -> { pw.dismiss(); resetAvatar(); }));
        content.addView(makeMenuItem(T.get(this, "avatar_input_url"), R.drawable.ic_avatar_url, tint,
                () -> { pw.dismiss(); inputAvatarUrl(); }));

        pw.showAsDropDown(anchor, 0, 0);
    }

    /** 按本地保存的头像来源（file: / URL / 空）应用到 ImageView */
    private void applyUserAvatar(ImageView iv) {
        if (iv == null) return;
        String src = Config.getAvatar(this);
        if (src == null || src.isEmpty()) {
            Avatar.circleUser(iv);
        } else if (src.startsWith("file:")) {
            Bitmap bmp = BitmapFactory.decodeFile(src.substring(5));
            if (bmp != null) setCircleBitmap(iv, bmp);
            else Avatar.circleUser(iv);
        } else if (src.startsWith("http")) {
            loadAvatarFromUrl(iv, src);
        } else {
            Avatar.circleUser(iv);
        }
    }

    private void setCircleBitmap(ImageView iv, Bitmap bmp) {
        try {
            RoundedBitmapDrawable d = RoundedBitmapDrawableFactory.create(getResources(), bmp);
            d.setCircular(true);
            d.setAntiAlias(true);
            iv.setImageDrawable(d);
        } catch (Exception ignored) {}
    }

    private void loadAvatarFromUrl(final ImageView iv, final String url) {
        new Thread(() -> {
            try {
                okhttp3.Request req = new okhttp3.Request.Builder().url(url).build();
                try (okhttp3.Response resp = Api.CLIENT.newCall(req).execute()) {
                    byte[] bytes = resp.body() != null ? resp.body().bytes() : null;
                    if (bytes != null && bytes.length > 0) {
                        final Bitmap bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.length);
                        if (bmp != null) {
                            runOnUiThread(() -> setCircleBitmap(iv, bmp));
                            return;
                        }
                    }
                }
            } catch (Exception ignored) {}
            runOnUiThread(() -> Avatar.circleUser(iv));
        }).start();
    }

    /** 从相册选择本地图片 */
    private void pickAvatarLocal() {
        android.content.Intent intent = new android.content.Intent(android.content.Intent.ACTION_GET_CONTENT);
        intent.setType("image/*");
        intent.addCategory(android.content.Intent.CATEGORY_OPENABLE);
        intent.addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try {
            startActivityForResult(android.content.Intent.createChooser(intent, T.get(this, "avatar_pick_title")), 1003);
        } catch (Exception e) {
            ToastUtil.show(this, "album_open_fail");
        }
    }

    /** 把选中的本地图片复制到内部存储并应用（后台解码，避免主线程卡死） */
    private void saveAvatarFromUri(android.net.Uri uri) {
        ToastUtil.show(this, "正在处理头像…");
        new Thread(() -> {
            try {
                android.graphics.BitmapFactory.Options bounds = new android.graphics.BitmapFactory.Options();
                bounds.inJustDecodeBounds = true;
                java.io.InputStream probe = getContentResolver().openInputStream(uri);
                if (probe == null) {
                    runOnUiThread(() -> ToastUtil.show(this, "avatar_read_fail"));
                    return;
                }
                android.graphics.BitmapFactory.decodeStream(probe, null, bounds);
                probe.close();
                int sample = 1;
                int max = Math.max(bounds.outWidth, bounds.outHeight);
                while (max / (sample * 2) >= 512) sample *= 2;
                android.graphics.BitmapFactory.Options opts = new android.graphics.BitmapFactory.Options();
                opts.inSampleSize = sample;
                java.io.InputStream is = getContentResolver().openInputStream(uri);
                if (is == null) {
                    runOnUiThread(() -> ToastUtil.show(this, "avatar_read_fail"));
                    return;
                }
                android.graphics.Bitmap bmp = android.graphics.BitmapFactory.decodeStream(is, null, opts);
                is.close();
                if (bmp == null) {
                    runOnUiThread(() -> ToastUtil.showText(this, "", "图片格式不支持，换一张 JPG/PNG"));
                    return;
                }
                int w = bmp.getWidth(), h = bmp.getHeight();
                if (w > 512 || h > 512) {
                    float scale = 512f / Math.max(w, h);
                    android.graphics.Bitmap scaled = android.graphics.Bitmap.createScaledBitmap(
                            bmp, Math.max(1, Math.round(w * scale)), Math.max(1, Math.round(h * scale)), true);
                    if (scaled != bmp) bmp.recycle();
                    bmp = scaled;
                }
                java.io.File f = new java.io.File(getFilesDir(), "avatar.jpg");
                try (java.io.FileOutputStream fos = new java.io.FileOutputStream(f)) {
                    bmp.compress(android.graphics.Bitmap.CompressFormat.JPEG, 88, fos);
                }
                bmp.recycle();
                Config.setAvatar(this, "file:" + f.getAbsolutePath());
                com.shuochen.util.CloudSync.requestSync(getApplicationContext());
                runOnUiThread(() -> {
                    if (settingsAvatar != null) applyUserAvatar(settingsAvatar);
                    applyUserAvatar(findViewById(R.id.navHomeAvatar));
                    ToastUtil.show(this, "avatar_updated");
                });
            } catch (Throwable e) {
                com.shuochen.util.AppLog.e("Avatar", "设置头像失败", e);
                runOnUiThread(() -> ToastUtil.show(this, "avatar_set_fail"));
            }
        }, "avatar-save").start();
    }

    private byte[] readAllBytes(java.io.InputStream is) throws java.io.IOException {
        java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = is.read(buf)) != -1) bos.write(buf, 0, n);
        return bos.toByteArray();
    }

    /** 输入图片 URL 作为头像 */
    private void inputAvatarUrl() {
        showInputDialog(T.get(this, "avatar_url_title"), T.get(this, "avatar_url_hint"), "", T.get(this, "common_ok"), (url, extra) -> {
            url = url.trim();
            if (!url.startsWith("http://") && !url.startsWith("https://")) {
                ToastUtil.show(this, "avatar_url_bad");
                return;
            }
            Config.setAvatar(this, url);
            if (settingsAvatar != null) applyUserAvatar(settingsAvatar);
            applyUserAvatar(findViewById(R.id.navHomeAvatar));
            com.shuochen.util.CloudSync.requestSync(getApplicationContext());
            ToastUtil.show(this, "avatar_updated");
        });
    }

    /** 恢复默认头像 */
    private void resetAvatar() {
        Config.setAvatar(this, "");
        if (settingsAvatar != null) applyUserAvatar(settingsAvatar);
        applyAppIconRounded(findViewById(R.id.navHomeAvatar));
        com.shuochen.util.CloudSync.requestSync(getApplicationContext());
        ToastUtil.show(this, "avatar_reset_done");
    }

    /** 更新提示弹窗：可跳过（点击"跳过"或外部关闭） */
    private void showUpdateDialog(String latest, String url, boolean force) {
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setBackground(ContextCompat.getDrawable(this, R.drawable.dialog_bg));
        content.setPadding(dp(20), dp(16), dp(20), dp(12));

        TextView title = new TextView(this);
        title.setText(T.fmt(this, "update_found_title", latest));
        title.setTextColor(ContextCompat.getColor(this, R.color.text_primary));
        title.setTextSize(16);
        title.setTypeface(null, Typeface.BOLD);
        content.addView(title);

        TextView msg = new TextView(this);
        msg.setText(T.fmt(this, "update_found_body", currentVersion()));
        msg.setTextColor(ContextCompat.getColor(this, R.color.text_secondary));
        msg.setTextSize(14);
        msg.setLineSpacing(3, 1.0f);
        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        mlp.topMargin = dp(10);
        content.addView(msg, mlp);

        LinearLayout btns = new LinearLayout(this);
        btns.setOrientation(LinearLayout.HORIZONTAL);
        btns.setGravity(Gravity.END);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        blp.topMargin = dp(6);
        content.addView(btns, blp);

        if (!force) {
            TextView skip = new TextView(this);
            skip.setText(T.get(this, "update_skip"));
            skip.setTextColor(ContextCompat.getColor(this, R.color.text_secondary));
            skip.setTextSize(14);
            skip.setPadding(dp(12), dp(10), dp(12), dp(10));
            btns.addView(skip);
        }
        TextView go = new TextView(this);
        go.setText(T.get(this, "update_go"));
        go.setTextColor(ContextCompat.getColor(this, R.color.primary));
        go.setTextSize(14);
        go.setTypeface(null, Typeface.BOLD);
        go.setPadding(dp(16), dp(10), dp(4), dp(10));
        btns.addView(go);

        android.app.Dialog d = new android.app.Dialog(this);
        d.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE);
        d.setContentView(content);
        android.view.Window w = d.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            w.setLayout((int) Math.min(getResources().getDimensionPixelSize(R.dimen.dialog_max_width),
                        getResources().getDisplayMetrics().widthPixels - dp(32)),
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            w.setGravity(Gravity.CENTER);
        }
        Motion.enterDialog(d, this);
        d.setCanceledOnTouchOutside(!force); // 非强制更新可点外部关闭
        if (force) d.setCancelable(false);

        if (!force) {
            ((TextView) btns.getChildAt(0)).setOnClickListener(v -> d.dismiss());
        }
        go.setOnClickListener(v -> {
            if (url == null || url.isEmpty()) {
                // 强制升级且更新地址缺失：不得关闭弹窗，防止绕过强制升级
                ToastUtil.show(this, "update_no_link");
                return;
            }
            d.dismiss();
            try {
                startActivity(new android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(url)));
            } catch (Exception e) {
                ToastUtil.show(this, "update_link_fail");
            }
        });
        d.show();
    }

    private TextView sectionLabel(String s) {
        TextView tv = new TextView(this);
        tv.setText(s);
        tv.setTextColor(ContextCompat.getColor(this, R.color.primary));
        tv.setTextSize(13);
        tv.setTypeface(null, Typeface.BOLD);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(18);
        lp.bottomMargin = dp(6);
        tv.setLayoutParams(lp);
        return tv;
    }

    private TextView infoRow(LinearLayout body, String k, String v) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(0, dp(10), 0, dp(10));
        TextView kk = new TextView(this);
        kk.setText(k);
        kk.setTextColor(ContextCompat.getColor(this, R.color.text_primary));
        kk.setTextSize(14);
        row.addView(kk, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView vv = new TextView(this);
        vv.setText(v);
        vv.setTextColor(ContextCompat.getColor(this, R.color.text_secondary));
        vv.setTextSize(14);
        vv.setGravity(Gravity.END);
        row.addView(vv);
        body.addView(row);
        return vv;
    }

    // ==================== 弹窗（居中、圆角） ====================

    /**
     * 居中弹窗窗口统一设置：固定在屏幕正中，宽度取 dialog_max_width 与屏宽的较小值。
     * 不再用 PopupWindow 贴着触发点下方显示 —— 矮屏/横屏/侧栏底部按钮触发时，
     * 弹窗会整块掉到屏幕外面，确认键点不到。
     */
    private android.app.Dialog centeredDialog(View content) {
        android.app.Dialog d = new android.app.Dialog(this);
        d.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE);
        d.setContentView(content);
        android.view.Window w = d.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            w.setLayout((int) Math.min(getResources().getDimensionPixelSize(R.dimen.dialog_max_width),
                            getResources().getDisplayMetrics().widthPixels - dp(32)),
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            w.setGravity(Gravity.CENTER);
        }
        Motion.enterDialog(d, this);
        return d;
    }

    /** 确认框：屏幕居中 */
    private void showConfirmCentered(String title, String message, Runnable onOk) {
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setBackground(ContextCompat.getDrawable(this, R.drawable.menu_bg));
        content.setPadding(dp(20), dp(16), dp(20), dp(12));

        TextView t = new TextView(this);
        t.setText(title);
        t.setTextColor(ContextCompat.getColor(this, R.color.text_primary));
        t.setTextSize(16);
        t.setTypeface(null, Typeface.BOLD);
        content.addView(t);

        TextView m = new TextView(this);
        m.setText(message);
        m.setTextColor(ContextCompat.getColor(this, R.color.text_secondary));
        m.setTextSize(14);
        m.setLineSpacing(3, 1.0f);
        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        mlp.topMargin = dp(10);
        content.addView(m, mlp);

        LinearLayout btns = new LinearLayout(this);
        btns.setOrientation(LinearLayout.HORIZONTAL);
        btns.setGravity(Gravity.END);
        TextView cancel = new TextView(this);
        cancel.setText(T.get(this, "common_cancel"));
        cancel.setTextColor(ContextCompat.getColor(this, R.color.text_secondary));
        cancel.setTextSize(14);
        cancel.setPadding(dp(12), dp(10), dp(12), dp(10));
        btns.addView(cancel);
        TextView ok = new TextView(this);
        ok.setText(T.get(this, "common_confirm"));
        ok.setTextColor(ContextCompat.getColor(this, R.color.primary));
        ok.setTextSize(14);
        ok.setTypeface(null, Typeface.BOLD);
        ok.setPadding(dp(16), dp(10), dp(4), dp(10));
        btns.addView(ok);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        blp.topMargin = dp(6);
        content.addView(btns, blp);

        android.app.Dialog d = centeredDialog(content);
        Motion.pressable(cancel);
        cancel.setOnClickListener(v -> d.dismiss());
        ok.setOnClickListener(v -> { d.dismiss(); onOk.run(); });
        d.show();
    }

    /** 输入弹窗（屏幕居中） */
    private void showInputDialog(String title, String inputHint, String contentHint, String okText,
                                 java.util.function.BiConsumer<String, String> onDone) {
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setBackground(ContextCompat.getDrawable(this, R.drawable.menu_bg));
        content.setPadding(dp(20), dp(16), dp(20), dp(12));

        TextView head = new TextView(this);
        head.setText(title);
        head.setTextColor(ContextCompat.getColor(this, R.color.text_primary));
        head.setTextSize(16);
        head.setTypeface(null, Typeface.BOLD);
        content.addView(head);

        final EditText etPath = new EditText(this);
        etPath.setHint(inputHint);
        etPath.setTextColor(ContextCompat.getColor(this, R.color.text_primary));
        etPath.setHintTextColor(ContextCompat.getColor(this, R.color.text_secondary));
        etPath.setTextSize(14);
        etPath.setSingleLine(true);
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        plp.topMargin = dp(12);
        content.addView(etPath, plp);

        final EditText etContent;
        if (contentHint != null && !contentHint.isEmpty()) {
            etContent = new EditText(this);
            etContent.setHint(contentHint);
            etContent.setTextColor(ContextCompat.getColor(this, R.color.text_primary));
            etContent.setHintTextColor(ContextCompat.getColor(this, R.color.text_secondary));
            etContent.setTextSize(14);
            etContent.setMinLines(3);
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            clp.topMargin = dp(10);
            content.addView(etContent, clp);
        } else {
            etContent = null;
        }

        LinearLayout btns = new LinearLayout(this);
        btns.setOrientation(LinearLayout.HORIZONTAL);
        btns.setGravity(Gravity.END);
        TextView cancel = new TextView(this);
        cancel.setText(T.get(this, "common_cancel"));
        cancel.setTextColor(ContextCompat.getColor(this, R.color.text_secondary));
        cancel.setTextSize(14);
        cancel.setPadding(dp(12), dp(10), dp(12), dp(10));
        btns.addView(cancel);
        TextView ok = new TextView(this);
        ok.setText(okText == null || okText.isEmpty() ? T.get(this, "common_ok") : okText);
        ok.setTextColor(ContextCompat.getColor(this, R.color.primary));
        ok.setTextSize(14);
        ok.setTypeface(null, Typeface.BOLD);
        ok.setPadding(dp(16), dp(10), dp(4), dp(10));
        btns.addView(ok);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        blp.topMargin = dp(6);
        content.addView(btns, blp);

        android.app.Dialog d = centeredDialog(content);
        Motion.pressable(cancel);
        cancel.setOnClickListener(v -> d.dismiss());
        ok.setOnClickListener(v -> {
            String value = etPath.getText().toString().trim();
            if (value.isEmpty()) { ToastUtil.show(this, "common_input_empty"); return; }
            d.dismiss();
            onDone.accept(value, etContent == null ? "" : etContent.getText().toString());
        });
        d.show();
    }

    private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    /* ==================== 临时命令行会话：按钮显隐 + 实时状态弹窗 ==================== */

    /** 会话状态变化：控制侧边栏圆形按钮显隐，并实时刷新已打开的弹窗 */
    private void onCmdSessionChanged(com.shuochen.util.CommandSessionManager.Snap s) {
        View btn = findViewById(R.id.btnCmdSession);
        if (btn != null) {
            boolean show = s.active;
            if (show != cmdSessionBtnVisible) {
                cmdSessionBtnVisible = show;
                animateCmdSessionBtn(btn, show);
            }
        }
        if (cmdSessionDialog != null && cmdSessionDialog.isShowing()) {
            refreshCmdSessionDialog(s);
        } else if (s != null && !s.active) {
            // 会话已关闭：关掉可能残留的弹窗引用
            cmdSessionDialog = null;
            cmdSessionStatusView = null;
            cmdSessionBodyView = null;
        }
    }

    /** 命令会话按钮显隐动画：出现=放大淡入，消失=缩小淡出后隐藏。用 tag 防止快速切换时动画错乱。 */
    private void animateCmdSessionBtn(View btn, boolean show) {
        btn.animate().cancel();
        if (show) {
            btn.setVisibility(View.VISIBLE);
            btn.setAlpha(0f);
            btn.setScaleX(0.5f);
            btn.setScaleY(0.5f);
            btn.animate().alpha(1f).scaleX(1f).scaleY(1f)
                    .setDuration(Motion.DIALOG_MS)
                    .setInterpolator(Motion.EASE_OUT)
                    .start();
        } else {
            btn.animate().alpha(0f).scaleX(0.5f).scaleY(0.5f)
                    .setDuration(Motion.PRESS_MS + 60)
                    .setInterpolator(Motion.EASE_IN)
                    .withEndAction(() -> {
                        // 动画结束时若会话又被激活，则不隐藏（避免快速切换错乱）
                        if (!cmdSessionBtnVisible) btn.setVisibility(View.GONE);
                    })
                    .start();
        }
    }

    /** 点圆形按钮：构建并弹出会话状态弹窗 */
    private void openCmdSessionDialog() {
        com.shuochen.util.CommandSessionManager.Snap s =
                com.shuochen.util.CommandSessionManager.get(this).snapshot();
        if (!s.active) return;   // 无会话不弹（按钮此时也应隐藏）

        int pad = dp(18);
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(ContextCompat.getColor(this, R.color.surface));
        cmdSessionScroll = scroll;
        cmdSessionFollowBottom = true;   // 每次打开默认跟随最新，打开即定位到底部
        // 用户上滑离开底部→暂停跟随并显示「回到底部」；滑回底部→恢复跟随
        scroll.setOnScrollChangeListener((v, scrollX, scrollY, oldScrollX, oldScrollY) -> {
            android.view.View child = scroll.getChildAt(0);
            if (child == null) return;
            int distToBottom = child.getMeasuredHeight() - scroll.getHeight() - scrollY;
            boolean atBottom = distToBottom <= dp(80);
            cmdSessionFollowBottom = atBottom;
            if (cmdSessionToBottomBtn != null) {
                cmdSessionToBottomBtn.setVisibility(atBottom ? View.GONE : View.VISIBLE);
            }
        });
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(pad, pad, pad, pad);
        scroll.addView(box, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // 标题行：标题 + 关闭按钮
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        box.addView(header, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView title = new TextView(this);
        title.setText(T.get(this, "cmd_session_title"));
        title.setTextColor(ContextCompat.getColor(this, R.color.text_primary));
        title.setTextSize(19);
        title.setTypeface(null, Typeface.BOLD);
        header.addView(title, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView closeBtn = new TextView(this);
        closeBtn.setText(T.get(this, "cmd_session_close"));
        closeBtn.setTextSize(14);
        closeBtn.setTextColor(ContextCompat.getColor(this, R.color.primary));
        closeBtn.setPadding(dp(12), dp(6), dp(12), dp(6));
        closeBtn.setBackground(ContextCompat.getDrawable(this, R.drawable.chip_solid_bg));
        closeBtn.setOnClickListener(v -> {
            if (cmdSessionDialog != null && cmdSessionDialog.isShowing()) cmdSessionDialog.dismiss();
        });
        header.addView(closeBtn, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // 实时状态行
        cmdSessionStatusView = new TextView(this);
        cmdSessionStatusView.setTextSize(13);
        cmdSessionStatusView.setTextColor(ContextCompat.getColor(this, R.color.text_secondary));
        LinearLayout.LayoutParams stLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        stLp.topMargin = dp(6);
        box.addView(cmdSessionStatusView, stLp);

        // 分隔线
        View div = new View(this);
        div.setBackgroundColor(ContextCompat.getColor(this, R.color.border));
        LinearLayout.LayoutParams dvLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 1);
        dvLp.topMargin = dp(12);
        dvLp.bottomMargin = dp(10);
        box.addView(div, dvLp);

        // 命令列表：深色终端屏幕风格，命令/输出按 ANSI 彩色显示（像电脑终端）
        cmdSessionBodyView = new TextView(this);
        cmdSessionBodyView.setTextSize(13);
        cmdSessionBodyView.setTextColor(0xFFC9D1D9);
        cmdSessionBodyView.setTypeface(Typeface.MONOSPACE);
        cmdSessionBodyView.setTextIsSelectable(true);
        cmdSessionBodyView.setBackgroundColor(0xFF0B0F14);
        cmdSessionBodyView.setPadding(dp(12), dp(10), dp(12), dp(10));
        box.addView(cmdSessionBodyView, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // 用 FrameLayout 包住滚动内容，右下角叠加「回到底部」按钮
        android.widget.FrameLayout frame = new android.widget.FrameLayout(this);
        frame.addView(scroll, new android.widget.FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        TextView toBottom = new TextView(this);
        toBottom.setText(T.get(this, "cmd_session_to_bottom"));
        toBottom.setTextSize(13);
        toBottom.setTextColor(ContextCompat.getColor(this, R.color.primary));
        toBottom.setTypeface(null, Typeface.BOLD);
        toBottom.setPadding(dp(14), dp(8), dp(14), dp(8));
        toBottom.setBackground(ContextCompat.getDrawable(this, R.drawable.chip_solid_bg));
        toBottom.setVisibility(View.GONE);   // 默认在底部，按钮隐藏
        toBottom.setOnClickListener(v -> {
            cmdSessionFollowBottom = true;
            toBottom.setVisibility(View.GONE);
            cmdSessionScroll.post(() -> cmdSessionScroll.fullScroll(ScrollView.FOCUS_DOWN));
        });
        cmdSessionToBottomBtn = toBottom;
        android.widget.FrameLayout.LayoutParams tbLp = new android.widget.FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM | Gravity.END);
        tbLp.rightMargin = dp(16);
        tbLp.bottomMargin = dp(16);
        frame.addView(toBottom, tbLp);

        boolean tablet = com.shuochen.util.Layouts.pinNav(this);
        if (tablet) {
            // 平板：居中弹窗
            cmdSessionDialog = com.shuochen.util.PageDialog.show(this, frame, 560, 0.72f);
        } else {
            // 手机：全屏（宽高撑满），内容仍用同一套 View
            android.app.Dialog d = new android.app.Dialog(this, android.R.style.Theme_Material_NoActionBar_Fullscreen);
            d.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE);
            d.setContentView(frame);
            android.view.Window w = d.getWindow();
            if (w != null) {
                w.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(
                        ContextCompat.getColor(this, R.color.surface)));
                w.setGravity(android.view.Gravity.CENTER);
                w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
            }
            cmdSessionDialog = d;
            com.shuochen.util.Motion.enterDialog(d, this);
            d.show();
        }
        cmdSessionDialog.setOnDismissListener(d -> {
            cmdSessionDialog = null;
            cmdSessionStatusView = null;
            cmdSessionBodyView = null;
            cmdSessionScroll = null;
            cmdSessionToBottomBtn = null;
        });
        refreshCmdSessionDialog(s);
    }

    /** 刷新弹窗内容：状态行 + 全部命令与输出 */
    private void refreshCmdSessionDialog(com.shuochen.util.CommandSessionManager.Snap s) {
        if (s == null) return;
        if (cmdSessionStatusView != null) {
            if (s.active) {
                long min = s.remainingMs / 60000L;
                long sec = (s.remainingMs % 60000L) / 1000L;
                String remain = min + ":" + String.format(Locale.US, "%02d", sec);
                cmdSessionStatusView.setText(T.get(this, "cmd_session_active") + "  ·  "
                        + String.format(T.get(this, "cmd_session_remaining"), remain));
            } else {
                cmdSessionStatusView.setText(T.get(this, "cmd_session_idle"));
            }
        }
        if (cmdSessionBodyView != null) {
            if (s.items == null || s.items.isEmpty()) {
                cmdSessionBodyView.setText(T.get(this, "cmd_session_empty"));
                cmdSessionBodyView.setTypeface(Typeface.DEFAULT);
            } else {
                cmdSessionBodyView.setTypeface(Typeface.MONOSPACE);
                StringBuilder sb = new StringBuilder();
                int idx = 1;
                for (com.shuochen.util.CommandSessionManager.Item it : s.items) {
                    String state = it.running ? T.get(this, "cmd_session_running")
                            : (Boolean.TRUE.equals(it.success) ? T.get(this, "cmd_session_done")
                            : T.get(this, "cmd_session_failed"));
                    int stateColor = it.running ? 33 : (Boolean.TRUE.equals(it.success) ? 32 : 31);
                    // 提示符亮青、命令亮绿、状态按运行(黄)/成功(绿)/失败(红)着色——像电脑终端
                    sb.append(com.shuochen.util.AnsiSpannable.wrap(96, "[" + (idx++) + "] $"))
                      .append(' ')
                      .append(com.shuochen.util.AnsiSpannable.wrap(92, it.command == null ? "" : it.command))
                      .append("  ")
                      .append(com.shuochen.util.AnsiSpannable.wrap(stateColor, "(" + state + ")"))
                      .append('\n');
                    if (it.output != null && !it.output.isEmpty()) {
                        sb.append(it.output);
                        if (!it.output.endsWith("\n")) sb.append('\n');
                    }
                    sb.append("\n");
                }
                // AI 命令行会话最多显示 800 行：只保留最近的，避免长会话无限增长
                String full = com.shuochen.util.AnsiSpannable.keepLastLines(sb.toString(), 800);
                cmdSessionBodyView.setText(
                        com.shuochen.util.AnsiSpannable.render(full, 0xFFC9D1D9),
                        TextView.BufferType.SPANNABLE);
            }
            // 跟随模式：内容更新后自动滚到底部。
            // 执行前二次校验 follow，避免用户刚上滑（follow 已置 false）却被排队的滚动拉回。
            if (cmdSessionFollowBottom && cmdSessionScroll != null) {
                cmdSessionScroll.post(() -> {
                    if (cmdSessionFollowBottom && cmdSessionScroll != null) {
                        cmdSessionScroll.fullScroll(ScrollView.FOCUS_DOWN);
                    }
                });
            }
        }
    }

    /** 侧边栏标题左侧图标：用软件图标（ic_launcher），按控件尺寸缩放后加圆角 */
    private void applyAppIconRounded(ImageView iv) {
        if (iv == null) return;
        try {
            Bitmap src = BitmapFactory.decodeResource(getResources(), R.mipmap.ic_launcher);
            if (src == null) return;
            int w = iv.getLayoutParams() != null && iv.getLayoutParams().width > 0
                    ? iv.getLayoutParams().width : dp(28);
            Bitmap scaled = Bitmap.createScaledBitmap(src, w, w, true);
            RoundedBitmapDrawable d = RoundedBitmapDrawableFactory.create(getResources(), scaled);
            d.setCornerRadius(dp(6));
            d.setAntiAlias(true);
            iv.setImageDrawable(d);
        } catch (Throwable ignored) { }
    }

    /** 照片网格统一间距（4 列） */
    class GridGap extends RecyclerView.ItemDecoration {
        private final int gap;

        GridGap(int gap) { this.gap = gap; }

        @Override
        public void getItemOffsets(@NonNull android.graphics.Rect outRect, @NonNull View view,
                                   @NonNull RecyclerView parent, @NonNull RecyclerView.State state) {
            int pos = parent.getChildAdapterPosition(view);
            if (pos < 0) return;
            int col = pos % 4;
            outRect.left = col == 0 ? 0 : gap / 2;
            outRect.right = col == 3 ? 0 : gap / 2;
            outRect.top = gap;
        }
    }

    /** 设备照片缩略图网格适配器（4 列正方形圆角） */
    class PhotoAdapter extends RecyclerView.Adapter<PhotoAdapter.VH> {
        interface OnPick { void onPick(Uri u); }

        private final List<Uri> uris;
        private final int cell, radiusPx;
        private OnPick onPick;

        PhotoAdapter(List<Uri> uris, int cell, int radiusPx) {
            this.uris = uris;
            this.cell = cell;
            this.radiusPx = radiusPx;
        }

        void setOnPick(OnPick p) { onPick = p; }

        @Override @NonNull public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            ImageView iv = new ImageView(parent.getContext());
            iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            iv.setBackgroundColor(Color.parseColor("#E9E9ED"));
            return new VH(iv);
        }

        @Override public void onBindViewHolder(@NonNull VH h, int position) {
            final Uri uri = uris.get(position);
            h.iv.setTag(uri);
            h.iv.setImageDrawable(null);
            Bitmap cached = photoCache.get(uri);
            if (cached != null) {
                h.iv.setImageBitmap(Rounded.crop(cached, radiusPx));
                return;
            }
            new Thread(() -> {
                final Bitmap b = photoThumb(uri);
                if (b == null) return;
                final Bitmap rounded = Rounded.crop(b, radiusPx);
                h.iv.post(() -> {
                    if (h.iv.getTag() == uri) h.iv.setImageBitmap(rounded);
                });
            }).start();
        }

        @Override public int getItemCount() { return uris.size(); }

        class VH extends RecyclerView.ViewHolder {
            final ImageView iv;

            VH(@NonNull View v) {
                super(v);
                iv = (ImageView) v;
                v.setLayoutParams(new RecyclerView.LayoutParams(cell, cell));
                v.setOnClickListener(vv -> {
                    int p = getAdapterPosition();
                    if (p >= 0 && onPick != null) onPick.onPick(uris.get(p));
                });
            }
        }
    }


    private static final int ROW_CONV = 0;
    private static final int ROW_FOLDER = 1;
    private static final int ROW_NEW_FOLDER = 2;
    private static final int ROW_PIN_HEADER = 3;
    private static final int ROW_TIME_HEADER = 4;

    private static class SidebarRow {
        int type;
        Models.Conversation conv;
        Models.Folder folder;
        int count;
        String label;
    }

    /** 侧栏行：置顶 + 未分类会话 + 文件夹（可折叠）+ 新建文件夹入口 */
    private void rebuildSidebarRows() {
        sidebarRows.clear();
        // 新建文件夹入口固定在顶部，避免几百条历史把入口压到最下面
        if (!sidebarSelectionMode) {
            SidebarRow add = new SidebarRow();
            add.type = ROW_NEW_FOLDER;
            sidebarRows.add(add);
        }

        // 置顶区：置顶对话从“最近/未分类”移出；已放进文件夹的对话仍保留在文件夹里，避免用户找不到
        boolean hasPinned = false;
        for (Models.Conversation c : conversations) {
            if (c.pinned) { hasPinned = true; break; }
        }
        if (hasPinned) {
            SidebarRow header = new SidebarRow();
            header.type = ROW_PIN_HEADER;
            sidebarRows.add(header);
            for (Models.Conversation c : conversations) {
                if (c.pinned) {
                    SidebarRow r = new SidebarRow();
                    r.type = ROW_CONV;
                    r.conv = c;
                    sidebarRows.add(r);
                }
            }
        }

        // 文件夹分组：文件夹里的置顶对话仍保留，避免置顶后从文件夹消失
        for (Models.Folder f : folders) {
            SidebarRow h = new SidebarRow();
            h.type = ROW_FOLDER;
            h.folder = f;
            h.count = 0;
            for (Models.Conversation c : conversations) {
                if (c.folderId == f.id) h.count++;
            }
            sidebarRows.add(h);
            if (expandedFolders.contains(f.id)) {
                for (Models.Conversation c : conversations) {
                    if (c.folderId == f.id) {
                        SidebarRow r = new SidebarRow();
                        r.type = ROW_CONV;
                        r.conv = c;
                        sidebarRows.add(r);
                    }
                }
            }
        }
        // 未分类会话按“今天 / 昨天 / 7 天内 / 更早”分组，和参考图一致。
        // 置顶对话已经在顶部出现，不在时间分组里重复。
        String currentGroup = null;
        for (Models.Conversation c : conversations) {
            if (c.folderId == 0 && !c.pinned) {
                String g = timeGroup(c.lastAt);
                if (!g.equals(currentGroup)) {
                    SidebarRow h = new SidebarRow();
                    h.type = ROW_TIME_HEADER;
                    h.label = g;
                    sidebarRows.add(h);
                    currentGroup = g;
                }
                SidebarRow r = new SidebarRow();
                r.type = ROW_CONV;
                r.conv = c;
                sidebarRows.add(r);
            }
        }
    }

    private String timeGroup(long t) {
        if (t <= 0) t = System.currentTimeMillis();
        java.util.Calendar now = java.util.Calendar.getInstance();
        java.util.Calendar day = java.util.Calendar.getInstance();
        day.setTimeInMillis(t);
        int days = dayOfYear(now) - dayOfYear(day);
        if (now.get(java.util.Calendar.YEAR) != day.get(java.util.Calendar.YEAR)) days = 999;
        if (days <= 0) return "今天";
        if (days == 1) return "昨天";
        if (days <= 7) return "7 天内";
        return "更早";
    }

    private int dayOfYear(java.util.Calendar c) {
        return c.get(java.util.Calendar.DAY_OF_YEAR);
    }

    // ==================== 适配器：对话列表 ====================

    class ConversationAdapter extends RecyclerView.Adapter<ConversationAdapter.VH> {
        class VH extends RecyclerView.ViewHolder {
            final TextView title;
            final TextView count;
            final TextView arrow;
            final CheckBox check;
            VH(@NonNull View v, @NonNull TextView title, TextView count, TextView arrow, CheckBox check) {
                super(v);
                this.title = title;
                this.count = count;
                this.arrow = arrow;
                this.check = check;
            }
        }

        @Override public int getItemViewType(int pos) {
            return sidebarRows.get(pos).type;
        }

        @NonNull @Override public VH onCreateViewHolder(@NonNull ViewGroup p, int type) {
            LinearLayout row = new LinearLayout(MainActivity.this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(8), dp(6), dp(8), dp(6));
            row.setBackgroundResource(R.drawable.conv_row_bg);
            RecyclerView.LayoutParams lp = new RecyclerView.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.leftMargin = dp(10);
            lp.rightMargin = dp(10);
            row.setLayoutParams(lp);
            row.setMinimumHeight(dp(40));

            if (type == ROW_PIN_HEADER || type == ROW_TIME_HEADER) {
                ImageView pin = null;
                if (type == ROW_PIN_HEADER) {
                    pin = new ImageView(MainActivity.this);
                    pin.setImageResource(R.drawable.ic_pin);
                    pin.setColorFilter(ContextCompat.getColor(MainActivity.this, R.color.text_secondary));
                    row.addView(pin, new LinearLayout.LayoutParams(dp(14), dp(14)));
                }
                TextView head = new TextView(MainActivity.this);
                head.setText(type == ROW_PIN_HEADER ? "置顶" : "今天");
                head.setTextColor(ContextCompat.getColor(MainActivity.this, R.color.text_secondary));
                head.setTextSize(12);
                head.setTypeface(null, Typeface.BOLD);
                LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                hlp.leftMargin = dp(8);
                row.addView(head, hlp);
                return new VH(row, head, null, null, null);
            }
            if (type == ROW_FOLDER) {
                ImageView icon = new ImageView(MainActivity.this);
                icon.setImageResource(R.drawable.ic_folder);
                icon.setColorFilter(ContextCompat.getColor(MainActivity.this, R.color.nav_icon_tint));
                row.addView(icon, new LinearLayout.LayoutParams(dp(18), dp(18)));
                TextView name = new TextView(MainActivity.this);
                name.setTextColor(ContextCompat.getColor(MainActivity.this, R.color.text_primary));
                name.setTextSize(14);
                name.setTypeface(null, Typeface.BOLD);
                name.setMaxLines(1);
                name.setEllipsize(android.text.TextUtils.TruncateAt.END);
                LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                nlp.leftMargin = dp(10);
                row.addView(name, nlp);
                TextView c = new TextView(MainActivity.this);
                c.setTextColor(ContextCompat.getColor(MainActivity.this, R.color.text_secondary));
                c.setTextSize(11);
                row.addView(c);
                TextView a = new TextView(MainActivity.this);
                a.setTextColor(ContextCompat.getColor(MainActivity.this, R.color.text_secondary));
                a.setTextSize(14);
                a.setPadding(dp(8), 0, dp(2), 0);
                row.addView(a);
                return new VH(row, name, c, a, null);
            }
            if (type == ROW_NEW_FOLDER) {
                TextView add = new TextView(MainActivity.this);
                add.setText("＋ 新建文件夹");
                add.setTextColor(ContextCompat.getColor(MainActivity.this, R.color.primary));
                add.setTextSize(13);
                add.setGravity(Gravity.CENTER_VERTICAL);
                row.addView(add, new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
                return new VH(row, add, null, null, null);
            }

            CheckBox check = new CheckBox(MainActivity.this);
            check.setButtonDrawable(ContextCompat.getDrawable(MainActivity.this, R.drawable.ic_checkbox_selector));
            check.setClickable(false);
            check.setFocusable(false);
            check.setVisibility(View.GONE);
            check.setPadding(0, 0, dp(6), 0);
            row.addView(check, new LinearLayout.LayoutParams(dp(24), dp(24)));
            TextView title = new TextView(MainActivity.this);
            title.setTextColor(ContextCompat.getColor(MainActivity.this, R.color.text_primary));
            title.setTextSize(14);
            title.setMaxLines(1);
            title.setEllipsize(android.text.TextUtils.TruncateAt.END);
            title.setPadding(dp(2), 0, 0, 0);
            row.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            return new VH(row, title, null, null, check);
        }

        @Override public void onBindViewHolder(@NonNull VH h, int pos) {
            SidebarRow r = sidebarRows.get(pos);
            h.itemView.setSelected(false);
            if (h.check != null) {
                h.check.setVisibility(View.GONE);
                h.check.setChecked(false);
            }
            if (r.type == ROW_PIN_HEADER || r.type == ROW_TIME_HEADER) {
                if (r.type == ROW_TIME_HEADER && h.title != null) h.title.setText(r.label);
                h.itemView.setOnClickListener(null);
                h.itemView.setOnLongClickListener(null);
                return;
            }
            if (r.type == ROW_FOLDER) {
                Models.Folder f = r.folder;
                boolean open = expandedFolders.contains(f.id);
                h.title.setText(f.name == null || f.name.isEmpty() ? "未命名文件夹" : f.name);
                if (h.count != null) h.count.setText(String.valueOf(r.count));
                if (h.arrow != null) h.arrow.setText(open ? "▾" : "▸");
                h.itemView.setOnClickListener(v -> {
                    if (open) expandedFolders.remove(f.id); else expandedFolders.add(f.id);
                    rebuildSidebarRows();
                    notifyDataSetChanged();
                });
                h.itemView.setOnLongClickListener(sidebarSelectionMode ? null : v -> {
                    showFolderMenu(h.itemView, f);
                    return true;
                });
            } else if (r.type == ROW_NEW_FOLDER) {
                h.itemView.setOnClickListener(v -> showCreateFolderDialog());
            } else {
                Models.Conversation c = r.conv;
                h.title.setText(c.title);
                if (sidebarSelectionMode) {
                    h.check.setVisibility(View.VISIBLE);
                    h.check.setChecked(selectedConversations.contains(c.id));
                    h.itemView.setSelected(selectedConversations.contains(c.id));
                    h.itemView.setOnClickListener(v -> toggleConversationSelection(c.id));
                    h.itemView.setOnLongClickListener(v -> {
                        toggleConversationSelection(c.id);
                        return true;
                    });
                } else {
                    h.itemView.setSelected(c.id == currentConvId);
                    h.itemView.setOnClickListener(v -> {
                        closeNav();
                        selectConversation(c.id);
                    });
                    h.itemView.setOnLongClickListener(v -> {
                        showConvMenu(h.itemView, c);
                        return true;
                    });
                }
            }
        }
        @Override public int getItemCount() { return sidebarRows.size(); }
    }

    /** 侧栏“新建文件夹”入口 */
    private void showCreateFolderDialog() { showCreateFolderDialog(null); }

    // ==================== 置顶 / 多选 ====================

    private Models.Conversation findConversation(long id) {
        for (Models.Conversation c : conversations) {
            if (c.id == id) return c;
        }
        return null;
    }

    private void enterSelectionMode(Models.Conversation c) {
        sidebarSelectionMode = true;
        selectedConversations.clear();
        if (c != null) selectedConversations.add(c.id);
        updateSelectionUi();
        rebuildSidebarRows();
        convAdapter.notifyDataSetChanged();
    }

    private void exitSelectionMode() {
        if (!sidebarSelectionMode && selectedConversations.isEmpty()) return;
        sidebarSelectionMode = false;
        selectedConversations.clear();
        updateSelectionUi();
        rebuildSidebarRows();
        if (convAdapter != null) convAdapter.notifyDataSetChanged();
    }

    private void toggleConversationSelection(long id) {
        if (!sidebarSelectionMode) return;
        if (!selectedConversations.remove(id)) selectedConversations.add(id);
        if (selectedConversations.isEmpty()) {
            exitSelectionMode();
            return;
        }
        updateSelectionUi();
        convAdapter.notifyDataSetChanged();
    }

    private void updateSelectionUi() {
        boolean on = sidebarSelectionMode;
        if (tvConversationsTitle != null) {
            tvConversationsTitle.setText(on
                    ? "已选择 " + selectedConversations.size() + " 个对话"
                    : T.get(this, "conversations"));
            tvConversationsTitle.setTextColor(ContextCompat.getColor(this,
                    on ? R.color.text_primary : R.color.text_secondary));
        }
        if (btnExitSelection != null) btnExitSelection.setVisibility(on ? View.VISIBLE : View.GONE);
        if (sidebarSelectionBar != null) sidebarSelectionBar.setVisibility(on ? View.VISIBLE : View.GONE);
        if (sidebarBottomBar != null) sidebarBottomBar.setVisibility(on ? View.GONE : View.VISIBLE);
        if (btnBulkPin != null) {
            boolean allPinned = !selectedConversations.isEmpty();
            for (Long id : selectedConversations) {
                Models.Conversation c = findConversation(id);
                if (c == null || !c.pinned) { allPinned = false; break; }
            }
            btnBulkPin.setText(allPinned ? "取消置顶选中" : "置顶选中");
        }
    }

    private void bulkPinSelected() {
        if (selectedConversations.isEmpty()) return;
        boolean allPinned = true;
        for (Long id : selectedConversations) {
            Models.Conversation c = findConversation(id);
            if (c == null || !c.pinned) { allPinned = false; break; }
        }
        boolean target = !allPinned;
        int n = selectedConversations.size();
        LocalStore.get(this).setConversationsPinned(new ArrayList<>(selectedConversations), target);
        exitSelectionMode();
        loadConversations();
        ToastUtil.show(this, target ? ("已置顶 " + n + " 个对话") : ("已取消置顶 " + n + " 个对话"));
    }

    private void bulkDeleteSelected() {
        if (selectedConversations.isEmpty()) return;
        final List<Long> ids = new ArrayList<>(selectedConversations);
        showConfirmCentered("删除选中对话", "确定删除选中的 " + ids.size() + " 个对话吗？删除后无法恢复。", () -> {
            LocalStore.get(this).deleteConversations(ids);
            for (Long id : ids) liveSnapshots.remove(id);
            exitSelectionMode();
            loadConversations();
            com.shuochen.util.CloudSync.requestSync(this);
            ToastUtil.show(this, "已删除 " + ids.size() + " 个对话");
        });
    }

    private void showCreateFolderDialog(Models.Conversation target) {
        showInputDialog("新建文件夹", "文件夹名称", "", "创建", (name, extra) -> {
            String n = name == null ? "" : name.trim();
            if (n.isEmpty()) n = "未命名文件夹";
            long id = LocalStore.get(this).createFolder(n);
            expandedFolders.add(id);
            loadConversations();
            ToastUtil.show(this, "已创建文件夹：" + n);
            com.shuochen.util.CloudSync.requestSync(this);
            if (target != null) showFolderPicker(target, id);
        });
    }

    private void showFolderMenu(View anchor, Models.Folder f) {
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setBackground(ContextCompat.getDrawable(this, R.drawable.menu_bg));
        content.setPadding(dp(6), dp(6), dp(6), dp(6));
        PopupWindow pw = new PopupWindow(content, ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, true);
        pw.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        pw.setFocusable(true);
        pw.setAnimationStyle(R.style.PopupAnim);
        pw.setElevation(dp(12));
        int primary = ContextCompat.getColor(this, R.color.text_primary);
        int danger = ContextCompat.getColor(this, R.color.err);
        content.addView(makeMenuItem("重命名文件夹", R.drawable.ic_menu_rename, primary, () -> {
            pw.dismiss();
            showInputDialog("重命名文件夹", "文件夹名称", "", T.get(this, "common_save"), (name, extra) -> {
                String n = name == null ? "" : name.trim();
                if (n.isEmpty()) n = "未命名文件夹";
                LocalStore.get(this).renameFolder(f.id, n);
                loadConversations();
                com.shuochen.util.CloudSync.requestSync(this);
            });
        }));
        content.addView(makeMenuItem("删除文件夹", R.drawable.ic_menu_delete, danger, () -> {
            pw.dismiss();
            showConfirmCentered("删除文件夹", "只删除文件夹，里面的对话会回到未分类，不会被删除。", () -> {
                LocalStore.get(this).deleteFolder(f.id);
                expandedFolders.remove(f.id);
                loadConversations();
                com.shuochen.util.CloudSync.requestSync(this);
            });
        }));
        pw.showAsDropDown(anchor, 0, 0);
    }

    /** 长按对话 → 添加到文件夹：列出未分类和所有文件夹，可现场新建 */
    private void showFolderPicker(Models.Conversation c, long initialFolderId) {
        final long[] selected = {initialFolderId};
        final Dialog[] holder = new Dialog[1];

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(2), dp(2), dp(2), dp(2));

        List<TextView> rows = new ArrayList<>();
        List<Long> ids = new ArrayList<>();

        TextView none = new TextView(this);
        none.setText("未分类");
        none.setTextSize(14);
        none.setPadding(dp(14), dp(12), dp(14), dp(12));
        none.setTextColor(ContextCompat.getColor(this, R.color.text_primary));
        box.addView(none);
        rows.add(none);
        ids.add(0L);

        for (Models.Folder f : folders) {
            TextView row = new TextView(this);
            row.setText(f.name + "  (" + LocalStore.get(this).countConversationsInFolder(f.id) + ")");
            row.setTextSize(14);
            row.setPadding(dp(14), dp(12), dp(14), dp(12));
            row.setTextColor(ContextCompat.getColor(this, R.color.text_primary));
            row.setMaxLines(1);
            row.setEllipsize(android.text.TextUtils.TruncateAt.END);
            box.addView(row);
            rows.add(row);
            ids.add(f.id);
        }

        Runnable paint = () -> {
            for (int i = 0; i < rows.size(); i++) {
                boolean on = ids.get(i) == selected[0];
                rows.get(i).setBackgroundResource(on ? R.drawable.input_bg : R.drawable.conv_row_bg);
                rows.get(i).setTextColor(ContextCompat.getColor(this,
                        on ? R.color.primary : R.color.text_primary));
            }
        };
        for (int i = 0; i < rows.size(); i++) {
            final int idx = i;
            rows.get(i).setOnClickListener(v -> {
                selected[0] = ids.get(idx);
                paint.run();
            });
        }
        paint.run();

        TextView create = new TextView(this);
        create.setText("＋ 新建文件夹");
        create.setTextSize(13);
        create.setTextColor(ContextCompat.getColor(this, R.color.primary));
        create.setPadding(dp(14), dp(12), dp(14), dp(12));
        create.setOnClickListener(v -> {
            if (holder[0] != null) holder[0].dismiss();
            showCreateFolderDialog(c);
        });
        box.addView(create);

        ScrollView sv = new ScrollView(this);
        sv.setVerticalScrollBarEnabled(false);
        sv.addView(box);
        int maxH = (int) (getResources().getDisplayMetrics().heightPixels * 0.46f);
        sv.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, maxH));

        holder[0] = com.shuochen.util.AppDialog.form(this, "添加到文件夹",
                "选择文件夹，或新建一个；确定后对话会移入该文件夹。", sv,
                T.get(this, "common_cancel"), T.get(this, "common_save"), false, d -> {
                    LocalStore.get(this).moveConversationToFolder(c.id, selected[0]);
                    if (selected[0] != 0) expandedFolders.add(selected[0]);
                    loadConversations();
                    com.shuochen.util.CloudSync.requestSync(this);
                    ToastUtil.show(this, selected[0] == 0 ? "已移到未分类" : "已添加到文件夹");
                    return true;
                });
    }

    /** 长按对话：重命名 / 删除（在触发点下方弹出） */
    private void showConvMenu(View anchor, Models.Conversation c) {
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setBackground(ContextCompat.getDrawable(this, R.drawable.menu_bg));
        content.setPadding(dp(6), dp(6), dp(6), dp(6));

        PopupWindow pw = new PopupWindow(content, ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, true);
        pw.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        pw.setFocusable(true);
        pw.setAnimationStyle(R.style.PopupAnim);
        pw.setElevation(dp(12));

        int primary = ContextCompat.getColor(this, R.color.text_primary);
        int danger = ContextCompat.getColor(this, R.color.err);

        content.addView(makeMenuItem(c.pinned ? "取消置顶" : "置顶", R.drawable.ic_pin, primary, () -> {
            pw.dismiss();
            LocalStore.get(this).setConversationPinned(c.id, !c.pinned);
            loadConversations();
            com.shuochen.util.CloudSync.requestSync(this);
            ToastUtil.show(this, c.pinned ? "已取消置顶" : "已置顶");
        }));
        content.addView(makeMenuItem("多选", R.drawable.ic_checkbox_on, primary, () -> {
            pw.dismiss();
            enterSelectionMode(c);
        }));
        content.addView(makeMenuItem("添加到文件夹", R.drawable.ic_folder, primary, () -> {
            pw.dismiss();
            showFolderPicker(c, c.folderId);
        }));
        content.addView(makeMenuItem(T.get(this, "conv_rename"), R.drawable.ic_menu_rename, primary, () -> {
            pw.dismiss();
            showInputDialog(T.get(this, "conv_rename_title"), T.get(this, "conv_rename_hint"), "", T.get(this, "common_save"), (title, extra) -> {
                JsonObject b = new JsonObject();
                b.addProperty("title", title.trim());
                LocalStore.get(this).renameConversation(c.id, title.trim());
                loadConversations();
                com.shuochen.util.CloudSync.requestSync(this);
            });
        }));
        content.addView(makeMenuItem(T.get(this, "common_delete"), R.drawable.ic_menu_delete, danger, () -> {
            pw.dismiss();
            showConfirmCentered(T.get(this, "conv_delete_title"), T.fmt(this, "conv_delete_body", c.title), () -> {
                LocalStore.get(this).deleteConversation(c.id);
                loadConversations();
                com.shuochen.util.CloudSync.requestSync(this);
                if (currentConvId == c.id) selectConversation(0);
            });
        }));

        pw.showAsDropDown(anchor, 0, 0);
    }

    // ==================== 适配器：文件列表 ====================

    /** 项目文件图标（服务端 /img 下的名称）：按文件类型选择；文件夹与其它类型均用通用图标 */
    private String fileIconName(String name, boolean dir) {
        if (dir) return "ic_file_folder";
        String n = name == null ? "" : name.toLowerCase();
        if (n.endsWith(".html") || n.endsWith(".htm")) return "ic_file_html";
        if (n.endsWith(".ppt") || n.endsWith(".pptx")) return "ic_file_ppt";
        if (n.endsWith(".txt")) return "ic_file_txt";
        return "ic_file_folder"; // 通用
    }

    // 项目文件树适配器（支持进入文件夹）
    class FilesTreeAdapter extends RecyclerView.Adapter<FilesTreeAdapter.VH> {
        private final List<Models.FileItem> files;
        FilesTreeAdapter(List<Models.FileItem> f) { files = f; }
        class VH extends RecyclerView.ViewHolder { VH(@NonNull View v) { super(v); } }
        @NonNull @Override public VH onCreateViewHolder(@NonNull ViewGroup p, int i) {
            LinearLayout row = new LinearLayout(MainActivity.this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(16), dp(12), dp(16), dp(12));
            row.setBackground(ContextCompat.getDrawable(MainActivity.this, R.drawable.input_bg));
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rlp.setMargins(dp(16), dp(4), dp(16), dp(4));
            row.setLayoutParams(rlp);
            return new VH(row);
        }
        @Override public void onBindViewHolder(@NonNull VH h, int pos) {
            Models.FileItem f = files.get(pos);
            LinearLayout row = (LinearLayout) h.itemView;
            row.removeAllViews();
            ImageView icon = new ImageView(MainActivity.this);
            RemoteAssets.get().into(icon, fileIconName(f.name, f.dir));
            row.addView(icon, new LinearLayout.LayoutParams(dp(22), dp(22)));
            TextView name = new TextView(MainActivity.this);
            name.setText(f.name);
            name.setTextColor(ContextCompat.getColor(MainActivity.this, R.color.text_primary));
            name.setTextSize(14);
            name.setMaxLines(1);
            row.addView(name, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f) {{
                setMargins(dp(12), 0, 0, 0);
            }});
            if (f.dir) {
                TextView chev = new TextView(MainActivity.this);
                chev.setText("›");
                chev.setTextColor(ContextCompat.getColor(MainActivity.this, R.color.text_secondary));
                chev.setTextSize(18);
                row.addView(chev);
                row.setOnClickListener(v -> { filesPath = f.path; refreshFiles(); });
            } else {
                TextView dl = new TextView(MainActivity.this);
                dl.setText(T.get(MainActivity.this, "common_download"));
                dl.setTextColor(ContextCompat.getColor(MainActivity.this, R.color.primary));
                dl.setTextSize(12);
                dl.setPadding(dp(8), dp(4), dp(4), dp(4));
                dl.setOnClickListener(v -> downloadWorkspaceFile(f.path, f.name));
                row.addView(dl);
                TextView sz = new TextView(MainActivity.this);
                sz.setText(fmtSize(f.size));
                sz.setTextColor(ContextCompat.getColor(MainActivity.this, R.color.text_secondary));
                sz.setTextSize(12);
                row.addView(sz);
                row.setOnClickListener(v -> readFile(f, false));
            }
            // 文件出现动画：淡入 + 轻微上移，前几个依次错开；仅条目首次出现时播放（复用/滚回不再动）
            if (!f.path.equals(row.getTag())) {
                row.setTag(f.path);
                Motion.enterItem(row, pos, dp(10));
            }
        }
        @Override public int getItemCount() { return files.size(); }
    }

    private String fmtSize(long b) {
        if (b < 1024) return b + " B";
        if (b < 1024 * 1024) return String.format(Locale.CHINA, "%.1f KB", b / 1024.0);
        return String.format(Locale.CHINA, "%.1f MB", b / 1048576.0);
    }

    private void readFile(Models.FileItem f, boolean drive) {
        try {
            java.io.File file = new java.io.File(workspaceDir(), f.path);
            String content = "";
            if (file.exists() && file.isFile() && file.length() <= 2 * 1048576) {
                byte[] bs = new byte[(int) file.length()];
                try (java.io.FileInputStream in = new java.io.FileInputStream(file)) {
                    in.read(bs);
                }
                content = new String(bs, "UTF-8");
            }
            showFileContent(f.name, f.path, content);
        } catch (Exception e) {
            ToastUtil.show(this, "common_no_content");
        }
    }

    private String u(String s) {
        return android.net.Uri.encode(s);
    }

    /** 本地工作区根目录（公共目录 /storage/emulated/0/deepseek_feiwu_v1/Workspace，需“所有文件访问”权限） */
    private java.io.File workspaceDir() {
        java.io.File d = com.shuochen.util.StoragePaths.workspaceRoot();
        if (!d.exists()) d.mkdirs();
        return d;
    }

    private void deleteRecursive(java.io.File f) {
        if (f == null || !f.exists()) return;
        if (f.isDirectory()) {
            java.io.File[] ks = f.listFiles();
            if (ks != null) for (java.io.File k : ks) deleteRecursive(k);
        }
        f.delete();
    }

    private void showFileContent(String name, String path, String content) {
        LinearLayout panel = panelSkeleton(name);
        ScrollView sv = new ScrollView(this);
        TextView tv = new TextView(this);
        tv.setText(content);
        tv.setTextColor(ContextCompat.getColor(this, R.color.text_primary));
        tv.setTextSize(14);
        tv.setTypeface(Typeface.MONOSPACE);
        tv.setLineSpacing(3, 1.0f);
        tv.setPadding(dp(16), dp(10), dp(16), dp(20));
        sv.addView(tv);
        panel.addView(sv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        // 保存原始文件（下载整个文件）—— 长方形圆角按钮
        ImageButton saveBtn = new ImageButton(this);
        RemoteAssets.get().into(saveBtn, "btn_download");
        saveBtn.setBackground(ContextCompat.getDrawable(this, R.drawable.btn_save_bg));
        saveBtn.setPadding(dp(14), dp(10), dp(14), dp(10));
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(dp(160), dp(44));
        slp.gravity = Gravity.CENTER_HORIZONTAL;
        slp.setMargins(0, 0, 0, dp(16));
        animateClick(saveBtn);
        panel.addView(saveBtn, slp);
        saveBtn.setOnClickListener(v -> downloadWorkspaceFile(path, name));
        showPanel(panel);
    }

    /** 点击缩放动画 */
    private void animateClick(View v) {
        v.setOnTouchListener((view, ev) -> {
            switch (ev.getActionMasked()) {
                case android.view.MotionEvent.ACTION_DOWN:
                    view.animate().scaleX(0.95f).scaleY(0.95f).setDuration(Motion.PRESS_MS)
                            .setInterpolator(Motion.EASE_OUT).start();
                    break;
                case android.view.MotionEvent.ACTION_UP:
                case android.view.MotionEvent.ACTION_CANCEL:
                    view.animate().scaleX(1f).scaleY(1f).setDuration(Motion.PRESS_MS + 60)
                            .setInterpolator(Motion.EASE_OUT).start();
                    break;
            }
            return false;
        });
    }

    /** 上传图片 / 发送按钮：按压缩小，松开回弹（更明显的点击反馈） */
    private void bounceClick(View v) {
        v.setOnTouchListener((view, ev) -> {
            switch (ev.getActionMasked()) {
                case android.view.MotionEvent.ACTION_DOWN:
                    // 立即缩小（瞬时生效，避免快速点击时动画来不及显示）
                    view.setScaleX(0.86f);
                    view.setScaleY(0.86f);
                    break;
                case android.view.MotionEvent.ACTION_UP:
                case android.view.MotionEvent.ACTION_CANCEL:
                    view.animate().scaleX(1f).scaleY(1f)
                            .setInterpolator(new android.view.animation.DecelerateInterpolator())
                            .setDuration(180)
                            .start();
                    break;
            }
            return false;
        });
    }

    /** Material3 填充按钮 */
    @Override public void onBackPressed() {
        if (sidebarSelectionMode) {
            exitSelectionMode();
        } else if (contentPageShowing()) {
            closeContentPage();
        } else if (modelMenuOpen) {
            closeModelMenu(false);
        } else if (rightOverlay.getVisibility() == View.VISIBLE) {
            closePanel();
        } else if (!Layouts.pinNav(this) && drawerLayout.isDrawerOpen(androidx.core.view.GravityCompat.START)) {
            closeNav();
        } else {
            super.onBackPressed();
        }
    }

    // ==================== 断网提示 ====================

    /** 注册网络监听：断网时显示提示覆盖层，恢复后自动隐藏 */
    private void initNetworkMonitor() {
        ConnectivityManager cm = (ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE);
        if (cm == null) return;
        networkCallback = new ConnectivityManager.NetworkCallback() {
            @Override public void onAvailable(Network n) { updateOffline(false); }
            @Override public void onLost(Network n) { updateOffline(!isOnline()); }
            @Override public void onCapabilitiesChanged(Network n, NetworkCapabilities nc) {
                boolean online = nc != null
                        && nc.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                        && nc.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED);
                updateOffline(!online);
            }
        };
        try {
            cm.registerDefaultNetworkCallback(networkCallback);
        } catch (Exception ignored) {}
        updateOffline(!isOnline());
    }

    /** 当前是否已联网（具备已校验的互联网能力） */
    private boolean isOnline() {
        ConnectivityManager cm = (ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE);
        if (cm == null) return false;
        Network n = cm.getActiveNetwork();
        if (n == null) return false;
        NetworkCapabilities nc = cm.getNetworkCapabilities(n);
        return nc != null
                && nc.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                && nc.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED);
    }

    private void updateOffline(final boolean offline) {
        handler.post(() -> {
            boolean prevOffline = networkOffline;
            networkOffline = offline;
            if (offlineOverlay != null) {
                if (offline) {
                    // 纯色遮罩（断网页背景即 @color/bg），不做背景模糊、无黑色笼罩
                    offlineOverlay.setAlpha(0f);
                    offlineOverlay.setVisibility(View.VISIBLE);
                    offlineOverlay.animate().alpha(1f).setDuration(Motion.ITEM_MS)
                            .setInterpolator(Motion.EASE_OUT).start();
                } else {
                    final View o = offlineOverlay;
                    o.animate().alpha(0f).setDuration(Motion.PANEL_MS - 60)
                            .setInterpolator(Motion.EASE_IN)
                            .withEndAction(() -> o.setVisibility(View.GONE)).start();
                }
            }
            // 断网期间未加载成功，恢复联网后重新加载积分/用户/对话
            if (prevOffline && !offline) {
                loadConversations();
            }
        });
    }

    /** 重试按钮：重新检测网络 */
    private void retryNetwork() {
        if (isOnline()) {
            updateOffline(false);
            ToastUtil.show(this, "net_restored");
        } else {
            updateOffline(true);
            ToastUtil.show(this, "net_still_fail");
        }
    }

    @Override protected void onDestroy() {
        try { com.shuochen.util.CommandSessionManager.get(this).removeListener(cmdSessionListener); } catch (Throwable ignored) { }
        try { if (cmdSessionDialog != null && cmdSessionDialog.isShowing()) cmdSessionDialog.dismiss(); } catch (Throwable ignored) { }
        cmdSessionDialog = null;
        try { LocalEngine.unsubscribeAll(globalEventListener); } catch (Throwable ignored) { }
        try { unregisterReceiver(qqbotReceiver); } catch (Throwable ignored) { }
        try { unregisterReceiver(cloudReloadReceiver); } catch (Throwable ignored) { }
        // 清理待执行的 UI Runnable，避免 Activity 销毁后回调更新已失效的视图
        try { handler.removeCallbacksAndMessages(null); } catch (Throwable ignored) { }
        try { inputBarHandler.removeCallbacksAndMessages(null); } catch (Throwable ignored) { }
        try { com.shuochen.util.Speaker.stop(); } catch (Throwable ignored) { }
        closeStream();
        if (networkCallback != null) {
            try {
                ConnectivityManager cm = (ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE);
                if (cm != null) cm.unregisterNetworkCallback(networkCallback);
            } catch (Exception ignored) {}
        }
        super.onDestroy();
    }
}
