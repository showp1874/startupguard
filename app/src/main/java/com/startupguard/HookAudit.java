package com.startupguard;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;

import java.lang.reflect.Method;

/**
 * 审计日志：把「hook 是否装上、拦了什么、目标进程是谁」集中到一处，
 * 让 A/B 前的快速自检只读日志即可完成，不必反复改作用域重启。
 *
 * 设计红线：
 *  - 只写日志，不改任何判定/拦截行为；
 *  - system_server 内所有反射全程 try-catch，失败只写 "?"，绝不抛异常；
 *  - 详细字段只在 debug 构建输出（GuardLog.i），HOOK_READY 摘要 release 也保留。
 */
final class HookAudit {

    private HookAudit() {
    }

    /**目标进程归属：拿不到就写 "?" / -1，不影响判定。*/
    static final class Target {
        final String process;
        final int uid;

        Target(String process, int uid) {
            this.process = process;
            this.uid = uid;
        }
    }

    private static final Target UNKNOWN = new Target("?", -1);

    /**HOOK_READY 摘要（system_server）：release 也保留，一次启动一条。*/
    static void readySystem(boolean callbackFired, long props, boolean capSystem,
                            String amsMethod, int paramCount, int intentIndex,
                            boolean installed, String error) {
        GuardLog.summary(Rules.TAG + " HOOK_READY system_server"
                + " callback=" + callbackFired
                + " props=0x" + Long.toHexString(props)
                + " CAP_SYSTEM=" + capSystem
                + " ams=" + amsMethod + "/" + paramCount
                + " intentIndex=" + intentIndex
                + " installed=" + installed
                + (error == null ? "" : " error=" + error));
    }

    /**HOOK_READY 摘要（App 进程）：release 也保留，每进程一条。*/
    static void readyApp(TargetConfig cfg, String proc, String stages,
                         boolean blockPush, boolean blockIdle, boolean blockUnused) {
        GuardLog.summary(Rules.TAG + "/" + cfg.shortName + " HOOK_READY"
                + " pkg=" + cfg.packageName
                + " proc=" + proc
                + " stages=" + stages
                + " switches=push:" + blockPush
                + ",idle:" + blockIdle
                + ",unused:" + blockUnused
                + " protectionMs=" + cfg.protectionMs);
    }

    /**system_server 拦截详情：debug 输出，含 component 全名与进程归属。*/
    static void blockSystem(Intent intent, String action, String pkg, String cls) {
        Target t = systemTargetOf(pkg);
        GuardLog.i(Rules.TAG + " SYS_BLOCK"
                + " component=" + pkg + "/" + cls
                + " action=" + action
                + " decision=BLOCK"
                + " process=" + t.process
                + " uid=" + (t.uid >= 0 ? String.valueOf(t.uid) : "?"));
    }

    /**App 层拦截详情：debug 输出，含 component 全名、tier、进程归属。*/
    static void blockApp(String tag, Intent intent, int tier, int total, Context ctx) {
        ComponentName cn = intent == null ? null : intent.getComponent();
        String pkg = cn == null ? "?" : cn.getPackageName();
        String cls = cn == null ? "<implicit>" : cn.getClassName();
        Target t = appTargetOf(ctx, cn);
        GuardLog.i(tag + " BLOCK"
                + " component=" + pkg + "/" + cls
                + " action=" + (intent == null ? "?" : intent.getAction())
                + " tier=" + tier
                + " decision=BLOCK"
                + " process=" + t.process
                + " uid=" + (t.uid >= 0 ? String.valueOf(t.uid) : "?")
                + " (total blocked=" + total + ")");
    }

    /**App 进程内查组件归属：公开 API，按 service -> receiver -> application 顺序尝试。*/
    private static Target appTargetOf(Context ctx, ComponentName cn) {
        if (ctx == null || cn == null) {
            return UNKNOWN;
        }
        try {
            PackageManager pm = ctx.getPackageManager();
            int flags = 0;
            try {
                android.content.pm.ServiceInfo si = pm.getServiceInfo(cn, flags);
                if (si != null) {
                    return new Target(si.processName, si.applicationInfo.uid);
                }
            } catch (Throwable ignored) {
                // 不是 service，继续试 receiver
            }
            try {
                android.content.pm.ActivityInfo ai = pm.getReceiverInfo(cn, flags);
                if (ai != null) {
                    return new Target(ai.processName, ai.applicationInfo.uid);
                }
            } catch (Throwable ignored) {
                // 不是 receiver，退到 application
            }
            ApplicationInfo ai = pm.getApplicationInfo(cn.getPackageName(), flags);
            return new Target(ai.processName, ai.uid);
        } catch (Throwable t) {
            return UNKNOWN;
        }
    }

    /**
     * system_server 内查包名归属：反射 AppGlobals.getPackageManager() + IPackageManager。
     * 任何一步失败都返回 UNKNOWN，绝不把异常抛回 system_server。
     */
    private static Target systemTargetOf(String pkg) {
        if (pkg == null || pkg.isEmpty() || !BuildConfig.LOG_ENABLED) {
            return UNKNOWN;
        }
        try {
            Class<?> ag = Class.forName("android.app.AppGlobals");
            Method gpm = ag.getDeclaredMethod("getPackageManager");
            gpm.setAccessible(true);
            Object ipm = gpm.invoke(null);
            if (ipm == null) {
                return UNKNOWN;
            }
            Method getAppInfo = null;
            for (Method m : ipm.getClass().getMethods()) {
                if (!"getApplicationInfo".equals(m.getName()) || m.getParameterCount() != 3) {
                    continue;
                }
                Class<?>[] p = m.getParameterTypes();
                if (String.class.equals(p[0]) && (int.class.equals(p[1]) || long.class.equals(p[1]))) {
                    getAppInfo = m;
                    break;
                }
            }
            if (getAppInfo == null) {
                return UNKNOWN;
            }
            Object ai = int.class.equals(getAppInfo.getParameterTypes()[1])
                    ? getAppInfo.invoke(ipm, pkg, 0, 0)
                    : getAppInfo.invoke(ipm, pkg, 0L, 0);
            if (ai == null) {
                return UNKNOWN;
            }
            String process = (String) ai.getClass().getField("processName").get(ai);
            int uid = ai.getClass().getField("uid").getInt(ai);
            return new Target(process == null ? "?" : process, uid);
        } catch (Throwable t) {
            return UNKNOWN;
        }
    }
}
