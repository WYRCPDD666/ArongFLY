package ru.alikdrone.hub;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.os.Bundle;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.accessibilityservice.AccessibilityServiceInfo;
import android.view.accessibility.AccessibilityManager;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.List;

/**
 * Setup screen for the generic, user-positioned virtual controls.  This is
 * opened from the Hub main screen.
 */
public final class ControllerMapActivity extends Activity {
    private TextView mStatus;
    private Button mToggle;
    private Button mEdit;
    private CheckBox mShowQuickToggle;
    private boolean mRefreshing;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundResource(R.drawable.screen_background);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(26), dp(20), dp(26), dp(24));
        scroll.addView(root);

        TextView title = new TextView(this);
        title.setText("TKPL2 屏幕映射");
        title.setTextColor(Color.parseColor("#F8FAFC"));
        title.setTextSize(27f);
        title.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        root.addView(title);

        TextView intro = new TextView(this);
        intro.setText("把遥控器的摇杆和按键映射成屏幕上的虚拟摇杆/按键。"
                + "虚拟按键的位置可以拖动；正常映射时，在虚拟按键所在位置向下层 App 注入触摸。"
                + "按住按键时触摸会持续保持，摇杆也会持续拖动，不会自动中断。");
        intro.setTextColor(Color.parseColor("#CBD5E1"));
        intro.setTextSize(15f);
        intro.setPadding(0, dp(8), 0, dp(16));
        root.addView(intro);

        mStatus = new TextView(this);
        mStatus.setTextColor(Color.parseColor("#7DD3FC"));
        mStatus.setTextSize(16f);
        mStatus.setPadding(0, 0, 0, dp(14));
        root.addView(mStatus);

        Button settings = new Button(this);
        settings.setText("打开无障碍设置");
        settings.setAllCaps(false);
        settings.setOnClickListener(v -> startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)));
        root.addView(settings, buttonParams());

        mToggle = new Button(this);
        mToggle.setAllCaps(false);
        mToggle.setOnClickListener(v -> toggleMapping());
        root.addView(mToggle, buttonParams());

        mShowQuickToggle = new CheckBox(this);
        mShowQuickToggle.setText("显示悬浮开关（映射：开/关 / 关闭）");
        mShowQuickToggle.setTextColor(Color.parseColor("#CBD5E1"));
        mShowQuickToggle.setTextSize(15f);
        mShowQuickToggle.setPadding(dp(6), dp(6), dp(6), dp(6));
        mShowQuickToggle.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (mRefreshing) return;
            getSharedPreferences(ControllerMapService.PREFS, MODE_PRIVATE)
                    .edit()
                    .putBoolean(ControllerMapService.KEY_SHOW_QUICK_TOGGLE, isChecked)
                    .apply();
            sendBroadcast(new Intent(ControllerMapService.ACTION_RELOAD)
                    .setPackage(getPackageName()));
        });
        root.addView(mShowQuickToggle);

        mEdit = new Button(this);
        mEdit.setText("编辑虚拟按键");
        mEdit.setAllCaps(false);
        mEdit.setOnClickListener(v -> enterEdit());
        root.addView(mEdit, buttonParams());

        Button signal = new Button(this);
        signal.setText("信号与灵敏度");
        signal.setAllCaps(false);
        signal.setOnClickListener(v -> startActivity(
                new Intent(this, ControllerSettingsActivity.class)));
        root.addView(signal, buttonParams());

        Button sizeAndRange = new Button(this);
        sizeAndRange.setText("按键大小 / 摇杆范围");
        sizeAndRange.setAllCaps(false);
        sizeAndRange.setOnClickListener(v -> startActivity(
                new Intent(this, ControllerSettingsActivity.class)
                        .putExtra(ControllerSettingsActivity.EXTRA_SECTION, "size")));
        root.addView(sizeAndRange, buttonParams());

        Button reset = new Button(this);
        reset.setText("重置虚拟按键位置");
        reset.setAllCaps(false);
        reset.setOnClickListener(v -> resetLayout());
        root.addView(reset, buttonParams());

        Button back = new Button(this);
        back.setText("返回");
        back.setAllCaps(false);
        back.setOnClickListener(v -> finish());
        root.addView(back, buttonParams());

        TextView help = new TextView(this);
        help.setText("使用步骤：\n"
                + "1. 打开无障碍设置，启用“TKPL2 屏幕映射”。\n"
                + "2. 点“启用映射”。\n"
                + "3. 打开要控制的 App。\n"
                + "4. 点左上角悬浮按钮“编辑”，拖动摇杆和按键到目标位置，然后点“完成”。\n"
                + "5. 之后按遥控器按键或推摇杆，程序会在对应虚拟按键位置向下层 App 注入触摸。\n"
                + "6. 左上角“映射：开/关”可随时开关映射；“关闭”会同时关闭映射并隐藏所有悬浮窗。"
                + "需要悬浮窗时，回到本页勾选“显示悬浮开关”，再按需启用映射。\n\n"
                + "编辑状态下触摸由虚拟按键层接收，不会向下层 App 注入。"
                + "映射模式下这层只负责显示、不拦截触摸。");
        help.setTextColor(Color.parseColor("#94A3B8"));
        help.setTextSize(14f);
        help.setLineSpacing(dp(4), 1f);
        help.setPadding(0, dp(18), 0, 0);
        root.addView(help);

        setContentView(scroll);
    }

    @Override
    protected void onResume() {
        super.onResume();
        refresh();
    }

    private LinearLayout.LayoutParams buttonParams() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(50));
        lp.topMargin = dp(8);
        return lp;
    }

    private void refresh() {
        boolean accessibility = isAccessibilityServiceEnabled();
        boolean enabled = getSharedPreferences(ControllerMapService.PREFS, MODE_PRIVATE)
                .getBoolean(ControllerMapService.KEY_ENABLED, false);
        String status;
        if (!accessibility) {
            status = "无障碍服务：未开启";
        } else if (enabled) {
            status = "无障碍服务：已开启　映射：运行中";
        } else {
            status = "无障碍服务：已开启　映射：已停止";
        }
        mStatus.setText(status);
        mToggle.setText(enabled ? "停用映射" : "启用映射");
        mRefreshing = true;
        mShowQuickToggle.setChecked(getSharedPreferences(ControllerMapService.PREFS, MODE_PRIVATE)
                .getBoolean(ControllerMapService.KEY_SHOW_QUICK_TOGGLE, true));
        mRefreshing = false;
        mEdit.setEnabled(accessibility && enabled);
    }

    private void toggleMapping() {
        SharedPreferences prefs = getSharedPreferences(ControllerMapService.PREFS, MODE_PRIVATE);
        boolean enabled = !prefs.getBoolean(ControllerMapService.KEY_ENABLED, false);
        prefs.edit().putBoolean(ControllerMapService.KEY_ENABLED, enabled).apply();
        sendBroadcast(new Intent(ControllerMapService.ACTION_RELOAD).setPackage(getPackageName()));
        if (enabled && !isAccessibilityServiceEnabled()) {
            Toast.makeText(this, "映射已启用；请先打开无障碍设置并启用“TKPL2 屏幕映射”",
                    Toast.LENGTH_LONG).show();
        }
        refresh();
    }

    private void enterEdit() {
        if (!isAccessibilityServiceEnabled()) {
            Toast.makeText(this, "请先开启无障碍服务", Toast.LENGTH_SHORT).show();
            return;
        }
        if (!getSharedPreferences(ControllerMapService.PREFS, MODE_PRIVATE)
                .getBoolean(ControllerMapService.KEY_ENABLED, false)) {
            Toast.makeText(this, "请先启用映射", Toast.LENGTH_SHORT).show();
            return;
        }
        sendBroadcast(new Intent(ControllerMapService.ACTION_ENTER_EDIT).setPackage(getPackageName()));
        Toast.makeText(this, "已进入编辑；在悬浮层拖动虚拟按键，完成后点“完成”",
                Toast.LENGTH_LONG).show();
    }

    private void resetLayout() {
        SharedPreferences prefs = getSharedPreferences(ControllerMapService.PREFS, MODE_PRIVATE);
        SharedPreferences.Editor editor = prefs.edit();
        for (String key : new java.util.ArrayList<>(prefs.getAll().keySet())) {
            if (key.startsWith("pos_")) editor.remove(key);
        }
        editor.apply();
        sendBroadcast(new Intent(ControllerMapService.ACTION_RESET_LAYOUT).setPackage(getPackageName()));
        Toast.makeText(this, "已重置虚拟按键位置", Toast.LENGTH_SHORT).show();
        refresh();
    }

    private boolean isAccessibilityServiceEnabled() {
        AccessibilityManager manager = (AccessibilityManager) getSystemService(ACCESSIBILITY_SERVICE);
        if (manager == null || !manager.isEnabled()) return false;
        List<AccessibilityServiceInfo> services =
                manager.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK);
        if (services == null) return false;
        for (AccessibilityServiceInfo info : services) {
            if (info.getResolveInfo() == null || info.getResolveInfo().serviceInfo == null) continue;
            android.content.pm.ServiceInfo serviceInfo = info.getResolveInfo().serviceInfo;
            if (getPackageName().equals(serviceInfo.packageName)
                    && serviceInfo.name != null
                    && serviceInfo.name.endsWith("ControllerMapService")) {
                return true;
            }
        }
        return false;
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
