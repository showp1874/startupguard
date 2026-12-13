package com.startupguard;

import de.robv.android.xposed.XposedBridge;

/**
 * 统一日志出口。借鉴 BOptimizer HookLogger：编译期开关，release 直接 return，
 * 避免 BLOCK 日志在目标 App 每次冷启动时刷屏。
 *
 * 关键错误（安装失败/异常回滚）走 error()，任何构建都保留，便于 fail-open 追溯。
 */
public final class GuardLog {

    private GuardLog() {
    }

    /**详细日志：仅 debug 构建输出。*/
    public static void i(String msg) {
        if (BuildConfig.LOG_ENABLED) {
            XposedBridge.log(msg);
        }
    }

    /**关键错误：release 也保留，用于确认 hook 是否静默失效。*/
    public static void e(String msg) {
        XposedBridge.log(msg);
    }
}
