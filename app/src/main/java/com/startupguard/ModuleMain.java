package com.startupguard;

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
