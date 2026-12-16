package com.startupguard;

import android.content.ComponentName;
import android.content.Intent;

import java.util.Locale;

/**
 * system_server 层广播拦截：hook ActivityManagerService.broadcastIntent，
 * 阻断“外部/system 投递给目标 App 静态 Receiver 的非必要推送/拉活广播”。
 *
 * 设计红线（与 App 进程内 hook 的区别）：
 *  - 这里跑在 system_server（uid 1000），任何异常都可能影响整机，故全程 fail-open：
 *    所有反射/类型转换都包在 try-catch 里，出错一律放行（不阻断）。
 *  - 只做 BLOCK 一档，没有 DEFER / 延迟补发（system_server 层不做补发）。
 *  - 使用“明确清单 + 强制放行清单”双重约束，默认放行；只拦截实测确认的
 *    推送 / 拉活 / 日志统计静态 Receiver，绝不碰桌面小组件、系统广播、用户交互组件。
 *  - 目标仅限五个受管 App 的包名命名空间，外部包广播一律放行。
 */
final class SystemServerGuard {

    /**受管目标包名前缀：只有 component 落在这五个命名空间才进入判定。*/
    private static final String[] TARGET_PACKAGES = {
            "com.jingdong.app.mall",
            "com.jingdong.common",
            "com.jingdong.jdpush",
            "com.jingdong.jd.lib.push",
            "com.jingdong.manto",
            "com.eg.android.AlipayGphone",
            "com.alipay.",
            "com.alibaba.android.rimet",
            "com.alibaba.alimei",
            "com.alibaba.laiwang",
            "com.autonavi.",
            "com.taobao.accs",
            "com.taobao.agoo",
            "com.sankuai.",
            "com.meituan.",
            "com.dianping.",
            // 抖音（41.6.0）：主包 + 字节命名空间（47/49 桌面 widget 在此，加后即受通用 widget 禁用）
            "com.ss.android.ugc.aweme",
            "com.bytedance.",
            "com.example.ug.explore",   // 抖音内置智能卡片 WidgetRefreshReceiver
            // 红果短剧（7.4.9.32）：主包名 com.phoenix.read（ComponentName.getPackageName 返回主包名），
            //   组件类名虽在 com.dragon.read.*，但显式广播的 pkg 是主包名，故必须加此项系统层才拦得到。
            "com.phoenix.read"
    };

