package com.startupguard;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

/**
 * 单个目标 App 的隔离配置。加新 App 只需在 Targets 注册表加一条本对象，
 * 框架代码（XposedInit / StartupGuard / StartupQueue）无需改动。
 *
 * 每个目标有独立的四套规则集 + 绝对放行白名单 + 默认开关 + 保护窗口。
 * Xposed 把模块分别注入各目标进程，进程间 static 状态天然隔离。
 */
public final class TargetConfig {

    public final String packageName;
    public final String label;
    /**短名用于日志前缀，避免多目标共用同一个 tag。*/
    public final String shortName;
    public final Set<String> pushSet;
    public final Set<String> idleSet;
    public final Set<String> unusedSet;
    public final Set<String> deferSet;
    public final Set<String> neverSet;
    public final boolean defaultBlockPush;
    public final boolean defaultBlockIdle;
    public final boolean defaultBlockUnused;
    public final int protectionMs;

    /**SharedPreferences 名称按包名隔离，避免多目标开关互相覆盖。*/
    public final String prefsName;

    private TargetConfig(Builder b) {
        this.packageName = b.packageName;
        this.label = b.label;
        this.shortName = b.shortName != null ? b.shortName : defaultShortName(b.packageName);
        this.pushSet = set(b.push);
        this.idleSet = set(b.idle);
        this.unusedSet = set(b.unused);
        this.deferSet = set(b.defer);
        this.neverSet = set(b.never);
        this.defaultBlockPush = b.defaultBlockPush;
        this.defaultBlockIdle = b.defaultBlockIdle;
        this.defaultBlockUnused = b.defaultBlockUnused;
        this.protectionMs = b.protectionMs;
        this.prefsName = "startupguard_prefs_" + b.packageName;
    }

    private static Set<String> set(String[] a) {
        if (a == null || a.length == 0) {
            return Collections.emptySet();
        }
        return Collections.unmodifiableSet(new HashSet<>(Arrays.asList(a)));
    }

    private static String defaultShortName(String packageName) {
        if (packageName == null) {
            return "UNKNOWN";
        }
        int dot = packageName.lastIndexOf('.');
        String last = dot >= 0 && dot < packageName.length() - 1
                ? packageName.substring(dot + 1) : packageName;
        return last.toUpperCase(java.util.Locale.ROOT);
    }

    public static Builder builder(String packageName, String label) {
        return new Builder(packageName, label);
    }

    public static final class Builder {
        private final String packageName;
        private final String label;
        private String shortName;
        private String[] push = new String[0];
        private String[] idle = new String[0];
        private String[] unused = new String[0];
        private String[] defer = new String[0];
        private String[] never = new String[0];
        private boolean defaultBlockPush = true;
        private boolean defaultBlockIdle = true;
        private boolean defaultBlockUnused = true;
        private int protectionMs = 12000;

        private Builder(String packageName, String label) {
            this.packageName = packageName;
            this.label = label;
        }

        public Builder shortName(String v) { this.shortName = v; return this; }
        public Builder push(String... v) { this.push = v; return this; }
        public Builder idle(String... v) { this.idle = v; return this; }
        public Builder unused(String... v) { this.unused = v; return this; }
        public Builder defer(String... v) { this.defer = v; return this; }
        public Builder never(String... v) { this.never = v; return this; }
        public Builder defaults(boolean push, boolean idle, boolean unused) {
            this.defaultBlockPush = push;
            this.defaultBlockIdle = idle;
            this.defaultBlockUnused = unused;
            return this;
        }
        public Builder protectionMs(int v) { this.protectionMs = v; return this; }
        public TargetConfig build() { return new TargetConfig(this); }
    }
}
