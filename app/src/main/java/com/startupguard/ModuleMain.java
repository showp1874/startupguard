package com.startupguard;

import android.content.ComponentName;
import android.content.Intent;

import java.lang.reflect.Executable;
import java.lang.reflect.Method;

import io.github.libxposed.api.XposedInterface;
import io.github.libxposed.api.XposedModule;

/**
 * libxposed API 102 入口：替代 legacy IXposedHookLoadPackage。
 * 生命周期：onModuleLoaded -> onPackageReady（按包名分流并挂 hook）。
 *
 * 不覆写 onPackageLoaded：官方接口把它标为 @RequiresApi(29)，而本模块 minSdk=26；
 * PackageReadyParam 继承 PackageLoadedParam，getPackageName() 无 API 门槛，
 * 且官方保证每个加载的包只回调一次，分流与挂 hook 可以安全合并。
 * API_102 下不再调用任何 de.robv.android.xposed legacy API。
 */
public final class ModuleMain extends XposedModule {

    // 进程名只在 onModuleLoaded 的 ModuleLoadedParam 里提供；PackageReadyParam 没有这个字段。
    private String processName = "?";

    @Override
    public void onModuleLoaded(ModuleLoadedParam param) {
        processName = param.getProcessName();
        // XposedModule 本身实现了 XposedInterface，把它交给 StartupGuard 挂 hook。
        StartupGuard.setModule(this);
        // 统一日志走 libxposed 框架，未注入时 GuardLog 降级到 android.util.Log。
        GuardLog.setSink((priority, tag, msg) -> log(priority, tag, msg));
        log(android.util.Log.INFO, Rules.TAG,
                "libxposed module loaded, process=" + processName
                        + " api=" + getApiVersion()
                        + " framework=" + getFrameworkName() + " " + getFrameworkVersion());
        // [最小注入验证] 只读探测：framework 是否声明支持 system_server，本进程是否 system_server。
        // 不含任何 hook/拦截；仅用于决定能否进入 system_server 拦截代码编写阶段。
        long props = getFrameworkProperties();
        log(android.util.Log.INFO, Rules.TAG,
                "PROBE moduleLoaded isSystemServer=" + param.isSystemServer()
                        + " process=" + processName
                        + " props=0x" + Long.toHexString(props)
                        + " CAP_SYSTEM=" + ((props & XposedInterface.PROP_CAP_SYSTEM) != 0));
    }

