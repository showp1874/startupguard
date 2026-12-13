package com.startupguard;

/**
 * 借鉴 FriendlySchool SchoolTargetBase：把日志前缀与常用工具下沉到基类，
 * 多目标共用同一个框架时不抢 tag。libxposed 改造后不再持有 legacy MethodHookParam。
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
}
