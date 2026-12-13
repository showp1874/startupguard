package com.startupguard;

import android.content.ComponentName;
import android.content.Intent;

/**
 * 无状态决策工具：规则集来自调用方传入的 TargetConfig，本身不持有任何目标数据。
 * 加新 App 只需在 Targets 注册表加配置，本文件无需改动。
 *
 * 三态决策：
 *   BLOCK  - 直接拦截，永不补发
 *   DEFER  - 保护窗口内延迟，超时用同一 Context 补发
 *   ALLOW  - 放行（主进程、Activity、Provider、登录支付、用户点击触发）
 *
 * 匹配分三级：tier=1 目标实测清单 / tier=2 通用组件后缀 / tier=3 通用 SDK 命名空间。
 * 级别随 Verdict 返回，由日志打印，便于确认哪一级在生效。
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

    /**决策 + 命中层级（0=未拦截，1/2/3=见 FallbackRules）。*/
    public static final class Verdict {
        public static final Verdict ALLOW = new Verdict(Decision.ALLOW, 0);
        public static final Verdict DEFER = new Verdict(Decision.DEFER, 0);

        public final Decision decision;
        public final int tier;

        private Verdict(Decision decision, int tier) {
            this.decision = decision;
            this.tier = tier;
        }

        static Verdict block(int tier) {
            return new Verdict(Decision.BLOCK, tier);
        }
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
     * 三态决策。用户主动点击触发一律放行；NEVER 白名单优先于所有拦截规则（含兜底）。
     * 主特征保持原有行为不变，只有主特征未命中才尝试 tier=2/3 兜底。
     */
    static Verdict decide(Intent intent, TargetConfig cfg,
                          boolean blockPush, boolean blockIdle, boolean blockUnused) {
        if (cfg == null) {
            return Verdict.ALLOW;
        }
        String cls = targetClass(intent, cfg);
        String match = matchKey(intent, cfg);
        if (match == null) {
            return Verdict.ALLOW;
        }
        if (isUserTriggered()) {
            return Verdict.ALLOW;
        }
        if (containsAny(cls, cfg.neverSet)) {
            return Verdict.ALLOW;
        }
        // 先完整跑一遍原有主判，保证 tier=1 的行为与旧版逐字一致。
        if (blockPush && containsAny(match, cfg.pushSet)) {
            return Verdict.block(1);
        }
        if (blockIdle && containsAny(match, cfg.idleSet)) {
            return Verdict.block(1);
        }
        if (blockUnused && containsAny(match, cfg.unusedSet)) {
            return Verdict.block(1);
        }
        if (containsAny(cls, cfg.deferSet)) {
            return Verdict.DEFER;
        }
        // 主清单、DEFER、NEVER 都没命中才允许兜底，避免抢走已验证的延迟清单。
        if (blockPush) {
            int tier = FallbackRules.pushTier(cls);
            if (tier != 0) {
                return Verdict.block(tier);
            }
        }
        if (blockIdle) {
            int tier = FallbackRules.idleTier(cls);
            if (tier != 0) {
                return Verdict.block(tier);
            }
        }
        return Verdict.ALLOW;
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
