package com.startupguard;

import java.util.Locale;

/**
 * 借鉴 BOptimizer 的多级降级思路，为规则匹配补两级通用兜底：
 *   tier=1 主特征  —— TargetConfig 中逐 App 实测过的清单（Rules.containsAny）
 *   tier=2 备选特征 —— 通用组件短名后缀，防目标 App 改包名/改全限定类名
 *   tier=3 通用兜底 —— 已知 SDK 命名空间前缀，防新增目标只加包名没写清单
 *
 * 兜底只作用于 startService / bindService / sendBroadcast 等非 Activity 调用，
 * 且 NEVER 白名单、用户点击触发、开关关闭都优先于兜底，保持 fail-open。
 * 当前三个目标绝大多数命中 tier=1；tier=2/3 主要防静默失效并保护未来新增目标。
 */
final class FallbackRules {

    /**短类名后缀（匹配时对大小写不敏感）。*/
    private static final String[] PUSH_TOKENS = {
            "pushservice", "pushjobservice", "pushmessageservice", "pushlonglinkservice",
            "longlinkservice", "mipushservice", "hmspushservice", "xmpushservice",
            "amnetservice", "amnetmainprocservice", "messagehandleservice",
            "pushinfoprovider", "pushcoreservice", "pushdaemon", "pushproxy"
    };

    private static final String[] IDLE_TOKENS = {
            "logservice", "logreceiver", "loggerservice", "analyticsservice",
            "crashservice", "heapanalysisservice", "dex2oatservice",
            "syncservice", "syncconfigreceiver", "clientmonitorservice",
            "clientmonitorwakeupreceiver"
    };

    /**全限定类名前缀，只在 tier=1/2 都未命中时使用。*/
    private static final String[] PUSH_NAMESPACES = {
            "com.xiaomi.push", "com.huawei.hms.push", "com.huawei.android.pushagent",
            "com.hihonor.push", "com.heytap.msp.push", "com.vivo.push",
            "com.meizu.push", "com.meizu.cloud.push", "com.alipay.pushsdk",
            "com.alipay.mobile.rome.pushservice", "com.alipay.mobile.common.amnet",
            "com.laiwang.protocol.multiprocess", "com.alibaba.laiwang.xpn"
    };

    private static final String[] IDLE_NAMESPACES = {
            "com.alibaba.analytics", "com.alipay.mobile.log",
            "com.alipay.mobile.client.monitor", "jdcrashreport", "com.kwai.koom"
    };

    private FallbackRules() {
    }

    /**@return 2=备选特征命中，3=通用命名空间命中，0=未命中。*/
    static int pushTier(String className) {
        String lower = lower(className);
        if (isEmpty(lower)) {
            return 0;
        }
        if (endsWithAny(shortName(lower), PUSH_TOKENS)) {
            return 2;
        }
        return startsWithAny(lower, PUSH_NAMESPACES) ? 3 : 0;
    }

    /**@return 2=备选特征命中，3=通用命名空间命中，0=未命中。*/
    static int idleTier(String className) {
        String lower = lower(className);
        if (isEmpty(lower)) {
            return 0;
        }
        if (endsWithAny(shortName(lower), IDLE_TOKENS)) {
            return 2;
        }
        return startsWithAny(lower, IDLE_NAMESPACES) ? 3 : 0;
    }

    private static boolean isEmpty(String s) {
        return s == null || s.length() == 0;
    }

    private static String lower(String s) {
        return s == null ? "" : s.toLowerCase(Locale.ROOT);
    }

    private static String shortName(String lowerClass) {
        int dot = lowerClass.lastIndexOf('.');
        String s = dot >= 0 && dot < lowerClass.length() - 1
                ? lowerClass.substring(dot + 1) : lowerClass;
        int dollar = s.indexOf('$');
        return dollar > 0 ? s.substring(0, dollar) : s;
    }

    private static boolean endsWithAny(String value, String[] tokens) {
        for (String token : tokens) {
            if (value.endsWith(token)) {
                return true;
            }
        }
        return false;
    }

    private static boolean startsWithAny(String value, String[] prefixes) {
        for (String prefix : prefixes) {
            if (value.startsWith(prefix)) {
                return true;
            }
        }
        return false;
    }
}
