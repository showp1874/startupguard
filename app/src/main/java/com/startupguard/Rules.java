package com.startupguard;

import android.content.ComponentName;
import android.content.Intent;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

/**
 * Static rule set. Values come from the 2026-12-12/13 measurements on
 * com.jingdong.app.mall 16.2.50 (versionCode 103168):
 *
 *   main process         922 ms
 *   :widgetProcess      4367 ms  (caller=android, MediaService)
 *   :jdpush             5560 ms  (main -> PushLongLinkService)
 *   :mantoProcess       7951 ms  (main -> MantoMPReceiverSingleProcess)
 *
 * Killing those three processes after first frame caused no FATAL/ANR and
 * the home page stayed usable, so they are safe to defer. Nothing here
 * blocks Activity starts, Providers, login, payment or user-clicked work.
 */
public final class Rules {

    public static final String TAG = "StartupGuard";
    public static final String TARGET = "com.jingdong.app.mall";
    public static final String PREFS = "startupguard_prefs";
    public static final String KEY_FAILS = "fail_count";
    public static final int MAX_FAILS = 3;

    /**保护窗口：覆盖实测最晚的 mantoProcess 7.951s，留余量到 12s。*/
    public static final int PROTECTION_MS = 12000;

    /**
     * 组件关键词来自京东 AndroidManifest 的进程声明。
     * 注意：widgetProcess 的 MediaService 是系统拉起的，App 侧 hook 未必能拦到；
     * 这里仍列出，能拦则拦，拦不到不会造成异常。
     */
    private static final String[] DEFER_KEYWORDS = {
            // :jdpush
            "bundle.longlink.ipc.PushLongLinkService",
            "jingdong.jdpush_new.JDSPushService",
            "com.xiaomi.push.service.XMPushService",
            "com.xiaomi.push.service.XMJobService",
            "com.xiaomi.push.service.receivers.PingReceiver",
            "jingdong.jdpush_new.receiver.AlarmReceiver",
            "jingdong.mall.smart.HWFenceService",
            // :mantoProcess
            "MantoMPReceiverSingleProcess",
            "BackgroundAudioServiceSingleProcess",
            "MantoActivitySingleProcess",
            // :widgetProcess
            "bundle.jdattract.service.MediaService",
            "bundle.jdattract.tileService.JdTile",
            "nova.home.service.AuthService",
            "jdattract.widget.broadcast.StartPushReceiver",
            "common.jdattract.broadcast.WidgetProcessReceiver"
    };

    private static final Set<String> KEYWORD_SET =
            new HashSet<>(Arrays.asList(DEFER_KEYWORDS));

    private static final String[] NEVER_DEFER = {
            "MainFrameActivity",
            "SafeModeFixActivity",
            "TinkerPatchService",
            "RecoverActivity",
            "LoginActivity",
            "Pay"
    };

    private Rules() {
    }

    /**只处理京东自身、且命中延迟清单的显式组件；隐式 Intent 一律放行。*/
    static boolean shouldDefer(Intent intent) {
        if (intent == null) {
            return false;
        }
        ComponentName cn = intent.getComponent();
        if (cn == null) {
            return false;
        }
        String cls = cn.getClassName();
        if (cls == null || cls.isEmpty()) {
            return false;
        }
        String pkg = cn.getPackageName();
        if (pkg != null && !TARGET.equals(pkg) && !pkg.startsWith(TARGET)) {
            return false;
        }
        for (String never : NEVER_DEFER) {
            if (cls.contains(never)) {
                return false;
            }
        }
        for (String keyword : KEYWORD_SET) {
            if (cls.contains(keyword)) {
                return true;
            }
        }
        return false;
    }

    /**用户主动点击触发的调用立即放行，不进入延迟队列。*/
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
        ComponentName cn = intent.getComponent();
        if (cn == null) {
            return "<implicit>";
        }
        String cls = cn.getClassName();
        int dot = cls.lastIndexOf('.');
        return dot >= 0 && dot < cls.length() - 1 ? cls.substring(dot + 1) : cls;
    }
}
