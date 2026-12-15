package com.startupguard;

import android.app.Application;
import android.content.ContentProvider;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.SharedPreferences;
import android.content.pm.ProviderInfo;
import android.os.Build;
import android.os.UserHandle;

import java.lang.reflect.Method;
import java.util.concurrent.atomic.AtomicBoolean;

import io.github.libxposed.api.XposedInterface;

/**
 * Installs all hooks via libxposed API 102. Every hook fails open: an exception never blocks the target app.
 *
 * 借鉴 BOptimizer：install() 用 AtomicBoolean 保证幂等，整体失败时回滚标志位，
 * 允许框架重试；单阶段失败只记日志，不影响其它 hook。
 *
 * 与旧版 XposedBridge 的等价性：
 *  - 旧 beforeHookedMethod + param.setResult(null) -> 新 intercept 直接 return 且不 proceed()；
 *  - 旧 afterHookedMethod -> 新 intercept 先 chain.proceed() 再执行副作用，返回原结果；
 *  - DEFER 补发靠 return null 不 proceed，语义与 setResult(null) 一致。
 */
public final class StartupGuard extends TargetBase {

    private static Context appContext;
    private static final AtomicBoolean INSTALLING = new AtomicBoolean(false);
    private static volatile StartupGuard instance;
    // 当前进程所属目标配置，由入口按包名注入。进程间 static 天然隔离。
    private static volatile TargetConfig cfg;
    private static volatile boolean blockPush = true;
    private static volatile boolean blockIdle = true;
    private static volatile boolean blockUnused = true;
    private static volatile String processName = "?";

    private final XposedInterface xposed;

    private StartupGuard(XposedInterface xposed, TargetConfig target) {
        super(target);
        this.xposed = xposed;
    }

    static void install(ClassLoader classLoader, String proc, TargetConfig target) {
        if (classLoader == null || target == null) {
            return;
        }
        processName = proc;
        // XposedModule 通过 attachFramework 注入框架接口；module 自身即 XposedInterface。
        XposedInterface xposed = currentModule;
        if (xposed == null) {
            GuardLog.e(Rules.TAG + " install skipped: framework interface not attached");
            return;
        }
        if (!INSTALLING.compareAndSet(false, true)) {
            return;
        }
        try {
            StartupGuard guard = new StartupGuard(xposed, target);
            instance = guard;
            cfg = target;
            guard.log("installing into " + proc + " api=" + Build.VERSION.SDK_INT
                    + " fallbackTiers=primary/secondary/generic");
            boolean app = guard.safe("application", () -> guard.hookApplication(classLoader));
            boolean ctx = guard.safe("contextImpl", () -> guard.hookContextImpl(classLoader));
            boolean prov = guard.safe("providerTiming", () -> guard.hookProviderTiming(classLoader));
            guard.log("installed into " + proc
                    + " blockPush=" + blockPush + " blockIdle=" + blockIdle
                    + " blockUnused=" + blockUnused);
            HookAudit.readyApp(target,
                    proc + " api=" + Build.VERSION.SDK_INT,
                    "application:" + app + ",contextImpl:" + ctx + ",providerTiming:" + prov,
                    blockPush, blockIdle, blockUnused);
        } catch (Throwable t) {
            // 失败回滚：不清掉已挂上的 hook（无法安全卸载），但允许后续重试安装剩余部分。
            INSTALLING.set(false);
            instance = null;
            cfg = null;
            GuardLog.e(Rules.TAG + " install failed, flag rolled back: " + t);
        }
    }

    // 由 ModuleMain 在 onModuleLoaded 里设置（此时框架已 attach）。
    private static volatile XposedInterface currentModule;

    static void setModule(XposedInterface module) {
        currentModule = module;
    }

    /**返回该阶段是否成功，供 HOOK_READY 摘要汇总；异常仍 fail-open。*/
    private boolean safe(String stage, Runnable body) {
        try {
            body.run();
            return true;
        } catch (Throwable t) {
            logError("stage " + stage + " failed (fail-open): " + t);
            return false;
        }
    }

    private static StartupGuard current() {
        return instance;
    }

    private static TargetConfig config() {
        return cfg;
    }

    /**反射找方法；找不到返回 null，由调用方 fail-open。*/
    private static Method method(Class<?> clazz, String name, Class<?>... params) {
        try {
            return clazz.getDeclaredMethod(name, params);
        } catch (Throwable t) {
            return null;
        }
    }

