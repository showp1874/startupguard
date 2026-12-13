package com.startupguard;

import de.robv.android.xposed.XC_MethodHook;

/**
 * 借鉴 FriendlySchool SchoolTargetBase：把日志前缀与常用 hook 工具下沉到基类，
 * 多目标共用同一个框架时不抢 tag，也不必在每个 hook 里重复拼字符串。
 */
public abstract class TargetBase {

    protected final TargetConfig cfg;

    protected TargetBase(TargetConfig cfg) {
        this.cfg = cfg;
    }

    public final String shortName() {
        return cfg == null ? "UNKNOWN" : cfg.shortName;
    }

    protected final String tag() {
        return Rules.TAG + "/" + shortName();
    }

    protected final void log(String msg) {
        GuardLog.i(tag() + " " + msg);
    }

    protected final void logError(String msg) {
        GuardLog.e(tag() + " " + msg);
    }

    /**BLOCK 的 fail-open 写法：返回 null/false 由调用方决定，这里只提供统一入口。*/
    protected final void noop(XC_MethodHook.MethodHookParam param) {
        param.setResult(null);
    }
}
