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
 *   高德 —— 2026-12-14 对 com.autonavi.minimap 17.06.0.2022 的实测
 *             （amap_proc_inventory.txt：从官方 XAPK 切出的主 APK 解 Manifest，
 *              13 个独立进程 + 组件逐项列出）。
 *   美团 —— 2026-12-15 对 com.sankuai.meituan 12.71.202 的实测
 *             （mf_mt.txt：从设备实际安装的 base.apk 解 Manifest，
 *              105 receiver + 114 service；厂商推送 + 自启 + 保活）。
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
        m.put(AMAP.packageName, AMAP);
        m.put(MEITUAN.packageName, MEITUAN);
        m.put(DOUYIN.packageName, DOUYIN);
        m.put(HONGGUO.packageName, HONGGUO);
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

    // ---------------- 高德地图（17.06.0.2022，保守：只拦厂商推送 SDK + 日志，导航定位全放行）----------------
    // 实测 amap_proc_inventory.txt（从官方 XAPK 切出的主 APK 解 Manifest）：
    //   独立进程 :pushservice(小米/华为推送)、:locationservice(高德定位+淘宝accs通道)、
    //   :widgetProvider(44 个桌面组件)、:lite1-5(支付宝小程序)、:QQPlayerProcess(音乐)、
    //   :dumpcrashservice(崩溃)、:installerror。
    // 核心价值在导航/定位/语音播报/车机投影，全部进 never；只拦与 JD/支付宝/钉钉同构的
    // 厂商推送 SDK（tier=3 命名空间也会自动覆盖）与日志/崩溃。
    // 桌面 widget 44 个静态 receiver 属用户主动添加，保守默认不拦（defaults 第三位 false）。
    private static final TargetConfig AMAP = TargetConfig
            .builder("com.autonavi.minimap", "高德地图")
            .shortName("AMAP")
            .push(
                    // 厂商推送 SDK（:pushservice 与主进程均有）
                    "com.xiaomi.push", "XMPushService", "XMJobService", "PingReceiver",
                    "PushMessageHandler", "MessageHandleService",
                    "com.huawei.hms.push", "HmsMsgService", "HuaweiPushService",
                    "org.android.agoo", "AgooService", "HonorPushMessageService",
                    "TaobaoMessageIntentReceiverService", "AgooCommondReceiver", "ServiceReceiver",
                    "com.heytap.msp.push", "CompatibleDataMessageCallbackService",
                    "DataMessageCallbackService",
                    "com.vivo.push", "CommandClientService", "VivoPushReceiver",
                    "com.meizu", "MeizuPushReceiver",
                    "com.taobao.accs", "ChannelService",
                    "PushAidlService", "AmapChannelService"
            )
            .idle(
                    // 日志 / 崩溃 / 监控后台
                    "DumpCrashService", "com.autonavi.crash.dumpcrash",
                    "LogServiceInMainProcess", "LogServiceInPushProcess", "LinkTransactionService",
                    "ClientMonitorService", "com.alibaba.analytics", "AnalyticsService"
            )
            .unused()   // :widgetProvider(44 静态 receiver，用户主动添加) + :lite1-5(小程序) 保守不拦
            .defer()    // 无已验证需延迟补发的组件
            .never(
                    // 导航核心：驾车/步行/公交/沉浸导航/巡航/红绿灯/引导浮窗
                    "CarNaviService", "FootNaviService", "BusRideRemindService",
                    "AMapImmerseNaviService", "BackgroundCruiseService", "TrafficLightNewService",
                    "AutoNaviFloatViewWidgetService", "AMapCarTransferService", "AMapMagicTextService",
                    "AMapTaskTransferService", "AMapCarHandOffCarService", "ALCManagerService",
                    // 定位核心（用户打开地图即需要，绝不能拦）
                    "AmapLocationSubService", "LocationAliveForegroundService", "MainAliveForegroundService",
                    "WatchmenService", "LotusPoolService", "LotusPoolProxyService", "AmapService",
                    // 车机投影 / 穿戴 / 语音播报 / 通知
                    "UCarMapAppService", "HicarOperationService", "HiHonorAutoOperationService",
                    "AmapLinkService", "CarKitService", "AiCallKeepAliveService",
                    "NotifyServiceImpl", "ExtraScreenNotifyServiceImpl", "SharetripExtraScreenNotifyServiceImpl",
                    // 离线地图下载（用户主动）、录屏、性能监控浮窗
                    "KoalaDownloadService", "ScreenRecorderFGService", "PerfMonitorFloatingWindowsService",
                    // 小程序进程 :lite1-5（nebula/H5 用户主动功能）
                    "LiteProcessService", "H5Activity", "NebulaActivity", "XRiverActivity",
                    // 登录 / 支付 / 账号
                    "LoginActivity", "PayActivity", "Payment", "FetchLoginInfoService",
                    // 渲染沙箱与初始化
                    "gpu_process", "sandboxed", "androidx.startup", "FirebaseInitProvider"
            )
            .defaults(true, true, false)
            .protectionMs(12000)
            .build();

    // ---------------- 美团（12.71.202，保守：只拦厂商推送/自启/保活，支付与外卖核心全放行）----------------
    // 实测 mf_mt.txt（设备实际安装 base.apk，105 receiver + 114 service）：
    //   推送进程 :dppushservice（小米/华为/魅族/荣耀厂商通道）、:pushchannelj（小米场景推送）、
    //   :PinProcess（hades 自启/保活：PinBootReceiver/QAReceiver/PinMonitorService + 桌面组件）、
    //   :pushservice（HMS）、:uploadLogProcess、:kssdk_remote（广告 SDK）。
    // 敏感面：外卖下单/支付/登录/扫码/地图导航（美团=生活服务+支付，与支付宝同等级保守）。
    // 桌面 widget 禁用（用户 2026-12-15 明确要求）：widget 组件从 never 白名单移入 unused 拦截，
    //   defaultBlockUnused 打开；system_server 层另有美团专属 widget 前置 BLOCK（覆盖全局 FORCE_ALLOW）。
    //   实测 mf_mt.txt：所有 widget 类名路径含小写 ".widget."（Xiaomi22FeatureWidget/UniversalWidget22/
    //   HonorScanWidgetProvider 等），故 token 用 "widget" 全量命中。
    private static final TargetConfig MEITUAN = TargetConfig
            .builder("com.sankuai.meituan", "美团")
            .shortName("MEITUAN")
            .push(
                    // 厂商推送 SDK（:dppushservice / 主进程）
                    "com.xiaomi.push", "com.xiaomi.mipush", "PingReceiver",
                    "PushMessageHandler", "MessageHandleService", "XMJobService",
                    "MiPushMessageReceiver", "XMPushService", "XMScenePushService",
                    "com.huawei.hms.push", "com.huawei.android.pushagent", "HmsMsgService",
                    "PushMsgReceiver", "PushReceiver", "DpHmsMessageService",
                    "com.hihonor.push", "DpHonorMessageService", "HonorPushService",
                    "com.heytap.msp.push", "OPPOPushService", "DataMessageCallbackService",
                    "com.vivo.push", "CommandClientService", "VIVOReceiverImpl",
                    "com.meizu", "MZPushReceiver", "MzPushSystemReceiver",
                    "MzPushSystemReceiver_Decorated", "MeizuPushReceiver",
                    // 美团自有推送通道（dianping dpmtpush）
                    "com.dianping.dpmtpush", "PushTokenReceiver", "PushStartReceiver",
                    "PushStartService", "PushWakeUpJob", "DPPushService",
                    "PushMessageReceiver", "com.dianping.base.push",
                    // hades 自启/保活（:PinProcess）
                    "PinBootReceiver", "PinMonitorService", "QAReceiver",
                    "com.meituan.android.hades.action.alarm"
            )
            .idle(
                    // 日志 / 统计 / 监控后台
                    "com.dianping.networklog", "com.meituan.android.common.statistics",
                    "LeaderService", "com.alibaba.analytics", "AnalyticsService",
                    "com.meituan.android.hades.partner.OPerfOptimizeService",
                    "com.meituan.android.hades.partner.VPerfOptimizeService"
            )
            .unused(
                    // 桌面 widget 禁用：所有 widget 类名路径含 ".widget."（大小写敏感，Rules.containsAny）
                    "widget", "WidgetProvider", "AppWidget", "widgetProvider"
            )
            .defer()    // 无已验证需延迟补发的组件
            .never(
                    // 核心交易：外卖/团购/酒店/下单/支付/收银台/扫码
                    "PayActivity", "Payment", "Cashier", "cashier", ".pay.",
                    "Checkout", "OrderActivity", "SubmitOrder", "TradeActivity",
                    "ScanActivity", "ScanCode", "Qrcode", "QRCode",
                    // 登录 / 账号 / 安全
                    "LoginActivity", "Register", "AccountSafe", "SecurityCenter",
                    // 地图导航（用户打开即需要）
                    "MapActivity", "NaviActivity", "NavigationService",
                    // 启动 / 隐私政策 / 桌面快捷方式（非 widget，保留）/ dexopt / 渲染沙箱
                    "LaunchActivity", "MainActivity", "PrivacyPolicyActivity",
                    "ShortcutBroadcastReceiver",
                    "EventReceiver", "FenceReceiver", "PhoneCallBroadcastReceiver",
                    "DexOptService", "ProfileInstallReceiver", "androidx.startup",
                    "gpu_process", "sandboxed"
            )
            .defaults(true, true, true)  // unused 打开：桌面 widget 禁用
            .protectionMs(12000)
            .build();

    // ---------------- 抖音（41.6.0，最激进：全拦后台推送/拉活/联盟通道，核心体验全放行）----------------
    // 实测 douyin_components.json（设备实际安装 base.apk，androguard 解 Manifest，
    //   91 receiver + 271 service）：推送体系庞大且大量在第三方/混淆命名空间。
    // 独立进程 :push / :smp / :pushservice / :pushExtensionService（厂商通道 + bytedance.push.alliance
    //   联盟保活 + com.a.a/b/d 混淆推送）；:widgetProvider（49 桌面组件，system_server 层统一禁用）。
    // 最激进档：厂商 SDK + 自有推送 + 联盟通道 + 混淆命名空间 + 信号 Receiver 全拦；
    //   播放/直播/IM/登录/支付/扫码/搜索/发布/隐私/渲染/初始化全进 never。
    // 自检 douyin_rule_check.py：362 组件 BLOCK 74 / 放行 288，核心功能零误伤，widget 49/49 拦。
    private static final TargetConfig DOUYIN = TargetConfig
            .builder("com.ss.android.ugc.aweme", "抖音")
            .shortName("DOUYIN")
            .push(
                    // 厂商推送 SDK（className 含第三方命名空间）
                    "com.xiaomi.push", "com.xiaomi.mipush", "com.xiaomi.dist.handoff",
                    "com.huawei.hms.push", "com.huawei.android.pushagent",
                    "com.hihonor.push", "com.heytap.msp.push", "com.vivo.push",
                    "com.meizu", "com.umeng.message", "com.taobao.accs", "com.taobao.agoo",
                    // 抖音自有推送 / 长链 / 保活（:push / :smp / :pushservice 进程组件）
                    "KeepPushLaunchService", "BackgroundPushService", "BackgroundPushV2Service",
                    "RestartApplicationService", "RestartApplicationV2Service", "NotifyService",
                    "PushJobService", "XMPushService", "XMJobService", "RedBadgePushProcessService",
                    "ListenMainProcessService", "PushExtensionService", "WsChannelService",
                    "CrossProcessServiceForPush", "CrossProcessServiceForSmp", "CrossProcessServiceForPushService",
                    "com.bytedance.push", "com.bytedance.common.process.service.CrossProcessServiceForPush",
                    "com.bytedance.common.process.service.CrossProcessServiceForSmp",
                    // 联盟通道 / 混淆推送命名空间（:smp，最激进）
                    "com.a.a.XmFgService", "com.a.b.SmpReceiver", "com.a.d.Dp",
                    "SmpPushMessageHandler", "SmpMessageHandleService",
                    "SmpCompatibleDataMessageCallbackService", "SmpDataMessageCallbackService",
                    "HwSmartFenceService", "DepthsMainProcessWarmupService",
                    "HandoffSurfaceExportService", "HandoffClientService",
                    // 推送信号 / 拉活 Receiver
                    "AndroidRTimeReceiver", "DpSignalReceiver", "DpReceiver", "SmpSignalReceiver"
            )
            .idle(
                    // 日志 / 统计后台（不含 wschannel：那是直播/IM 长连接核心）
                    "com.ss.android.message.log.LogService", "LogServiceInPushProcess",
                    "uploadLogProcess", "AnalyticsService", "com.alibaba.analytics"
            )
            .unused(
                    // 桌面 widget 禁用（主力在 system_server 层，此为 App 层第二道闸）
                    "WidgetProvider", "widget.provider", "AppWidget", "MiuiWidget", "desktopwidget",
                    "Widget22", "Widget24", "Widget42", "WidgetRefreshReceiver", "SmallWidget",
                    "IconWidget", "TaskPageAppWidget", "TaskPageMiuiWidget", "HotspotWidgetProvider"
            )
            .defer()    // 无已验证需延迟补发的组件
            .never(
                    // 播放 / 直播 / 短视频核心
                    "MainActivity", "SplashActivity", "Play", "Player", "Video", "Feed", "Detail",
                    "Live", "Anchor", "Audience", "Room", "Camera", "Record", "Edit",
                    // IM / 社交 / 关注 / 私信
                    "IM", "Chat", "Conversation", "Friend", "Follow", "Comment", "Share", "Drawer",
                    // 登录 / 支付 / 账号 / 扫码
                    "Login", "Register", "Auth", "Account", "Pay", "Payment", "Cashier", "Wallet",
                    "Scan", "Qrcode", "QRCode", "Security", "Secure",
                    // 搜索 / 发布 / 个人主页 / WebView
                    "Search", "Publish", "Profile", "User", "WebView",
                    // 隐私 / 权限 / 初始化 / 渲染沙箱 / 小程序小游戏
                    "Privacy", "Policy", "Permission", "sandboxed", "privileged_process",
                    "gpu_process", "miniapp", "minigame", "ttplayer", "wallpaper",
                    "androidx.startup", "Initializer", "ContentProvider", "FileProvider", "DexOpt"
            )
            .defaults(true, true, true)  // 最激进：push/idle/unused 全开
            .protectionMs(12000)
            .build();

    // ---------------- 红果短剧（7.4.9.32，最激进：与抖音同源字节推送体系全拦，核心阅读/短剧全放行）----------------
    // 实测 hongguo_components.json（设备实际安装 base.apk，androguard 解 Manifest，
    //   58 receiver + 205 service）+ hongguo_activity.json（819 activity）。
    // 与主包名 com.phoenix.read 不同，组件类名在 com.dragon.read.* 命名空间；
    //   SystemServerGuard 的 TARGET_PACKAGES 必须加主包名，否则 system 层拦不到。
    // 推送体系与抖音同源：com.bytedance.push 全家 + com.a.a/b/d 混淆命名空间(:smp)
    //   + 厂商通道（小米/华为/荣耀/OV/魅族）+ 信号 Receiver；21 个标准 AppWidgetProvider
    //   全走 appwidget.action，由 system_server 通用 widget 判据统一禁用。
    // 自检 hongguo_rule_check.py：1082 组件 BLOCK 84 / 放行 998，核心功能零误伤，widget 21/21 拦。
    private static final TargetConfig HONGGUO = TargetConfig
            .builder("com.phoenix.read", "红果")
            .shortName("HONGGUO")
            .push(
                    // 厂商推送 SDK
                    "com.xiaomi.push", "com.xiaomi.mipush", "com.huawei.hms.push",
                    "com.huawei.hms.support.api.push", "com.huawei.android.pushagent",
                    "com.hihonor.push", "com.honor.HonorMessageListenerService", "com.heytap.msp.push",
                    "com.vivo.push", "com.vivo.VivoPushMessageReceiver", "com.meizu",
                    "com.umeng.message", "com.taobao.accs", "com.taobao.agoo",
                    // 字节自有推送 / 长链 / 保活（:push/:smp/:pushservice 进程组件）
                    "com.bytedance.push", "com.bytedance.common.process.service.CrossProcessServiceForPush",
                    "com.bytedance.common.process.service.CrossProcessServiceForPushService",
                    "com.bytedance.common.process.service.CrossProcessServiceForSmp",
                    "com.bytedance.common.wschannel.server.WsChannelService",
                    "com.matrix.MatrixPassThroughMessageService", "NotifyService",
                    "RedBadgePushProcessService", "HandoffSurfaceExportService", "VvPushExtensionService",
                    "PreWarmService", "CrossoverService",
                    // 联盟通道 / 混淆推送命名空间（:smp，最激进）
                    "com.a.a.XmFgService", "com.a.b.SmpReceiver", "com.a.d.Dp",
                    "SmpPushMessageHandler", "SmpMessageHandleService",
                    "SmpCompatibleDataMessageCallbackService", "SmpDataMessageCallbackService",
                    "HwSmartFenceService", "DepthsMainProcessWarmupService",
                    // 推送信号 / 拉活 Receiver
                    "SmpSignalReceiver", "AndroidRTimeReceiver", "DpSignalReceiver", "DpReceiver"
            )
            .idle(
                    // 日志 / 统计 / 内存后台（不含 wschannel client：IM/直播长连接核心）
                    "com.bytedance.memory.upload.MemoryUploadService",
                    "com.ss.android.message.log.LogService", "LogServiceInPushProcess",
                    "AnalyticsService", "com.alibaba.analytics"
            )
            .unused(
                    // 桌面 widget 禁用（App 层第二道闸，主力在 system_server）
                    "AppWidgetProvider", "widgetprovider", "MiuiWidget", "Series2x2MiuiProvider"
            )
            .defer()    // 无已验证需延迟补发的组件
            .never(
                    // 阅读核心
                    "ReaderActivity", "SimpleReaderActivity", "BookDetailActivity", "reader.",
                    "Bookshelf", "BookCategory", "Chapter", "ReadPage",
                    // 短剧 / 视频核心
                    "ShortSeries", "SeriesDetail", "SeriesActivity", "PolarisMultiTab", "VideoAlbumDetail",
                    "ShortSeriesDetail", "ShortSeriesRanking", "SeriesResumeNotificationClickActivity",
                    // 听书 / 漫画
                    "AudioPlay", "AudioDetail", "ComicActivity", "ComicDetail", "ComicList",
                    // 登录 / 账号 / 支付
                    "LoginActivity", "HalfScreenLogin", "SeventyPercentScreenLogin", "Register",
                    "AccountAndSafe", "AccountPrivacy", "CJPay", "ttcjpay", "WXEntryActivity",
                    "Alipay", "DyPay", "UnionPay", "Cashier", "Payment", "PayActivity", "PayFullActivity",
                    "wxapi", "bdopen", "BindMobile",
                    // IM / 社交 / 消息
                    "IMChat", "IMConversation", "MessageCenter", "Social", "Community", "UgcPost",
                    // 搜索 / 主入口 / 分类
                    "Search", "MainFragmentActivity", "Splash", "SafeModeActivity",
                    // 青少年 / 隐私 / 权限 / 设置
                    "TeenMode", "Privacy", "Permission", "Settings", "About",
                    // 小游戏 / 小程序 / 渲染沙箱 / 初始化
                    "miniapp", "minigame", "sandboxed", "privileged_process", "gpu_process", "unity3d",
                    "androidx.startup", "Initializer", "ContentProvider", "FileProvider", "DexOpt",
                    // 下载管理（用户主动）
                    "DownloadManagementActivity", "DownloadMgrActivity"
            )
            .defaults(true, true, true)  // 最激进：push/idle/unused 全开
            .protectionMs(12000)
            .build();

    // 必须在 JD / ALIPAY / DINGTALK / AMAP / MEITUAN / DOUYIN / HONGGUO 之后声明：Java 按源码顺序初始化静态字段，
    // build() 依赖这些常量已构建完成，否则读到 null（0.5.0 曾因此 NPE 全量失效）。
    private static final Map<String, TargetConfig> BY_PACKAGE = build();
}
