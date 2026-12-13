package com.startupguard;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

public class XposedInit implements IXposedHookLoadPackage {

    @Override
    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam lpparam) throws Throwable {
        if (lpparam == null || lpparam.packageName == null) {
            return;
        }
        if (!Targets.selfCheck()) {
            GuardLog.e(Rules.TAG + " registry self-check failed, skip all targets");
            return;
        }
        // 多目标：按包名查注册表，命中才注入；未命中一律放行。
        TargetConfig cfg = Targets.forPackage(lpparam.packageName);
        if (cfg == null) {
            return;
        }
        GuardLog.i(Rules.TAG + " target [" + cfg.label + "/" + cfg.shortName
                + "] detected: " + lpparam.processName);
        StartupGuard.install(lpparam, cfg);
    }
}
