package com.startupguard;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 目标注册表：加新 App 只需在此 add() 一条 TargetConfig，框架代码不动。
 *
 * 规则关键字来源：
 *   京东 —— 2026-12-12/13 对 com.jingdong.app.mall 16.2.50 的实测，原样搬迁。
 *   支付宝 —— 2026-12-13 对 com.eg.android.AlipayGphone 12.12.62.8000 的实测
 *             （ali_manifest.xml 进程类名 + 冷启动基线 + kill 验证）。
 */
public final class Targets {

    private Targets() {
    }

    public static TargetConfig forPackage(String pkg) {
        return pkg == null ? null : BY_PACKAGE.get(pkg);
    }

    public static Map<String, TargetConfig> all() {
        return Collections.unmodifiableMap(BY_PACKAGE);
    }

    /**作用域自声明：LSPosed 的 xposed_scope 应与此集合完全一致，CI 有静态断言。*/
    public static String[] packages() {
        return BY_PACKAGE.keySet().toArray(new String[0]);
    }

    /**运行时自检：防止 0.5.0 那类静态初始化顺序问题再次静默全量失效。*/
    public static boolean selfCheck() {
        if (BY_PACKAGE.isEmpty()) {
            return false;
        }
        for (Map.Entry<String, TargetConfig> e : BY_PACKAGE.entrySet()) {
            TargetConfig cfg = e.getValue();
            if (cfg == null || cfg.packageName == null || !cfg.packageName.equals(e.getKey())
                    || cfg.shortName == null || cfg.prefsName == null) {
                return false;
            }
        }
        return true;
    }

    private static Map<String, TargetConfig> build() {
        Map<String, TargetConfig> m = new LinkedHashMap<>();
        m.put(JD.packageName, JD);
        m.put(ALIPAY.packageName, ALIPAY);
        m.put(DINGTALK.packageName, DINGTALK);
        return m;
    }

    // ---------------- 京东（行为与 0.4.1 完全一致，不做任何规则改动）----------------
    private static final TargetConfig JD = TargetConfig
            .builder("com.jingdong.app.mall", "京东")
            .shortName("JD")
            .push(
                    "jingdong.jdpush_new",
                    "bundle.longlink.ipc.PushLongLinkService", "PushLongLinkService",
                    "jingdong.lib.push", "jd.lib.push",
                    "pushIntentService", "PushMessageReceiver", "MainProcReceiver",
                    "PushLogReceiver", "AlarmReceiver", "HWFenceService",
                    "com.xiaomi.push", "com.xiaomi.mipush", "MIMessageCenterReceiver",
                    "com.huawei.hms.push", "com.huawei.agconnect",
                    "huawei.push", "HuaWeiService", "PushProvider", "HmsMsgService",
                    "HwAddrService", "HMSAgentActivity", "BridgeActivity",
                    "com.hihonor.push", "MyHonorMsgService", "HonorA2AService",
                    "com.heytap.msp.push", "CompatibleDataMessageCallbackService",
                    "DataMessageCallbackService",
                    "com.vivo.push", "PushMessageReceiverImpl",
                    "com.meizu", "MZMessageCenterReceiver", "MzPushSystemReceiver",
                    "MeizuPushReceiver"
            )
            .idle(
                    "jdcrashreport", "CrashService", "RecoverActivity",
                    "heap_analysis", "HeapAnalysisService", "com.kwai.koom",
                    "jdupgrade.inner.ui", "jlog", "LogX", "LogXFileProvider"
            )
            .unused(
                    "MantoMPReceiverSingleProcess",
                    "BackgroundAudioServiceSingleProcess",
                    "MantoActivitySingleProcess",
                    "bundle.jdattract.service.MediaService",
                    "bundle.jdattract.tileService.JdTile",
                    "nova.home.service.AuthService",
                    "jdattract.widget.broadcast.StartPushReceiver",
                    "common.jdattract.broadcast.WidgetProcessReceiver"
            )
            .defer(
                    "TinkerPatchService", "SampleResultService", "DefaultTinkerResultService",
                    "ChappieResultService",
                    "DongChildProcessService", "SafeService", "SafeBoxAppLocationForegroundService"
            )
            .never(
                    "MainFrameActivity", "SafeModeFixActivity",
                    "LoginActivity", "PayActivity", "Payment",
                    "androidx.startup", "ProcessLifecycleInitializer",
                    "EmojiCompatInitializer", "ProfileInstallerInitializer",
                    "JDPayProcessWarmProvider"
            )
            .defaults(true, true, true)
            .protectionMs(12000)
            .build();

