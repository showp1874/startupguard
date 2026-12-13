package com.startupguard;

import android.content.ComponentName;
import android.content.Intent;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

/**
 * 静态规则集，来自 2026-12-12/13 对 com.jingdong.app.mall 16.2.50 的实测。
 *
 * 三态决策：
 *   BLOCK  - 直接拦截，永不补发（推送默认关闭 + 测量期零启动的纯后台组件）
 *   DEFER  - 保护窗口内延迟，超时用同一 Context 补发（非首屏、但可能有用户价值）
 *   ALLOW  - 放行（主进程、Activity、Provider、登录支付、用户点击触发）
 *
 * 实测依据：
 *   主进程 922ms / widgetProcess 4367ms / jdpush 5560ms / mantoProcess 7951ms；
 *   43 个独立进程中运行时仅 4 个活跃，其余 39 个测量期从未拉起；
 *   桌面 4 个小组件实例均非京东，widgetProcess 无桌面依赖。
 */
public final class Rules {

    public static final String TAG = "StartupGuard";
    public static final String TARGET = "com.jingdong.app.mall";
    public static final String PREFS = "startupguard_prefs";
    public static final String KEY_FAILS = "fail_count";
    public static final String KEY_BLOCK_PUSH = "block_push";
    public static final String KEY_BLOCK_IDLE = "block_idle";
    public static final String KEY_BLOCK_UNUSED = "block_unused";
    public static final int MAX_FAILS = 3;

    /**保护窗口：覆盖实测最晚的 mantoProcess 7.951s，留余量到 12s。*/
    public static final int PROTECTION_MS = 12000;

    public enum Decision {
        ALLOW, DEFER, BLOCK
    }

    /**
     * 推送组件 —— 默认关闭，直接拦截不补发（用户明确要求）。
     * 来源：manifest 静态清单 主进程 31 + :jdpush 6 + :pushservice 1。
     * 涵盖小米/华为/荣耀/OPPO/vivo/魅族 SDK + 京东长链 + AGConnect。
     */
    private static final String[] PUSH_KEYWORDS = {
            // 京东自有推送 / 长链
            "jingdong.jdpush_new",
            "bundle.longlink.ipc.PushLongLinkService", "PushLongLinkService",
            "jingdong.lib.push", "jd.lib.push",
            "pushIntentService", "PushMessageReceiver", "MainProcReceiver",
            "PushLogReceiver", "AlarmReceiver", "HWFenceService",
            // 小米
            "com.xiaomi.push", "com.xiaomi.mipush", "MIMessageCenterReceiver",
            // 华为 / AGConnect
            "com.huawei.hms.push", "com.huawei.agconnect",
            "huawei.push", "HuaWeiService", "PushProvider", "HmsMsgService",
            "HwAddrService", "HMSAgentActivity", "BridgeActivity",
            // 荣耀
            "com.hihonor.push", "MyHonorMsgService", "HonorA2AService",
            // OPPO / 一加
            "com.heytap.msp.push", "CompatibleDataMessageCallbackService",
            "DataMessageCallbackService",
            // vivo
            "com.vivo.push", "PushMessageReceiverImpl",
            // 魅族
            "com.meizu", "MZMessageCenterReceiver", "MzPushSystemReceiver",
            "MeizuPushReceiver"
    };

    /**
     * 纯后台组件 —— 测量期零启动，拦截不影响首屏与用户主动功能。
     * 崩溃上报 / 内存分析 / 日志；不包含 Tinker 补丁（补丁失败可能影响修复，归 DEFER）。
     */
    private static final String[] IDLE_BLOCK_KEYWORDS = {
            "jdcrashreport", "CrashService", "RecoverActivity",
            "heap_analysis", "HeapAnalysisService", "com.kwai.koom",
            "jdupgrade.inner.ui", "jlog", "LogX", "LogXFileProvider"
    };

