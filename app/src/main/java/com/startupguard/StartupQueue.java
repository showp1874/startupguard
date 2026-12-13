package com.startupguard;

import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import de.robv.android.xposed.XposedBridge;

/**延迟队列：只保存 Intent，到保护窗口结束后用同一个 Context 重新发起。*/
public final class StartupQueue {

    static final int START_SERVICE = 1;
    static final int START_FOREGROUND_SERVICE = 2;
    static final int SEND_BROADCAST = 3;

    private static final StartupQueue INSTANCE = new StartupQueue();

    private final Handler main = new Handler(Looper.getMainLooper());
    private final Map<String, Task> pending =
            Collections.synchronizedMap(new LinkedHashMap<String, Task>());
    private final Set<String> bypass =
            Collections.newSetFromMap(new ConcurrentHashMap<String, Boolean>());

    private long protectionUntil;
    private volatile boolean disabled;
    private volatile boolean protectionScheduled;
    private int deferred;
    private int flushed;
    private int released;
    private int blocked;

    private StartupQueue() {
    }

    static StartupQueue get() {
        return INSTANCE;
    }

    /**在 Application.onCreate 后调用；京东会多次调用 Application.onCreate，需去重。*/
    boolean startProtection(final int windowMs) {
        if (protectionScheduled) {
            return false;
        }
        protectionScheduled = true;
        protectionUntil = System.currentTimeMillis() + windowMs;
        main.postDelayed(new Runnable() {
            @Override
            public void run() {
                flush();
                if (deferred > 0) {
                    XposedBridge.log(Rules.TAG + " protection window ended, deferred="
                            + deferred + " flushed=" + flushed + " released=" + released);
                }
            }
        }, windowMs);
        return true;
    }

    void setDisabled(boolean value) {
        disabled = value;
    }

    boolean isDisabled() {
        return disabled;
    }

    void countBlocked(Intent intent) {
        blocked++;
        XposedBridge.log(Rules.TAG + " BLOCK " + Rules.shortName(intent)
                + " (total blocked=" + blocked + ")");
    }

    /**
     * @return true 表示调用方应当跳过原始方法；false 表示放行。
     */
    boolean enqueue(Object context, Intent intent, int action) {
        if (disabled || context == null || intent == null) {
            released++;
            return false;
        }
        if (System.currentTimeMillis() >= protectionUntil) {
            released++;
            return false;
        }
        if (Rules.isUserTriggered()) {
            released++;
            return false;
        }
        String key = System.identityHashCode(intent) + ":" + action;
        if (bypass.remove(key)) {
            // 这是我们自己重放的调用，不能再拦一次
            released++;
            return false;
        }
        Task task = new Task(context, intent, action, key);
        pending.put(key, task);
        deferred++;
        XposedBridge.log(Rules.TAG + " DEFER " + Rules.shortName(intent)
                + " action=" + action + " queue=" + pending.size());
        return true;
    }

    private void flush() {
        List<Task> tasks;
        synchronized (pending) {
            tasks = new ArrayList<>(pending.values());
            pending.clear();
        }
        for (Task t : tasks) {
            bypass.add(t.key);
            boolean ok = replay(t);
            if (!ok) {
                bypass.remove(t.key);
            } else {
                flushed++;
            }
        }
    }

    private boolean replay(Task t) {
        Context ctx = (Context) t.context;
        try {
            switch (t.action) {
                case START_SERVICE:
                    ctx.startService(t.intent);
                    break;
                case START_FOREGROUND_SERVICE:
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                        ctx.startForegroundService(t.intent);
                    } else {
                        ctx.startService(t.intent);
                    }
                    break;
                case SEND_BROADCAST:
                    ctx.sendBroadcast(t.intent);
                    break;
                default:
                    return false;
            }
            XposedBridge.log(Rules.TAG + " replayed " + Rules.shortName(t.intent));
            return true;
        } catch (Throwable e) {
            XposedBridge.log(Rules.TAG + " replay failed " + Rules.shortName(t.intent)
                    + " : " + e);
            return false;
        }
    }

    String stats() {
        return "deferred=" + deferred + " replayed=" + flushed
                + " released=" + released + " blocked=" + blocked + " pending=" + pending.size();
    }

    private static final class Task {
        final Object context;
        final Intent intent;
        final int action;
        final String key;

        Task(Object context, Intent intent, int action, String key) {
            this.context = context;
            this.intent = intent;
            this.action = action;
            this.key = key;
        }
    }
}