    // ---------------- 支付宝（极保守：只拦推送与日志/工具后台，排除支付/登录/风控/语音播报/计步）----------------
    // 实测：:push 被 kill 30 次每次 1.6s 复活（须源头 hook）；:tools kill 后不复活。
    // 子进程均在首帧之后出现 → 只降后台负载，不影响打开速度。
    private static final TargetConfig ALIPAY = TargetConfig
            .builder("com.eg.android.AlipayGphone", "支付宝")
            .shortName("ALIPAY")
            .push(
                    // :push 进程 —— 推送 SDK 与厂商通道
                    "com.alipay.pushsdk.", "alipay.mobile.rome.pushservice.direct",
                    "com.xiaomi.push.service", "com.xiaomi.mipush.sdk",
                    "com.huawei.hms.push", "com.hihonor.push",
                    "com.heytap.msp.push", "com.vivo.push.sdk", "com.meizu.push",
                    "XiaoMiMsgReceiver", "MeizuPushReceiver", "HuaweiPushService",
                    "HonorPushService", "OPPOPushService", "OPPOQPushService",
                    "VivoPushReceiver", "PushJobService", "PushMessageHandler",
                    "MessageHandleService", "PingReceiver", "XMJobService"
            )
            .idle(
                    // :tools 进程 —— 日志 / drilling / 动态发布 / RestartApp（dexopt 排除）
                    "LogServiceInToolsProcess", "LogReceiverInToolsProcess",
                    "DrillingServiceInToolsProcess", "DynamicReleaseRequestService",
                    "SyncConfigReceiver", "RestartApp$Zygote",
                    "LogServiceInPushProcess", "LogServiceInWidgetProcess",
                    "ClientMonitorService", "ClientMonitorWakeupReceiver"
            )
            .unused()   // widgetProvider 含支付码组件，保守不拦
            .defer()    // 支付宝无需要延迟补发的已验证组件
            .never(
                    // 资金安全：支付 / 登录 / 收银台 / 风控 / 安全 / 沙箱
                    "Cashier", "cashier", "PayActivity", "Payment", ".pay.",
                    "AliAuthLogin", "alipay.user.mobile.login", "LoginActivity", "Register",
                    "ANTSPProvider", "antsp", "FortressService", "fortress",
                    "Security", "security", "Risk", "risk",
                    "sandboxed", "gpu_process", "sandboxed_privilege_process",
                    // 有用户价值：语音播报（到账提醒）、计步、dexopt
                    "VoiceHelper", "VoiceNgFg", "voicebroadcast", "VbcWork", "VbcScan",
                    "StepSPProvider", "stepcounter", "DexOptService", "DynamicRelease"
            )
            .defaults(true, true, false)
            .protectionMs(12000)
            .build();

