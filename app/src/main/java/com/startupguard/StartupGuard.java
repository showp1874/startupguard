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

import java.util.concurrent.atomic.AtomicBoolean;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

/**
 * Installs all hooks. Every hook fails open: an exception never blocks the target app.
 *
 * 借鉴 BOptimizer：install() 用 AtomicBoolean 保证幂等，整体失败时回滚标志位，
 * 允许框架重试；单阶段失败只记日志，不影响其它 hook。
 */
public final class StartupGuard extends TargetBase {

    private static Context appContext;
    private static final AtomicBoolean INSTALLING = new AtomicBoolean(false);
    private static volatile StartupGuard instance;
    // 当前进程所属目标配置，由 XposedInit 按包名注入。进程间 static 天然隔离。
    private static volatile TargetConfig cfg;
    private static volatile boolean blockPush = true;
    private static volatile boolean blockIdle = true;
    private static volatile boolean blockUnused = true;

    private StartupGuard(TargetConfig target) {
        super(target);
    }

    static void install(final XC_LoadPackage.LoadPackageParam lp, TargetConfig target) {
        if (lp == null || lp.classLoader == null || target == null) {
            return;
        }
        if (!INSTALLING.compareAndSet(false, true)) {
            return;
        }
        try {
            StartupGuard guard = new StartupGuard(target);
            instance = guard;
            cfg = target;
            guard.log("installing into " + lp.processName + " api=" + Build.VERSION.SDK_INT
                    + " fallbackTiers=primary/secondary/generic");
            guard.safe("application", () -> guard.hookApplication(lp));
            guard.safe("contextImpl", () -> guard.hookContextImpl(lp));
            guard.safe("providerTiming", () -> guard.hookProviderTiming(lp));
            guard.log("installed into " + lp.processName
                    + " blockPush=" + blockPush + " blockIdle=" + blockIdle
                    + " blockUnused=" + blockUnused);
        } catch (Throwable t) {
            // 失败回滚：不清掉已挂上的 hook（无法安全卸载），但允许后续重试安装剩余部分。
            INSTALLING.set(false);
            instance = null;
            cfg = null;
            GuardLog.e(Rules.TAG + " install failed, flag rolled back: " + t);
        }
    }

    private void safe(String stage, Runnable body) {
        try {
            body.run();
        } catch (Throwable t) {
            logError("stage " + stage + " failed (fail-open): " + t);
        }
    }

    private static StartupGuard current() {
        return instance;
    }

    private static TargetConfig config() {
        return cfg;
    }

    private void hookApplication(XC_LoadPackage.LoadPackageParam lp) {
        XposedHelpers.findAndHookMethod(Application.class, "onCreate",
                new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        try {
                            Context ctx = (Context) param.thisObject;
                            appContext = ctx.getApplicationContext();
                            loadFailCount(appContext);
                            loadSwitches(appContext);
                            if (StartupQueue.get().startProtection(cfg.protectionMs)) {
                                log("protection " + cfg.protectionMs + "ms from "
                                        + lp.processName + " blockPush=" + blockPush
                                        + " blockIdle=" + blockIdle
                                        + " blockUnused=" + blockUnused);
                            }
                        } catch (Throwable t) {
                            noteFailure(t);
                        }
                    }
                });
    }

    private void hookContextImpl(XC_LoadPackage.LoadPackageParam lp) {
        final Class<?> impl = XposedHelpers.findClass("android.app.ContextImpl", lp.classLoader);

        XposedHelpers.findAndHookMethod(impl, "startService", Intent.class,
                new StartHook(StartupQueue.START_SERVICE));
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            XposedHelpers.findAndHookMethod(impl, "startForegroundService", Intent.class,
                    new StartHook(StartupQueue.START_FOREGROUND_SERVICE));
        }
        XposedHelpers.findAndHookMethod(impl, "sendBroadcast", Intent.class,
                new StartHook(StartupQueue.SEND_BROADCAST));

        // 长链服务可能被 bind 而非 start 拉起；bind 无法无损重放，只对命中推送/后台清单的做 BLOCK。
        try {
            XposedHelpers.findAndHookMethod(impl, "bindService", Intent.class,
                    ServiceConnection.class, int.class, new BindHook());
        } catch (Throwable t) {
            logError("bindService hook failed: " + t);
        }

        try {
            XposedHelpers.findAndHookMethod(impl, "startServiceAsUser", Intent.class,
                    UserHandle.class, new StartHook(StartupQueue.START_SERVICE));
        } catch (Throwable ignored) {
            // 部分 ROM 隐藏该重载；缺失不影响 startService 主路径。
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            try {
                XposedHelpers.findAndHookMethod(impl, "startForegroundServiceAsUser", Intent.class,
                        UserHandle.class, new StartHook(StartupQueue.START_FOREGROUND_SERVICE));
            } catch (Throwable ignored) {
                // 同上，fail-open。
            }
        }
    }

    private static final class BindHook extends XC_MethodHook {
        @Override
        protected void beforeHookedMethod(MethodHookParam param) {
            try {
                Intent intent = (Intent) param.args[0];
                Rules.Verdict verdict = Rules.decide(intent, config(),
                        blockPush, blockIdle, blockUnused);
                if (verdict.decision == Rules.Decision.BLOCK
                        && !StartupQueue.get().isDisabled()) {
                    StartupQueue.get().countBlocked(intent, verdict.tier);
                    param.setResult(false);
                    return;
                }
                // DEFER 的 bind 缺少连接与 flags，无法可靠重放，一律放行（fail-open）。
            } catch (Throwable t) {
                guardFailure(t);
            }
        }
    }

    private static final class StartHook extends XC_MethodHook {
        private final int action;

        StartHook(int action) {
            this.action = action;
        }

        @Override
        protected void beforeHookedMethod(MethodHookParam param) {
            try {
                Intent intent = (Intent) param.args[0];
                Rules.Verdict verdict = Rules.decide(intent, config(),
                        blockPush, blockIdle, blockUnused);
                StartupGuard guard = current();
                if (guard == null) {
                    return;
                }
                if (verdict.decision == Rules.Decision.BLOCK) {
                    if (!StartupQueue.get().isDisabled()) {
                        StartupQueue.get().countBlocked(intent, verdict.tier);
                        guard.noop(param);
                    }
                    return;
                }
                if (verdict.decision == Rules.Decision.DEFER
                        && StartupQueue.get().enqueue(param.thisObject, intent, action,
                        verdict.tier)) {
                    guard.noop(param);
                }
            } catch (Throwable t) {
                guardFailure(t);
            }
        }
    }

    /**只测量，不拦截。Provider 在 Application.onCreate 之前执行，不能随便延迟。*/
    private void hookProviderTiming(XC_LoadPackage.LoadPackageParam lp) {
        try {
            XposedHelpers.findAndHookMethod(ContentProvider.class, "attachInfo",
                    Context.class, ProviderInfo.class, new XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) {
                            param.setObjectExtra("sg_start", System.nanoTime());
                        }

                        @Override
                        protected void afterHookedMethod(MethodHookParam param) {
                            Object start = param.getObjectExtra("sg_start");
                            if (!(start instanceof Long)) {
                                return;
                            }
                            long ms = (System.nanoTime() - (Long) start) / 1_000_000L;
                            ProviderInfo info = (ProviderInfo) param.args[1];
                            String name = info == null ? "?" : info.name;
                            if (ms >= 5) {
                                log("provider " + name + " attachInfo=" + ms + "ms");
                            }
                        }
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