    /**
     * 明确 BLOCK 的静态 Receiver 类名片段（对 component className 做 contains，大小写不敏感）。
     * 来源：五个目标 manifest 的 <receiver> 实测清单，只挑推送/拉活/日志统计类，
     * 排除所有 WidgetProvider / 用户交互 / 系统功能组件。
     */
    private static final String[] BLOCK_CLASS_TOKENS = {
            // 京东：预加载拉活 + 推送
            "mantompreceiver",
            "absreceiver",
            "jdattractguidereceiver",
            "widgetprocessreceiver",
            "startpushreceiver",
            "installreceiver",
            "jdpush_new",
            "pushmessagereceiver",
            "pushlogreceiver",
            "mainprocreceiver",
            "alarmreceiver",
            "messageCenterReceiver",
            "mipush",
            "mzpush",
            "pushmsgreceiver",
            "pushreceiver",
            // 支付宝：推送 / 日志监控 / 保活
            "clientmonitorwakeupreceiver",
            "logreceiverintoolsprocess",
            "broadcastactionreceiver",
            "jobtriggerreceiver",
            "pushdirectreceiverforpush",
            "pushintelligentmsgreceiver",
            "pushintelligentlocalreceiver",
            "pushintelligencemessagereceiver",
            "liteProcessBootReceiver",
            "pingreceiver",
            "notificationclickreceiver",
            // 钉钉：营销推送 / 厂商推送
            "easpushbroadcastreceiver",
            "meizupushreceiver",
            "innerbeaconreceiver",
            "startupbroadcastreceiver",
            // 高德：唤醒 / 阿里推送通道
            "wakeupreceiver",
            "servicereceiver",
            "agoocommondreceiver",
            // 美团/大众点评：厂商推送 + hades 自启 + dpmtpush 拉活
            "mipushmessagereceiver",
            "pinbootreceiver",
            "pushstartreceiver",
            "pushwakeupjob",
            "novelpushreceiver",
            "mzpushreceiver_decorated",
            // 抖音（41.6.0）：自有推送/拉活/信号 Receiver（实测 douyin_components.json）
            "keeppushlaunchservice",
            "backgroundpushservice",
            "backgroundpushv2service",
            "restartapplicationservice",
            "restartapplicationv2service",
            "smpsignalreceiver",
            "androidrtimereceiver",
            "dpsignalreceiver",
            "dpreceiver",
            "smpreceiver",
            "handoffclientservice",
            "depthsmainprocesswarmupservice",
            // 红果（7.4.9.32）：与抖音同源字节推送 + com.a.a/b/d 混淆 + 厂商通道 Receiver
            //   （实测 hongguo_components.json，已排除桌面 widget / 通知删除 / 包替换等非推送组件）
            "xmfgservice",              // com.a.a.XmFgService21/22/23（:smp 混淆推送）
            "smpcompatibledatamessagecallback", // SmpCompatibleDataMessageCallbackService
            "smpdatamessagecallback",   // SmpDataMessageCallbackService
            "honormessagelistener",     // HonorMessageListenerService
            "matrixpassthrough",        // MatrixPassThroughMessageService（推送透传）
            "prewarmservice",           // PreWarmService（预热拉活）
            "handoffsurfaceexport",     // HandoffSurfaceExportService
            "vvpushextension",          // VvPushExtensionService
            // 通用日志/监控 Receiver
            "logreceiver",
            "clientmonitor"
    };

    /**强制放行：这些即便命中上面的 token 也不能拦（widget / 系统 / 用户交互）。*/
    private static final String[] FORCE_ALLOW_TOKENS = {
            "widgetprovider",
            "appwidget",
            "profileinstaller",
            "shortcut",
            "voipcall",
            "medabutton",
            "mediabutton",
            "phonestate",
            "bluetooth",
            "certpay",
            "cashier",
            "scanface",
            "voicehelper",
            "accountprovider"
    };

    /**
     * 桌面 widget 禁用（用户 2026-12-15 明确要求五个目标全部“禁用桌面 widget，只保留最基础功能”）。
     * 放在 FORCE_ALLOW 之前判定，覆盖全局的 widgetprovider/appwidget 白名单。
     *
     * 精确判据（实测五目标 manifest，零误伤零漏拦）：
     *  - 命中 action 含 "appwidget.action"（AppWidgetManager 刷新广播，桌面组件的绝对特征）；
     *  - 或命中类名含 "widgetprovider"（AppWidgetProvider 子类）。
     * 不用裸 "widget" token：会误伤下列非桌面 widget 的基础功能组件，故必须精确。
     */
    private static final String[] WIDGET_ACTION_TOKENS = {
            "appwidget.action",
            "try.widget.action"   // 抖音内置智能卡片 WidgetRefreshReceiver 的刷新 action
    };
    private static final String[] WIDGET_CLASS_TOKENS = {
            "widgetprovider",
            "miuirefresh"   // 红果 ShortDramaMiuiRefreshReceiver：短剧桌面 widget 刷新，action 为空靠类名识别
    };
    /**
     * 桌面 widget 禁用时的例外放行：这些组件名/action 含 appwidget.widget 字样，
     * 但不是桌面小组件刷新，而是用户交互或 JS 桥接，属“最基础功能”，必须保留。
     * 实测来源：支付宝 WidgetJSAddReceiver(com.alipay.widget.js.add)、
     * 钉钉 AppWidgetPinReceiver(pinwidget 添加桌面)、AppWidgetInterceptBroadcast(点击启动)。
     */
    private static final String[] WIDGET_KEEP_TOKENS = {
            "widgetjsadd",
            "appwidgetintercept",
            "appwidgetpin",
            "widgetprocess",     // 京东 WidgetProcessReceiver：拉活组件，由 BLOCK_CLASS_TOKENS 单独管
            "widgetinstall"      // 京东 WidgetInstallReceiver：widget 安装回调，非桌面刷新
    };