    // ---------------- 钉钉（9.0.17，复用支付宝 quinox/nebula 架构 + 自有 laiwang 推送）----------------
    // 实测 dt_manifest.xml：1129 Activity / 131 Service / 47 Receiver / 26 Provider。
    // 独立进程：:push(PushCoreService+AmnetService)、:pushservice(小米/华为厂商通道)、
    //   :channel(阿里 analytics)、:tools(日志)、:lite1-5(nebula 小程序)、:mcs(会议 OWT)、
    //   :gpu_process/:normal_render_proc0/:isolate_render_proc0(小程序渲染沙箱)、
    //   :heap_analysis、:dex2oat、:rklite(若琪)、:reboot。均首帧之后，只降后台负载。
    // 敏感面：内置支付宝支付码(wallet.paycode)/登录(user.login)/无线安全(wireless.security)/考勤定位。
    private static final TargetConfig DINGTALK = TargetConfig
            .builder("com.alibaba.android.rimet", "钉钉")
            .shortName("DINGTALK")
            .push(
                    // :push 自有长链（laiwang 协议）+ amnet + 厂商通道（主进程与 :pushservice）
                    "com.laiwang.protocol.multiprocess", "PushCoreService", "PushInfoProvider",
                    "com.alipay.mobile.common.amnet", "AmnetService", "AmnetMainProcService",
                    "com.xiaomi.push", "com.xiaomi.mipush", "PushMessageHandler", "MessageHandleService",
                    "XiaomiPushReceiver", "PingReceiver", "XMJobService", "NetworkStatusReceiver",
                    "com.huawei.hms.push", "com.huawei.android.pushagent", "HmsMsgService", "HmsPushService",
                    "PushMsgReceiver", "PushBootReceiver", "PushProvider",
                    "com.hihonor.push", "HonorPushService",
                    "com.heytap.msp.push", "OPPOPushService", "OPPOPushEnhancedService",
                    "DataMessageReceivingService",
                    "com.vivo.push", "CommandClientService", "VivoPushReceiver",
                    "com.meizu", "MeizuPushReceiver", "MzPushSystemReceiver",
                    "com.alibaba.laiwang.xpn", "XiaomiMsgReceiver", "HuaweiPushService"
            )
            .idle(
                    // :channel analytics + :tools/主进程日志 + OOM/同步后台
                    "com.alibaba.analytics", "AnalyticsService",
                    "ChannelLoggerService", "ToolsProcessLoggerService", "MainProcessLoggerService",
                    "LogServiceInMainProcess", "LogServiceInPushProcess", "LogServiceIn",
                    "HeapAnalysisService", "Dex2OatService", "SyncService", "AuthenticatorService",
                    "LinkTransactionService", "DDServiceManageImpl", "ClientMonitorService"
            )
            .unused()   // :lite1-5(nebula 小程序) / :mcs(会议) 含用户主动功能，保守默认不拦
            .defer()    // 无已验证需延迟补发的组件
            .never(
                    // 启动与隐私政策（首次启动必须通过）
                    "LaunchHomeActivity", "PrivacyPolicyActivity", "PreloadActivity",
                    // 资金/登录/安全：支付码、钱包、支付宝设置、登录注册、无线安全、账号安全、人脸/指纹
                    "wallet.paycode", "PayCode", "PaySelectDialogActivity", "AlipaySettingActivity",
                    "redpackets", ".pay.", "PayActivity", "Payment",
                    "user.login", "LoginActivity", "Register", "SignUp", "PhoneAuth", "VerifyPhone",
                    "FaceLogin", "Fingerprint", "AccountSafe", "DigitalIdentityAuth",
                    "wireless.security", "SecurityCenterActivity", "AuthGuideActivity",
                    // 有用户价值：考勤/蓝牙打卡/扫码登录、dexopt
                    "Attendance", "DexOptService", "FirebaseInitProvider", "androidx.startup"
            )
            .defaults(true, true, false)
            .protectionMs(12000)
            .build();

    // 必须在 JD / ALIPAY / DINGTALK 之后声明：Java 按源码顺序初始化静态字段，
    // build() 依赖这些常量已构建完成，否则读到 null（0.5.0 曾因此 NPE 全量失效）。
    private static final Map<String, TargetConfig> BY_PACKAGE = build();
}
