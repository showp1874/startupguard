package com.startupguard;

import android.app.Activity;
import android.graphics.Typeface;
import android.os.Bundle;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/**Read-only info screen. Test build has no cross-process config switch.*/
public class SettingsActivity extends Activity {

    private LinearLayout root;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setTitle("StartupGuard 0.4.1-docfix");

        ScrollView scroll = new ScrollView(this);
        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(16);
        root.setPadding(pad, pad, pad, pad);
        scroll.addView(root);
        setContentView(scroll);

        add("目标应用", Rules.TARGET + "  (LSPosed 作用域只需勾选京东)");
        add("策略（激进版）", "三态决策：推送、纯后台、manto 小程序与桌面组件直接拦截不补发；"
                + "dong 沙箱/Tinker 补丁/安全组件延后 " + Rules.PROTECTION_MS + "ms 后补发；"
                + "用户点击触发立即放行。");
        add("默认关闭推送", "小米/华为/荣耀/OPPO/vivo/魅族 + 京东长链 + AGConnect 共约 38 个组件，"
                + "默认拦截，通知将不再弹出（可在 SharedPreferences 把 block_push 设为 false 恢复）。");
        add("拦截纯后台", "崩溃上报 / 内存分析 / 日志组件默认拦截（block_idle 可关闭）。");
        add("默认关闭小程序/桌面组件", "manto 小程序与桌面小组件相关服务/广播默认拦截、不补发"
                + "（block_unused=false 可恢复）。用户主动点击触发仍放行。");
        add("不会拦截", "主进程、Activity 启动、ContentProvider（只计时）、登录/支付、"
                + "SafeMode 修复、前台服务、用户点击触发的调用。");
        add("已知边界", "实测 0.4.0 BLOCK WidgetProcessReceiver 后，widgetProcess 已不再创建；"
                + "仍可能有系统 caller 直接拉起的组件绕过 App 侧 hook。"
                + "本模块不会 hook system_server，避免进程创建返回值被破坏导致系统崩溃。");
        add("回滚", "模块 hook 连续异常 3 次后自动关闭延迟逻辑；正常启动一次衰减一次计数。");
        add("验证日志", "adb logcat -s " + Rules.TAG);
        add("实测基线", "京东 16.2.50 冷启动 TotalTime 6 次中位数 846ms；"
                + "主进程 922ms、widgetProcess 4367ms、jdpush 5560ms、mantoProcess 7951ms。");
        add("提示", "这是测试版：Provider 只计时不拦截；三个开关（block_push/block_idle/block_unused）"
                + "默认全开，改 SharedPreferences 后重启京东生效。");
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