    /**
     * 用户确认日常完全用不到：manto 小程序 + 桌面小组件。
     * 默认直接拦截、不补发；用户主动点击触发仍按 NEVER/isUserTriggered 放行。
     */
    private static final String[] UNUSED_BLOCK_KEYWORDS = {
            "MantoMPReceiverSingleProcess",
            "BackgroundAudioServiceSingleProcess",
            "MantoActivitySingleProcess",
            "bundle.jdattract.service.MediaService",
            "bundle.jdattract.tileService.JdTile",
            "nova.home.service.AuthService",
            "jdattract.widget.broadcast.StartPushReceiver",
            "common.jdattract.broadcast.WidgetProcessReceiver"
    };

    /**
     * 延迟清单 —— 非首屏、可能有用户价值，超时补发防止永久丢失。
     * 覆盖 Tinker 补丁、dong 沙箱、安全相关进程。
     */
    private static final String[] DEFER_KEYWORDS = {
            // :patch / 补丁结果
            "TinkerPatchService", "SampleResultService", "DefaultTinkerResultService",
            "ChappieResultService",
            // 沙箱 / 安全（20× dong_process + safe / SafeBox）
            "DongChildProcessService", "SafeService", "SafeBoxAppLocationForegroundService"
    };

    private static final Set<String> PUSH_SET = new HashSet<>(Arrays.asList(PUSH_KEYWORDS));
    private static final Set<String> IDLE_SET = new HashSet<>(Arrays.asList(IDLE_BLOCK_KEYWORDS));
    private static final Set<String> UNUSED_SET = new HashSet<>(Arrays.asList(UNUSED_BLOCK_KEYWORDS));
    private static final Set<String> DEFER_SET = new HashSet<>(Arrays.asList(DEFER_KEYWORDS));

    /**
     * 绝对放行 —— 即使命中上面的清单也不拦。
     * 主进程 Activity / 登录支付 /  Provider 初始化 / 安全模式修复。
     */
    private static final String[] NEVER = {
            "MainFrameActivity",
            "SafeModeFixActivity",
            "LoginActivity", "PayActivity", "Payment",
            "androidx.startup", "ProcessLifecycleInitializer",
            "EmojiCompatInitializer", "ProfileInstallerInitializer",
            "JDPayProcessWarmProvider"
    };

    private Rules() {
    }

    /**只处理京东自身、显式组件；隐式 Intent、外部包一律放行。*/
    private static String targetClass(Intent intent) {
        if (intent == null) {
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
        if (pkg != null && !TARGET.equals(pkg) && !pkg.startsWith(TARGET)) {
            return null;
        }
        return cls;
    }

    /**BLOCK 决策同时匹配显式类名和 Intent action；DEFER 仍只认显式组件。*/
    private static String matchKey(Intent intent) {
        if (intent == null) {
            return null;
        }
        String cls = targetClass(intent);
        String action = intent.getAction();
        if (cls == null) {
            return action;
        }
        return action == null ? cls : cls + " " + action;
    }

    private static boolean containsAny(String cls, Set<String> set) {
        for (String k : set) {
            if (cls.contains(k)) {
                return true;
            }
        }
        return false;
    }

    /**
     * 三态决策。用户主动点击触发一律放行（不阻断用户主动功能）。
     */
    static Decision decide(Intent intent, boolean blockPush, boolean blockIdle, boolean blockUnused) {
        String cls = targetClass(intent);
        String match = matchKey(intent);
        if (match == null) {
            return Decision.ALLOW;
        }
        if (Rules.isUserTriggered()) {
            return Decision.ALLOW;
        }
        if (cls != null) {
            for (String never : NEVER) {
                if (cls.contains(never)) {
                    return Decision.ALLOW;
                }
            }
        }
        if (blockPush && containsAny(match, PUSH_SET)) {
            return Decision.BLOCK;
        }
        if (blockIdle && containsAny(match, IDLE_SET)) {
            return Decision.BLOCK;
        }
        if (blockUnused && containsAny(match, UNUSED_SET)) {
            return Decision.BLOCK;
        }
        if (cls != null && containsAny(cls, DEFER_SET)) {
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