    private void hookApplication(ClassLoader cl) {
        Method onCreate = method(Application.class, "onCreate");
        if (onCreate == null) {
            logError("Application.onCreate not found (fail-open)");
            return;
        }
        xposed.hook(onCreate).intercept(chain -> {
            Object result = chain.proceed(); // afterHookedMethod 等价：先调原方法
            try {
                Context ctx = (Context) chain.getThisObject();
                appContext = ctx == null ? null : ctx.getApplicationContext();
                loadFailCount(appContext);
                loadSwitches(appContext);
                if (StartupQueue.get().startProtection(cfg.protectionMs)) {
                    log("protection " + cfg.protectionMs + "ms from "
                            + processName + " blockPush=" + blockPush
                            + " blockIdle=" + blockIdle + " blockUnused=" + blockUnused);
                }
            } catch (Throwable t) {
                noteFailure(t);
            }
            return result;
        });
    }

    private void hookContextImpl(ClassLoader cl) {
        Class<?> impl;
        try {
            impl = Class.forName("android.app.ContextImpl", false, cl);
        } catch (Throwable t) {
            logError("ContextImpl not found (fail-open): " + t);
            return;
        }

        hookStart(impl, "startService", new Class<?>[]{Intent.class}, StartupQueue.START_SERVICE);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            hookStart(impl, "startForegroundService", new Class<?>[]{Intent.class},
                    StartupQueue.START_FOREGROUND_SERVICE);
        }
        hookStart(impl, "sendBroadcast", new Class<?>[]{Intent.class}, StartupQueue.SEND_BROADCAST);

        // 长链服务可能被 bind 而非 start 拉起；bind 无法无损重放，只对命中推送/后台清单的做 BLOCK。
        Method bind = method(impl, "bindService", Intent.class, ServiceConnection.class, int.class);
        if (bind != null) {
            xposed.hook(bind).intercept(chain -> {
                try {
                    Intent intent = (Intent) chain.getArg(0);
                    Rules.Verdict verdict = Rules.decide(intent, config(),
                            blockPush, blockIdle, blockUnused);
                    if (verdict.decision == Rules.Decision.BLOCK
                            && !StartupQueue.get().isDisabled()) {
                        StartupQueue.get().countBlocked(intent, verdict.tier,
                                chain.getThisObject() instanceof Context
                                        ? (Context) chain.getThisObject() : null,
                                tag());
                        return false; // 旧 param.setResult(false) 等价
                    }
                    // DEFER 的 bind 缺少连接与 flags，无法可靠重放，一律放行（fail-open）。
                } catch (Throwable t) {
                    guardFailure(t);
                }
                return chain.proceed();
            });
        } else {
            logError("bindService not found (fail-open)");
        }

