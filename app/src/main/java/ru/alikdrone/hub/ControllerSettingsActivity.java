package ru.alikdrone.hub;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

/**
 * Per-control signal and response settings.  All changes are written to the
 * mapping preferences immediately and the accessibility service reloads them
 * without restarting the mapping layer.
 */
public final class ControllerSettingsActivity extends Activity {
    static final String EXTRA_SECTION = "section";
    private static final String[] BUTTON_IDS = {
            "L1", "L2", "L3", "R1", "R2", "R3",
            "C1", "C2", "C3", "RED", "SHUTTER_FULL"
    };
    private static final String[] BUTTON_LABELS = {
            "L1", "L2", "L3", "R1", "R2", "R3",
            "C1", "C2", "C3", "红键", "快门"
    };
    private static final String[] AXIS_KEYS = {
            ControllerMapService.KEY_SENS_LEFT_X,
            ControllerMapService.KEY_SENS_LEFT_Y,
            ControllerMapService.KEY_SENS_RIGHT_X,
            ControllerMapService.KEY_SENS_RIGHT_Y
    };
    private static final String[] AXIS_LABELS = {
            "左摇杆 X 灵敏度", "左摇杆 Y 灵敏度",
            "右摇杆 X 灵敏度", "右摇杆 Y 灵敏度"
    };

    private SharedPreferences mPrefs;
    private LinearLayout mRoot;
    private TextView mRangeSection;
    private TextView mButtonSizeSection;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        mPrefs = getSharedPreferences(ControllerMapService.PREFS, MODE_PRIVATE);
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundResource(R.drawable.screen_background);
        mRoot = new LinearLayout(this);
        mRoot.setOrientation(LinearLayout.VERTICAL);
        mRoot.setPadding(dp(26), dp(20), dp(26), dp(28));
        scroll.addView(mRoot);

        TextView title = new TextView(this);
        title.setText("信号与灵敏度");
        title.setTextColor(Color.parseColor("#F8FAFC"));
        title.setTextSize(27f);
        title.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        mRoot.addView(title);

        TextView intro = new TextView(this);
        intro.setText("在这里单独调整每个摇杆通道和每个按键。修改会保存，返回目标 App 后生效。\n"
                + "摇杆信号：每个摇杆可选“回中不输出”（推杆时输出，往回拉时立即停止，"
                + "回到中心后才能再次触发）或“持续输出信号”（回中时在中心保持触点、信号幅度为 0）。\n"
                + "两个摇杆都选“持续输出信号”后，左右摇杆同时使用不需要中途新增手指，"
                + "不会互相打断；按键与摇杆同时按下仍会有一次极短的手势重建。\n"
                + "摇杆操作范围：调整虚拟摇杆外圈半径，也就是推杆后手指可移动的最大范围。\n"
                + "按键大小：单独调整每个虚拟按键的显示和触摸尺寸。\n"
                + "按键：物理按键是数字开关，没有模拟力度；这里的灵敏度体现为触发延时，"
                + "数值越大越需要按住更久才触发，用于防误触。0 ms 为立即触发。\n"
                + "本页会自动临时隐藏映射悬浮层，返回目标 App 后自动恢复。");
        intro.setTextColor(Color.parseColor("#CBD5E1"));
        intro.setTextSize(14f);
        intro.setPadding(0, dp(8), 0, dp(15));
        mRoot.addView(intro);

        addSection("摇杆信号方式（每个摇杆单独选择）");
        addSignalMode("左摇杆", ControllerMapService.KEY_CENTER_LEFT_STOP);
        addSignalMode("右摇杆", ControllerMapService.KEY_CENTER_RIGHT_STOP);

        addSection("摇杆通道灵敏度（0.00 - 2.00 倍）");
        for (int i = 0; i < AXIS_KEYS.length; i++) {
            addFloatRow(AXIS_LABELS[i], AXIS_KEYS[i], 1f, 0, 200);
        }

        mRangeSection = addSection("摇杆操作范围（0.50 - 2.00 倍）");
        addFloatRow("左摇杆操作范围",
                ControllerMapService.KEY_STICK_RANGE_PREFIX + VirtualControlsView.LEFT_STICK,
                1f, 50, 200);
        addFloatRow("右摇杆操作范围",
                ControllerMapService.KEY_STICK_RANGE_PREFIX + VirtualControlsView.RIGHT_STICK,
                1f, 50, 200);

        mButtonSizeSection = addSection("单个按键大小（0.50 - 2.00 倍）");
        for (int i = 0; i < BUTTON_IDS.length; i++) {
            addFloatRow(BUTTON_LABELS[i] + " 大小",
                    ControllerMapService.KEY_BUTTON_SIZE_PREFIX + BUTTON_IDS[i],
                    1f, 50, 200);
        }

        addSection("单个按键灵敏度 / 触发延时");
        for (int i = 0; i < BUTTON_IDS.length; i++) {
            addButtonDelayRow(BUTTON_LABELS[i], BUTTON_IDS[i]);
        }

        Button defaults = new Button(this);
        defaults.setText("恢复默认设置");
        defaults.setAllCaps(false);
        defaults.setOnClickListener(v -> {
            SharedPreferences.Editor edit = mPrefs.edit();
            edit.putBoolean(ControllerMapService.KEY_CENTER_LEFT_STOP, true);
            edit.putBoolean(ControllerMapService.KEY_CENTER_RIGHT_STOP, true);
            for (String key : AXIS_KEYS) edit.putFloat(key, 1f);
            edit.putFloat(ControllerMapService.KEY_STICK_RANGE_PREFIX
                    + VirtualControlsView.LEFT_STICK, 1f);
            edit.putFloat(ControllerMapService.KEY_STICK_RANGE_PREFIX
                    + VirtualControlsView.RIGHT_STICK, 1f);
            for (String id : BUTTON_IDS) {
                edit.putFloat(ControllerMapService.KEY_BUTTON_SIZE_PREFIX + id, 1f);
                edit.putInt(ControllerMapService.KEY_BUTTON_DELAY_PREFIX + id, 0);
            }
            edit.apply();
            reload();
            recreate();
            Toast.makeText(this, "已恢复默认设置", Toast.LENGTH_SHORT).show();
        });
        mRoot.addView(defaults, buttonParams());

