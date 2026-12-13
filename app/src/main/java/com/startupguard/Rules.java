package com.startupguard;

import android.content.ComponentName;
import android.content.Intent;
import de.robv.android.xposed.XposedBridge;

/**
 * 无状态决策工具：规则集来自调用方传入的 TargetConfig，本身不持有任何目标数据。
 * 加新 App 只需在 Targets 注册表加配置，本文件无需改动。
 *
 * 三态决策：
 *   BLOCK  - 直接拦截，永不补发
 *   DEFER  - 保护窗口内延迟，超时用同一 Context 补发
 *   ALLOW  - 放行（主进程、Activity、Provider、登录支付、用户点击触发）
 */
public final class Rules {

    public static final String TAG = "StartupGuard";
    public static final String KEY_FAILS = "fail_count";
    public static final String KEY_BLOCK_PUSH = "block_push";
    public static final String KEY_BLOCK_IDLE = "block_idle";
    public static final String KEY_BLOCK_UNUSED = "block_unused";
    public static final int MAX_FAILS = 3;

    public enum Decision {
        ALLOW, DEFER, BLOCK
    }

    private Rules() {
    }

    /**只处理目标 App 自身、显式组件；隐式 Intent、外部包一律放行。*/
    private static String targetClass(Intent intent, TargetConfig cfg) {
        if (intent == null || cfg == null) {
            return null;
        }
        ComponentName cn = intent.getComponent();
        if (cn == null) {
            return null;
        }
        String cls = cn.getClassName();
        if (cls == null || cls.isEmpty()) {
            return null;
        }
        String pkg = cn.getPackageName();
        if (pkg != null && !cfg.packageName.equals(pkg) && !pkg.startsWith(cfg.packageName)) {
            return null;
        }
        return cls;
    }

    /**BLOCK 决策同时匹配显式类名和 Intent action；DEFER 仍只认显式组件。*/
    private static String matchKey(Intent intent, TargetConfig cfg) {
        if (intent == null) {
            return null;
        }
        String cls = targetClass(intent, cfg);
        String action = intent.getAction();
        if (cls == null) {
            return action;
        }
        return action == null ? cls : cls + " " + action;
    }

    private static boolean containsAny(String cls, java.util.Set<String> set) {
        if (cls == null || set == null) {
            return false;
        }
        for (String k : set) {
            if (cls.contains(k)) {
                return true;
            }
        }
        return false;
    }

    /**
     * 诊断包装：只记录命中规则关键字的 intent 的真实 component/action 与最终决策，
     * 用于定位“清单里有、却没拦住”的调用。不改变任何决策逻辑。
     */
    static Decision decide(Intent intent, TargetConfig cfg,
                           boolean blockPush, boolean blockIdle, boolean blockUnused) {
        Decision d = decideInner(intent, cfg, blockPush, blockIdle, blockUnused);
        try {
            diagLog(intent, cfg, d);
        } catch (Throwable ignored) {
        }
        return d;
    }

    private static void diagLog(Intent intent, TargetConfig cfg, Decision d) {
        if (intent == null || cfg == null) {
            return;
        }
        ComponentName cn = intent.getComponent();
        String cls = cn == null ? null : cn.getClassName();
        String pkg = cn == null ? null : cn.getPackageName();
        String action = intent.getAction();
        // 只对“命中任一规则关键字”的 intent 打日志，避免刷屏
        String key = (cls == null ? "" : cls) + " " + (action == null ? "" : action);
        boolean hit = containsAny(key, cfg.pushSet) || containsAny(key, cfg.idleSet)
                || containsAny(key, cfg.unusedSet) || containsAny(key, cfg.deferSet)
                || containsAny(key, cfg.neverSet);
        if (!hit) {
            return;
        }
        String targetPkgOk = (pkg == null) ? "NULL"
                : (cfg.packageName.equals(pkg) || pkg.startsWith(cfg.packageName)) ? "MATCH" : "MISMATCH";
        XposedBridge.log(TAG + " DIAG decision=" + d
                + " targetPkg=" + cfg.packageName
                + " intentPkg=" + (pkg == null ? "<implicit>" : pkg)
                + " pkgCheck=" + targetPkgOk
                + " cls=" + (cls == null ? "<none>" : cls)
                + " action=" + (action == null ? "<none>" : action));
    }

    /**三态决策。用户主动点击触发一律放行；NEVER 白名单优先于所有拦截规则。*/
    private static Decision decideInner(Intent intent, TargetConfig cfg,
                           boolean blockPush, boolean blockIdle, boolean blockUnused) {
        if (cfg == null) {
            return Decision.ALLOW;
        }
        String cls = targetClass(intent, cfg);
        String match = matchKey(intent, cfg);
        if (match == null) {
            return Decision.ALLOW;
        }
        if (isUserTriggered()) {
            return Decision.ALLOW;
        }
        if (containsAny(cls, cfg.neverSet)) {
            return Decision.ALLOW;
        }
        if (blockPush && containsAny(match, cfg.pushSet)) {
            return Decision.BLOCK;
        }
        if (blockIdle && containsAny(match, cfg.idleSet)) {
            return Decision.BLOCK;
        }
        if (blockUnused && containsAny(match, cfg.unusedSet)) {
            return Decision.BLOCK;
        }
        if (containsAny(cls, cfg.deferSet)) {
            return Decision.DEFER;
        }
        return Decision.ALLOW;
    }

    /**用户主动点击触发的调用立即放行，不进入延迟/拦截逻辑。*/
    static boolean isUserTriggered() {
        StackTraceElement[] stack = Thread.currentThread().getStackTrace();
        for (StackTraceElement e : stack) {
            String method = e.getMethodName();
            if ("performClick".equals(method) || "performItemClick".equals(method)) {
                return true;
            }
            String cls = e.getClassName();
            if (cls.contains("OnClickListener") || cls.contains("OnItemClickListener")) {
                return true;
            }
        }
        return false;
    }

    static String shortName(Intent intent) {
        ComponentName cn = intent == null ? null : intent.getComponent();
        if (cn == null) {
            return "<implicit>";
        }
        String cls = cn.getClassName();
        int dot = cls.lastIndexOf('.');
        return dot >= 0 && dot < cls.length() - 1 ? cls.substring(dot + 1) : cls;
    }
}
