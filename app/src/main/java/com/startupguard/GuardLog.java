package com.startupguard;

import android.util.Log;

/**
 * 统一日志出口。借鉴 BOptimizer HookLogger：编译期开关，release 直接 return，
 * 避免 BLOCK 日志在目标 App 每次冷启动时刷屏。
 *
 * libxposed 改造：不再调用 legacy XposedBridge.log，改为框架注入的 XposedInterface.log；
 * 未注入（入口尚未加载）时降级到 android.util.Log，绝不丢日志。
 *
 * 关键错误（安装失败/异常回滚）走 error()，任何构建都保留，便于 fail-open 追溯。
 */
public final class GuardLog {

    private static volatile LogSink sink;

    /**由入口在 onModuleLoaded 注入；libxposed 的 XposedInterface 本身能写 Xposed 日志。*/
    public interface LogSink {
        void log(int priority, String tag, String msg);
    }

    private GuardLog() {
    }

    static void setSink(LogSink s) {
        sink = s;
    }

    private static void emit(int priority, String msg) {
        LogSink s = sink;
        if (s != null) {
            s.log(priority, Rules.TAG, msg);
        } else {
            Log.println(priority, Rules.TAG, msg);
        }
    }

    /**详细日志：仅 debug 构建输出。*/
    public static void i(String msg) {
        if (BuildConfig.LOG_ENABLED) {
            emit(Log.INFO, msg);
        }
    }

    /**关键摘要：release 也保留，每进程一条，用于只读日志确认 hook 是否装上。*/
    public static void summary(String msg) {
        emit(Log.INFO, msg);
    }

    /**关键错误：release 也保留，用于确认 hook 是否静默失效。*/
    public static void e(String msg) {
        emit(Log.ERROR, msg);
    }
}