        Button back = new Button(this);
        back.setText("返回");
        back.setAllCaps(false);
        back.setOnClickListener(v -> finish());
        mRoot.addView(back, buttonParams());

        setContentView(scroll);
        if ("size".equals(getIntent().getStringExtra(EXTRA_SECTION))) {
            scroll.post(() -> {
                TextView target = mRangeSection != null ? mRangeSection : mButtonSizeSection;
                if (target != null) scroll.scrollTo(0, target.getTop());
            });
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        sendBroadcast(new Intent(ControllerMapService.ACTION_HIDE_OVERLAY).setPackage(getPackageName()));
    }

    @Override
    protected void onPause() {
        sendBroadcast(new Intent(ControllerMapService.ACTION_SHOW_OVERLAY).setPackage(getPackageName()));
        super.onPause();
    }

    private TextView addSection(String text) {
        TextView section = new TextView(this);
        section.setText(text);
        section.setTextColor(Color.parseColor("#7DD3FC"));
        section.setTextSize(16f);
        section.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        section.setPadding(0, dp(18), 0, dp(4));
        mRoot.addView(section);
        return section;
    }

    private void addSignalMode(String label, String key) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setPadding(0, dp(4), 0, dp(2));

        TextView labelView = new TextView(this);
        labelView.setText(label);
        labelView.setTextColor(Color.parseColor("#E2E8F0"));
        labelView.setTextSize(15f);
        row.addView(labelView);

        RadioGroup group = new RadioGroup(this);
        group.setOrientation(LinearLayout.HORIZONTAL);
        int stopId = View.generateViewId();
        int continuousId = View.generateViewId();

        RadioButton stop = new RadioButton(this);
        stop.setId(stopId);
        stop.setText("回中不输出");
        stop.setTextColor(Color.parseColor("#E2E8F0"));
        stop.setTextSize(14f);
        group.addView(stop);

        RadioButton continuous = new RadioButton(this);
        continuous.setId(continuousId);
        continuous.setText("持续输出信号");
        continuous.setTextColor(Color.parseColor("#E2E8F0"));
        continuous.setTextSize(14f);
        group.addView(continuous);

        group.check(mPrefs.getBoolean(key, true) ? stopId : continuousId);
        group.setOnCheckedChangeListener((radioGroup, checkedId) -> {
            mPrefs.edit().putBoolean(key, checkedId == stopId).apply();
            reload();
        });
        row.addView(group);
        mRoot.addView(row);
    }

    private void addFloatRow(String label, String key, float defaultValue,
                             int minPercent, int maxPercent) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setPadding(0, dp(4), 0, dp(2));

        TextView title = new TextView(this);
        title.setTextColor(Color.parseColor("#E2E8F0"));
        title.setTextSize(14f);
        row.addView(title);

        SeekBar seekBar = new SeekBar(this);
        int span = maxPercent - minPercent;
        seekBar.setMax(span);
        int initial = Math.round(mPrefs.getFloat(key, defaultValue) * 100f) - minPercent;
        seekBar.setProgress(Math.max(0, Math.min(span, initial)));
        row.addView(seekBar);

        Runnable update = () -> {
            float value = (seekBar.getProgress() + minPercent) / 100f;
            title.setText(String.format(java.util.Locale.US, "%s  %.2f", label, value));
        };
        update.run();
        seekBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar bar, int progress, boolean fromUser) {
                if (fromUser) {
                    mPrefs.edit().putFloat(key, (progress + minPercent) / 100f).apply();
                    update.run();
                    reload();
                }
            }
            @Override public void onStartTrackingTouch(SeekBar bar) { }
            @Override public void onStopTrackingTouch(SeekBar bar) { }
        });
        mRoot.addView(row);
    }

    private void addButtonDelayRow(String label, String id) {
        String key = ControllerMapService.KEY_BUTTON_DELAY_PREFIX + id;
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setPadding(0, dp(3), 0, dp(1));

        TextView title = new TextView(this);
        title.setTextColor(Color.parseColor("#E2E8F0"));
        title.setTextSize(14f);
        row.addView(title);

        SeekBar seekBar = new SeekBar(this);
        seekBar.setMax(500);
        seekBar.setProgress(mPrefs.getInt(key, 0));
        row.addView(seekBar);

        Runnable update = () -> title.setText(String.format(
                java.util.Locale.US, "%s 触发延时  %d ms", label, seekBar.getProgress()));
        update.run();
        seekBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar bar, int progress, boolean fromUser) {
                if (fromUser) {
                    mPrefs.edit().putInt(key, progress).apply();
                    update.run();
                    reload();
                }
            }
            @Override public void onStartTrackingTouch(SeekBar bar) { }
            @Override public void onStopTrackingTouch(SeekBar bar) { }
        });
        mRoot.addView(row);
    }

    private void reload() {
        sendBroadcast(new Intent(ControllerMapService.ACTION_RELOAD).setPackage(getPackageName()));
    }

    private LinearLayout.LayoutParams buttonParams() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(50));
        lp.topMargin = dp(8);
        return lp;
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