        // 部分 ROM 隐藏这些重载；缺失不影响主路径。
        Method sus = method(impl, "startServiceAsUser", Intent.class, UserHandle.class);
        if (sus != null) {
            installStartInterceptor(xposed.hook(sus), StartupQueue.START_SERVICE);
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Method sfSus = method(impl, "startForegroundServiceAsUser", Intent.class, UserHandle.class);
            if (sfSus != null) {
                installStartInterceptor(xposed.hook(sfSus), StartupQueue.START_FOREGROUND_SERVICE);
            }
        }
    }

    /**挂一个 StartHook：BLOCK/DEFER 都 return null 不 proceed（旧 setResult(null) 等价）。*/
    private void hookStart(Class<?> impl, String name, Class<?>[] params, int action) {
        Method m = method(impl, name, params);
        if (m == null) {
            logError(name + " not found (fail-open)");
            return;
        }
        installStartInterceptor(xposed.hook(m), action);
    }

    /**Extension: 用真正的 intercept 链包住 start 类方法。*/
    private static void installStartInterceptor(XposedInterface.HookBuilder builder, int action) {
        builder.intercept(chain -> {
            try {
                Intent intent = (Intent) chain.getArg(0);
                Rules.Verdict verdict = Rules.decide(intent, config(),
                        blockPush, blockIdle, blockUnused);
                StartupGuard guard = current();
                if (guard == null) {
                    return chain.proceed();
                }
                if (verdict.decision == Rules.Decision.BLOCK) {
                    if (!StartupQueue.get().isDisabled()) {
                        StartupQueue.get().countBlocked(intent, verdict.tier,
                                chain.getThisObject() instanceof Context
                                        ? (Context) chain.getThisObject() : null,
                                guard.tag());
                        return null; // 不调 proceed == 旧 setResult(null)
                    }
                    return chain.proceed();
                }
                if (verdict.decision == Rules.Decision.DEFER
                        && StartupQueue.get().enqueue(chain.getThisObject(), intent, action,
                        verdict.tier)) {
                    return null;
                }
            } catch (Throwable t) {
                guardFailure(t);
            }
            return chain.proceed();
        });
    }

    /**只测量，不拦截。Provider 在 Application.onCreate 之前执行，不能随便延迟。*/
    private void hookProviderTiming(ClassLoader cl) {
        try {
            Method attach = method(ContentProvider.class, "attachInfo",
                    Context.class, ProviderInfo.class);
            if (attach == null) {
                logError("ContentProvider.attachInfo not found (fail-open)");
                return;
            }
            xposed.hook(attach).intercept(chain -> {
                long start = System.nanoTime();
                Object result;
                try {
                    result = chain.proceed();
                } finally {
                    long ms = (System.nanoTime() - start) / 1_000_000L;
                    try {
                        ProviderInfo info = (ProviderInfo) chain.getArg(1);
                        String name = info == null ? "?" : info.name;
                        if (ms >= 5) {
                            log("provider " + name + " attachInfo=" + ms + "ms");
                        }
                    } catch (Throwable ignored) {
                        // 计时日志失败绝不影响原方法
                    }
                }
                return result;
            });
        } catch (Throwable t) {
            logError("provider timing hook failed: " + t);
        }
    }

    private void loadFailCount(Context ctx) {
        if (ctx == null) {
            return;
        }
        try {
            SharedPreferences sp = ctx.getSharedPreferences(cfg.prefsName, Context.MODE_PRIVATE);
            int fails = sp.getInt(Rules.KEY_FAILS, 0);
            if (fails >= Rules.MAX_FAILS) {
                StartupQueue.get().setDisabled(true);
                log("fail count " + fails + " >= " + Rules.MAX_FAILS
                        + ", hook disabled this run");
            }
            // 正常启动一次衰减一次，避免一次误判永久关闭
            sp.edit().putInt(Rules.KEY_FAILS, Math.max(0, fails - 1)).apply();
        } catch (Throwable t) {
            noteFailure(t);
        }
    }

    /**开关默认值来自各目标的 TargetConfig，按包名隔离存储，可写 SharedPreferences 覆盖。*/
    private void loadSwitches(Context ctx) {
        if (ctx == null || cfg == null) {
            return;
        }
        try {
            SharedPreferences sp = ctx.getSharedPreferences(cfg.prefsName, Context.MODE_PRIVATE);
            blockPush = sp.getBoolean(Rules.KEY_BLOCK_PUSH, cfg.defaultBlockPush);
            blockIdle = sp.getBoolean(Rules.KEY_BLOCK_IDLE, cfg.defaultBlockIdle);
            blockUnused = sp.getBoolean(Rules.KEY_BLOCK_UNUSED, cfg.defaultBlockUnused);
        } catch (Throwable t) {
            noteFailure(t);
        }
    }

    private static void guardFailure(Throwable t) {
        StartupGuard guard = current();
        if (guard != null) {
            guard.noteFailure(t);
        } else {
            GuardLog.e(Rules.TAG + " hook exception before install: " + t);
        }
    }

    private void noteFailure(Throwable t) {
        GuardLog.e(tag() + " hook exception (fail-open): " + t);
        Context ctx = appContext;
        if (ctx == null) {
            return;
        }
        try {
            String prefs = cfg != null ? cfg.prefsName : "startupguard_prefs_default";
            SharedPreferences sp = ctx.getSharedPreferences(prefs, Context.MODE_PRIVATE);
            int fails = sp.getInt(Rules.KEY_FAILS, 0) + 1;
            sp.edit().putInt(Rules.KEY_FAILS, fails).apply();
            if (fails >= Rules.MAX_FAILS) {
                StartupQueue.get().setDisabled(true);
                GuardLog.e(tag() + " fail count " + fails
                        + ", defer disabled to protect target");
            }
        } catch (Throwable ignored) {
            GuardLog.e(tag() + " cannot persist fail count: " + ignored);
        }
    }
}
