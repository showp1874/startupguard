package com.startupguard;

import android.app.Activity;
import android.graphics.Typeface;
import android.os.Bundle;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.Map;

/**Read-only info screen. Test build has no cross-process config switch.*/
public class SettingsActivity extends Activity {

    private LinearLayout root;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setTitle("StartupGuard 0.7.0-dingtalk");

        ScrollView scroll = new ScrollView(this);
        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(16);
        root.setPadding(pad, pad, pad, pad);
        scroll.addView(root);
        setContentView(scroll);

        add("多目标架构", "一个 APK 支持多个 App；每个目标独立规则集/开关/保护窗口。"
                + "LSPosed 作用域勾选下方所有需要生效的包。");
        for (Map.Entry<String, TargetConfig> e : Targets.all().entrySet()) {
            TargetConfig t = e.getValue();
            add("目标：" + t.label, t.packageName
                    + "\n推送规则 " + t.pushSet.size() + " 条 / 后台 " + t.idleSet.size()
                    + " 条 / 未用组件 " + t.unusedSet.size() + " 条 / 延迟 " + t.deferSet.size() + " 条"
                    + "\n白名单 " + t.neverSet.size() + " 条（支付/登录/风控绝对放行）"
                    + "\n保护窗口 " + t.protectionMs + "ms，默认开关 push=" + t.defaultBlockPush
                    + " idle=" + t.defaultBlockIdle + " unused=" + t.defaultBlockUnused
                    + "\n开关存储：" + t.prefsName);
        }
        add("扩展方式", "加新 App 只需在 Targets 注册表 add 一条 TargetConfig，框架代码不动。");
        add("三态策略", "BLOCK=直接拦截不补发；DEFER=保护窗口后补发；"
                + "ALLOW=主进程/Activity/Provider/登录支付/用户点击触发。");
        add("不会拦截", "主进程、Activity 启动、ContentProvider（只计时）、登录/支付/收银台/风控、"
                + "语音播报、计步、SafeMode 修复、用户点击触发的调用。");
        add("已知边界", "有守护机制的子进程须在启动源头 hook 才有效；"
                + "本模块不 hook system_server，避免破坏进程创建返回值导致系统崩溃。");
        add("回滚", "hook 连续异常 3 次自动关闭延迟逻辑（每个目标独立计数，正常启动一次衰减一次）；"
                + "也可把对应 prefs 的 block_push/block_idle/block_unused 设为 false。");
        add("验证日志", "adb logcat | grep " + Rules.TAG);
        add("实测基线", "京东 16.2.50 冷启动中位约 846ms；支付宝 12.12.62.8000 中位约 563ms；"
                + "钉钉 9.0.17 静态盘点 1129 Activity/131 Service，非必要子进程均在首帧之后，只降后台负载。");
        add("提示", "正式版：Provider 只计时不拦截；改开关后重启对应 App 生效。");
    }

    private void add(String title, String body) {
        TextView tv = new TextView(this);
        tv.setText(title + "\n" + body);
        tv.setTextSize(15);
        tv.setTypeface(null, Typeface.BOLD);
        tv.setPadding(0, dp(10), 0, dp(10));
        root.addView(tv);
    }

    private int dp(int value) {
        return (int) (value * getResources().getDisplayMetrics().density);
    }
}