    /**
     * system_server 启动回调：hook AMS.broadcastIntentLocked，阻断外部/system
     * 投递给受管 App 静态 Receiver 的非必要推送/拉活广播。只做 BLOCK，不做 DEFER。
     * 全程 fail-open：任何反射/转型失败都放行，绝不影响 system_server。
     */
    @Override
    public void onSystemServerStarting(SystemServerStartingParam param) {
        log(android.util.Log.INFO, Rules.TAG,
                "onSystemServerStarting FIRED, installing broadcast BLOCK hook");
        try {
            ClassLoader cl = param.getClassLoader();
            // 参考社区实践（fcmfix/BroadcastFix）：hook 实际执行体 broadcastIntentLocked，
            // 它汇聚所有广播，比 public wrapper 更可靠。Android 15+ 逻辑迁到 BroadcastController，
            // 这里先按 AMS 定位；找不到则 fail-open（后续版本可加 BroadcastController 候选）。
            Method target = null;
            int intentIndex = -1;
            String error = null;
            try {
                Class<?> ams = Class.forName("com.android.server.am.ActivityManagerService", false, cl);
                target = findBroadcastMethod(ams);
                if (target == null) {
                    error = "AMS broadcast method not found";
                } else {
                    intentIndex = intentArgIndex(target);
                    if (intentIndex < 0) {
                        error = "AMS broadcast Intent arg not found method=" + target.getName();
                    }
                }
            } catch (Throwable t) {
                error = "resolve AMS failed: " + t;
            }

            boolean installed = false;
            if (error == null) {
                final int idx = intentIndex;
                try {
                    hook((Executable) target).intercept(chain -> {
                        try {
                            Object arg = chain.getArg(idx);
                            if (!(arg instanceof Intent)) {
                                return chain.proceed();
                            }
                            Intent intent = (Intent) arg;
                            String action = intent.getAction();
                            ComponentName cn = intent.getComponent();
                            String cls = cn == null ? null : cn.getClassName();
                            String pkg = cn == null ? null : cn.getPackageName();
                            if (SystemServerGuard.shouldBlock(action, cls, pkg)) {
                                HookAudit.blockSystem(intent, action,
                                        pkg == null ? "?" : pkg, cls == null ? "action" : cls);
                                // 不调用 proceed() => 原广播投递被阻断；broadcastIntent 返回 0。
                                return 0;
                            }
                            return chain.proceed();
                        } catch (Throwable t) {
                            // 拦截体内任何异常都 fail-open，绝不把异常抛回 system_server。
                            try {
                                log(android.util.Log.WARN, Rules.TAG,
                                        "SYS hook error, fail-open: " + t);
                            } catch (Throwable ignored) {
                            }
                            return chain.proceed();
                        }
                    });
                    installed = true;
                } catch (Throwable t) {
                    error = "install intercept failed: " + t;
                }
            }

            long props = getFrameworkProperties();
            HookAudit.readySystem(true, props,
                    (props & XposedInterface.PROP_CAP_SYSTEM) != 0,
                    target == null ? "none" : target.getName(),
                    target == null ? 0 : target.getParameterCount(),
                    intentIndex, installed, error);
            if (!installed) {
                log(android.util.Log.WARN, Rules.TAG,
                        "system_server hook skipped (fail-open) reason=" + error);
            }
        } catch (Throwable t) {
            HookAudit.readySystem(true, getFrameworkProperties(), false, "none", 0, -1, false,
                    "onSystemServerStarting failed: " + t);
            log(android.util.Log.WARN, Rules.TAG,
                    "onSystemServerStarting hook install failed (fail-open): " + t);
        }
    }

    /**
     * 优先 broadcastIntentLocked（实际执行体，取参数最多的重载），
     * 否则退回 broadcastIntentWithFeature / broadcastIntent。
     * broadcastIntentLocked 是 package-private final，不能用 public 过滤。
     */
    private static Method findBroadcastMethod(Class<?> ams) {
        Method locked = null;
        Method withFeature = null;
        Method plain = null;
        for (Method m : ams.getDeclaredMethods()) {
            String name = m.getName();
            if ("broadcastIntentLocked".equals(name)) {
                if (locked == null || m.getParameterCount() > locked.getParameterCount()) {
                    locked = m;
                }
            } else if ("broadcastIntentWithFeature".equals(name)) {
                withFeature = m;
            } else if ("broadcastIntent".equals(name)) {
                plain = m;
            }
        }
        if (locked != null) {
            return locked;
        }
        return withFeature != null ? withFeature : plain;
    }

    /**按参数类型定位 Intent 的索引，避免硬编码位置导致跨版本错位。*/
    private static int intentArgIndex(Method m) {
        Class<?>[] types = m.getParameterTypes();
        for (int i = 0; i < types.length; i++) {
            if (Intent.class.isAssignableFrom(types[i])) {
                return i;
            }
        }
        return -1;
    }

    @Override
    public void onPackageReady(PackageReadyParam param) {
        String pkg = param.getPackageName();
        if (pkg == null) {
            return;
        }
        if (!Targets.selfCheck()) {
            GuardLog.e(Rules.TAG + " registry self-check failed, skip all targets");
            return;
        }
        TargetConfig cfg = Targets.forPackage(pkg);
        if (cfg == null) {
            return;
        }
        GuardLog.i(Rules.TAG + " target [" + cfg.label + "/" + cfg.shortName
                + "] detected: " + pkg);
        // classLoader 此时已由 AppComponentFactory 实例化，是真正可 hook 的类加载器。
        StartupGuard.install(param.getClassLoader(), processName, cfg);
    }
}
