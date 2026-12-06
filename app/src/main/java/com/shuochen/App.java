package com.shuochen;

import android.app.Application;

import com.shuochen.util.BuiltinSkills;
import com.shuochen.util.PlazaStore;
import com.shuochen.util.T;
import com.shuochen.util.ThemeUtil;

public class App extends Application {
    /** 未捕获异常：写日志 + 自动复制剪贴板，下次启动弹窗可再次复制/反馈。 */
    private void logUncaughtExceptions() {
        final Thread.UncaughtExceptionHandler prev = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((t, e) -> {
            com.shuochen.util.CrashLog.handle(getApplicationContext(), t, e);
            if (prev != null) prev.uncaughtException(t, e);
        });
    }

    @Override
    public void onCreate() {
        super.onCreate();
        // 崩溃日志处理必须最先注册：让任何早期初始化异常都能落盘（公共目录 + prefs 弹窗）
        logUncaughtExceptions();
        try {
            com.shuochen.util.AppLog.i("App", "onCreate version=" + getPackageManager()
                    .getPackageInfo(getPackageName(), 0).versionName
                    + " sdk=" + android.os.Build.VERSION.SDK_INT
                    + " abi=" + (android.os.Build.SUPPORTED_ABIS.length > 0 ? android.os.Build.SUPPORTED_ABIS[0] : "?")
                    + " device=" + android.os.Build.MANUFACTURER + " " + android.os.Build.MODEL);
        } catch (Throwable ignored) { }
        registerActivityLifecycleCallbacks(new ActivityLifecycleCallbacks() {
            @Override public void onActivityCreated(android.app.Activity a, android.os.Bundle b) {
                com.shuochen.util.AppLog.i("UI", "create " + a.getClass().getSimpleName());
            }
            @Override public void onActivityStarted(android.app.Activity a) { }
            @Override public void onActivityResumed(android.app.Activity a) {
                com.shuochen.util.AppLog.i("UI", "resume " + a.getClass().getSimpleName());
            }
            @Override public void onActivityPaused(android.app.Activity a) { }
            @Override public void onActivityStopped(android.app.Activity a) { }
            @Override public void onActivitySaveInstanceState(android.app.Activity a, android.os.Bundle b) { }
            @Override public void onActivityDestroyed(android.app.Activity a) {
                com.shuochen.util.AppLog.i("UI", "destroy " + a.getClass().getSimpleName());
            }
        });
        try {
            T.load(this);
        } catch (Throwable ignored) { }
        // 冷启动清理：进程被杀后 DB 里残留的 running 消息，其后台任务已随进程一起消亡，
        // 绝不能恢复成"生成中"占位（永久卡住）或让发送键处于矛盾的可点态。
        // Application.onCreate 只在进程真正启动时执行一次；此时 LocalEngine 内存任务表必为空，
        // 所以任何 running 都是上次进程遗留 —— 统一标记为 interrupted，由 UI 显示"生成被中断"。
        try {
            com.shuochen.local.LocalStore.get(this).markRunningAsInterrupted();
        } catch (Throwable ignored) { }
        // 宠物插件：默认安装并默认启用（只播种一次，用户之后手动关闭不会被重新打开）
        try {
            android.content.SharedPreferences petPrefs = getSharedPreferences("deepseek_pet", MODE_PRIVATE);
            if (!petPrefs.getBoolean("seeded_v3", false)) {
                for (PlazaStore.Item it : BuiltinSkills.list(this)) {
                    if ("deepseek-pet".equals(it.id)) {
                        if (!PlazaStore.isSkillEnabled(this, it.id)) PlazaStore.toggleSkill(this, it);
                        break;
                    }
                }
                petPrefs.edit().putBoolean("seeded_v3", true).apply();
                com.shuochen.util.AppLog.i("Pet", "seeded default plugin");
            }
        } catch (Throwable t) {
            com.shuochen.util.AppLog.e("Pet", "seed failed", t);
        }
        // 主题模式：跟随系统 / 浅色 / 深色（设置页「主题」入口可切换）
        try {
            // 先恢复语言，再应用主题；两者都会触发资源切换
            com.shuochen.util.LocaleUtil.apply(this);
            ThemeUtil.apply(this);
            com.shuochen.util.AppLog.i("Theme", "locale=" + com.shuochen.util.LocaleUtil.get(this)
                    + " dark=" + ThemeUtil.isDarkMode(this));
        } catch (Throwable ignored) { }
        // QQ 机器人：已启用且参数完整时恢复后台长连接（默认关闭，不影响其他流程）
        try {
            if (com.shuochen.util.QqBotStore.isEnabled(this)
                    && com.shuochen.util.QqBotStore.isConfigured(this)) {
                com.shuochen.service.QqBotService.start(this);
            }
        } catch (Throwable ignored) { }
        // 终端：首次使用时后台静默安装内置 rootfs（无界面、无提示、无进度），
        // 解压在独立线程进行，不阻塞启动；已安装或正在安装会自动跳过。
        try {
            com.shuochen.util.TerminalManager.installInBackground(this);
        } catch (Throwable ignored) { }
        // 本地 GGUF 模型：已启用则在后台自动加载，打开应用即可直接对话
        try {
            com.shuochen.local.LocalGguf.autoLoad(this);
        } catch (Throwable ignored) { }
    }
}