    private SystemServerGuard() {
    }

    /**
     * 判定一条广播是否应 BLOCK。
     *
     * @param action       Intent action
     * @param componentCls 显式 component 的类名（隐式广播为 null）
     * @param componentPkg 显式 component 的包名（隐式广播为 null）
     * @return true=阻断广播投递；false=放行
     */
    static boolean shouldBlock(String action, String componentCls, String componentPkg) {
        try {
            String cls = lower(componentCls);
            String pkg = lower(componentPkg);
            String act = lower(action);

            // 1) 目标限定：显式 component 必须落在受管包命名空间；隐式广播默认放行。
            //    对少数隐式推送广播，仅当 action 明确落在已知推送 action 时才继续。
            if (cls != null && !cls.isEmpty()) {
                if (!inTargetPackage(cls, pkg)) {
                    return false;
                }
            } else {
                if (!isKnownPushAction(act)) {
                    return false;
                }
            }

            String key = cls != null && !cls.isEmpty() ? cls : (act == null ? "" : act);

            // 2) 五目标桌面 widget 禁用：显式 component 命中桌面 widget 特征才拦。
            //    必须放在 FORCE_ALLOW 之前，否则会被全局的 widgetprovider/appwidget 白名单放行。
            //    精确判据：action 含 appwidget.action 或类名含 widgetprovider；
            //    WIDGET_KEEP_TOKENS 里的用户交互/JS 桥接组件例外放行（不属桌面 widget 刷新）。
            if (cls != null && !cls.isEmpty()
                    && inTargetPackage(cls, pkg)
                    && !containsAny(cls, WIDGET_KEEP_TOKENS)
                    && !containsAny(act, WIDGET_KEEP_TOKENS)
                    && (containsAny(act, WIDGET_ACTION_TOKENS)
                        || containsAny(cls, WIDGET_CLASS_TOKENS))) {
                return true;
            }

            // 3) 强制放行优先。
            if (containsAny(key, FORCE_ALLOW_TOKENS)) {
                return false;
            }

            // 4) 明确清单命中才 BLOCK。
            return containsAny(key, BLOCK_CLASS_TOKENS);
        } catch (Throwable t) {
            // system_server 内绝不因我们的逻辑抛异常影响系统：fail-open。
            return false;
        }
    }

    private static boolean inTargetPackage(String cls, String pkg) {
        String scope = (pkg != null && !pkg.isEmpty()) ? pkg : cls;
        for (String p : TARGET_PACKAGES) {
            if (scope.startsWith(lower(p))) {
                return true;
            }
        }
        return false;
    }

    /**已知的需要阻断的推送/保活隐式 action（保守列举，避免误伤系统广播）。*/
    private static boolean isKnownPushAction(String act) {
        if (act == null || act.isEmpty()) {
            return false;
        }
        String[] actions = {
                "com.jingdong.common.jdattract.actionguidewidget",
                "com.jingdong.common.jdattract.action_launch_widget_process",
                "com.jingdong.app.mall.bundle.jdattract.action_jd_attract_start_push",
                "com.huawei.android.push.intent.registration",
                "com.xiaomi.push.ping_timer",
                "com.alipay.push.direct.initial",
                "com.xiaomi.mipush.receive_message",
                "com.meituan.android.hades.action.self.boot"
        };
        for (String a : actions) {
            if (act.equals(a)) {
                return true;
            }
        }
        return false;
    }

    private static boolean containsAny(String value, String[] tokens) {
        if (value == null || value.isEmpty()) {
            return false;
        }
        for (String token : tokens) {
            if (token.contains(" ") || token.isEmpty()) {
                continue; // 跳过占位 token
            }
            if (value.contains(lower(token))) {
                return true;
            }
        }
        return false;
    }

    private static String lower(String s) {
        return s == null ? "" : s.toLowerCase(Locale.ROOT);
    }
}
