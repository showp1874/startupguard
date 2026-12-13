package com.startupguard;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

public class XposedInit implements IXposedHookLoadPackage {

    @Override
    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam lpparam) throws Throwable {
        if (lpparam == null || lpparam.packageName == null) {
            return;
        }
        if (!Rules.TARGET.equals(lpparam.packageName)) {
            return;
        }
        XposedBridge.log(Rules.TAG + " target detected: " + lpparam.processName);
        StartupGuard.install(lpparam);
    }
}
