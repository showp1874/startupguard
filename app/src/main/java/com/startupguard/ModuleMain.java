package com.startupguard;

import io.github.libxposed.api.XposedModule;

/**
 * libxposed API 102 入口：替代 legacy IXposedHookLoadPackage。
 * 生命周期：onModuleLoaded -> onPackageLoaded（按包名分流）-> onPackageReady（拿 classLoader 挂 hook）。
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
    }

    @Override
    public void onPackageLoaded(PackageLoadedParam param) {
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
        // 记住当前包命中的配置；真正的 hook 挂载在 onPackageReady 里，
        // 那里的 classLoader 才是可 hook 的类加载器（可能有 AppComponentFactory）。
        StartupGuard.remember(pkg, cfg);
    }

    @Override
    public void onPackageReady(PackageReadyParam param) {
        String pkg = param.getPackageName();
        if (pkg == null) {
            return;
        }
        TargetConfig cfg = StartupGuard.takeRemembered(pkg);
        if (cfg == null) {
            return;
        }
        StartupGuard.install(param.getClassLoader(), processName, cfg);
    }
}
