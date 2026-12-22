package ru.alikdrone.hub;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.accessibilityservice.GestureDescription.StrokeDescription;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.PointF;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;
import android.widget.Button;

import com.tkpl2.djirc.RcClient;
import com.tkpl2.djirc.RcState;

import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;

/**
 * Reads the TKPL2 controls and turns physical actions into touches at the
 * current positions of the virtual controls.
 *
 * <p>Both buttons and sticks are held as real touch pointers: a pointer is
 * added on the first tick and then continued every 50 ms for as long as the
 * physical control is active.  Buttons are therefore touch-and-hold, not
 * one-shot taps, and joysticks keep a continuous drag.  A pointer is ended
 * only when its physical input is released.
 */
public final class ControllerMapService extends AccessibilityService implements RcClient.Listener {
    private static final String TAG = "AlikDroneMap";
    static final String PREFS = "controller_mapping";
    static final String KEY_ENABLED = "enabled";
    static final String ACTION_RELOAD = "ru.alikdrone.hub.action.MAPPING_RELOAD";
    static final String ACTION_ENTER_EDIT = "ru.alikdrone.hub.action.MAPPING_ENTER_EDIT";
    static final String ACTION_RESET_LAYOUT = "ru.alikdrone.hub.action.MAPPING_RESET_LAYOUT";
    static final String ACTION_HIDE_OVERLAY = "ru.alikdrone.hub.action.MAPPING_HIDE_OVERLAY";
    static final String ACTION_SHOW_OVERLAY = "ru.alikdrone.hub.action.MAPPING_SHOW_OVERLAY";
    static final String ACTION_DEBUG_STICK = "ru.alikdrone.hub.action.MAPPING_DEBUG_STICK";
    static final String KEY_CENTER_LEFT_STOP = "center_left_stop";
    static final String KEY_CENTER_RIGHT_STOP = "center_right_stop";
    static final String KEY_SENS_LEFT_X = "sens_left_x";
    static final String KEY_SENS_LEFT_Y = "sens_left_y";
    static final String KEY_SENS_RIGHT_X = "sens_right_x";
    static final String KEY_SENS_RIGHT_Y = "sens_right_y";
    static final String KEY_BUTTON_DELAY_PREFIX = "button_delay_";
    static final String KEY_BUTTON_SIZE_PREFIX = "button_size_";
    static final String KEY_STICK_RANGE_PREFIX = "stick_range_";
    static final String KEY_SHOW_QUICK_TOGGLE = "show_quick_toggle";
    private static final String POS_PREFIX = "pos_";

    private static final String[] FRONT_IDS = {"C1", "C2", "C3", "RED", "SHUTTER_FULL"};
    private static final RcState.Button[] FRONT_BUTTONS = {
            RcState.Button.C1, RcState.Button.C2, RcState.Button.C3,
            RcState.Button.RED, RcState.Button.SHUTTER_FULL
    };
    private static final long TICK_MS = 50L;
    private static final long STROKE_MS = 100L;
    private static final float DEADZONE = 0.16f;
    private static final float STICK_RETURN_DROP = 0.06f;

    private static final class Pointer {
        final String id;
        final boolean stick;
        PointF target;
        StrokeDescription stroke;
        PointF last;

        Pointer(String id, boolean stick) {
            this.id = id;
            this.stick = stick;
        }
    }

    private final Handler mHandler = new Handler(Looper.getMainLooper());
    private final boolean[] mFrontDown = new boolean[FRONT_IDS.length];
    private final LinkedHashMap<String, Pointer> mPointers = new LinkedHashMap<>();
    private final HashSet<String> mHeldButtons = new HashSet<>();
    private final HashMap<String, Runnable> mPendingPress = new HashMap<>();
    private final HashMap<String, Long> mButtonDelay = new HashMap<>();
    private float mSensLeftX = 1f, mSensLeftY = 1f, mSensRightX = 1f, mSensRightY = 1f;
    private boolean mCenterLeftStop = true, mCenterRightStop = true;
    private final float[] mStickPeak = new float[2];
    private final boolean[] mStickArmed = {true, true};
    private WindowManager mWindowManager;
    private VirtualControlsView mView;
    private Button mEditButton;
    private Button mQuickToggle;
    private WindowManager.LayoutParams mQuickToggleParams;
    private Button mCloseButton;
    private WindowManager.LayoutParams mCloseButtonParams;
    private WindowManager.LayoutParams mViewParams;
    private RcClient mClient;
    private boolean mEnabled;
    private boolean mSuppressed;
    private boolean mEditing;
    private boolean mDestroyed;
    private boolean mViewAdded;
    private boolean mButtonAdded;
    private boolean mQuickToggleAdded;
    private boolean mCloseButtonAdded;
    private boolean mTickScheduled;
    private boolean mRestartGesture;
    private boolean mDebugStickOverride;
    private float mDebugStickX, mDebugStickY;
    private int mDispatchLogCount;
    private final Runnable mDebugStickReset = new Runnable() {
        @Override
        public void run() {
            mDebugStickOverride = false;
            mRestartGesture = true;
            scheduleTick(0L);
        }
    };

    private final Runnable mTick = new Runnable() {
        @Override
        public void run() {
            mTickScheduled = false;
            if (mDestroyed) return;
            if (!mEnabled || mEditing || mView == null) {
                releaseAllPointers(true);
                return;
            }
            dispatchStep();
            if (hasActivePointer()) scheduleTick(TICK_MS);
        }
    };

    private final BroadcastReceiver mReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            String action = intent == null ? null : intent.getAction();
            if (ACTION_RELOAD.equals(action)) {
                applyMappingState();
            } else if (ACTION_ENTER_EDIT.equals(action) && mEnabled && mViewAdded) {
                setEditing(true);
            } else if (ACTION_RESET_LAYOUT.equals(action)) {
                resetLayout();
            } else if (ACTION_HIDE_OVERLAY.equals(action)) {
                setSuppressed(true);
            } else if (ACTION_SHOW_OVERLAY.equals(action)) {
                setSuppressed(false);
            } else if (ACTION_DEBUG_STICK.equals(action) && mEnabled && !mEditing) {
                mDebugStickOverride = true;
                mDebugStickX = intent.getFloatExtra("x", 0f);
                mDebugStickY = intent.getFloatExtra("y", 0f);
                long ms = intent.getLongExtra("ms", 1000L);
                mHandler.removeCallbacks(mDebugStickReset);
                mHandler.postDelayed(mDebugStickReset, Math.max(100L, ms));
                mRestartGesture = true;
                scheduleTick(0L);
            }
        }
    };

    @Override
    public void onServiceConnected() {
        super.onServiceConnected();
        mDestroyed = false;
        Log.d(TAG, "service connected pid=" + android.os.Process.myPid());
        mWindowManager = (WindowManager) getSystemService(WINDOW_SERVICE);
        for (String id : VirtualControlsView.CONTROL_IDS) {
            mPointers.put(id, new Pointer(id,
                    VirtualControlsView.LEFT_STICK.equals(id)
                            || VirtualControlsView.RIGHT_STICK.equals(id)));
        }
        loadSettings();
        IntentFilter filter = new IntentFilter();
        filter.addAction(ACTION_RELOAD);
        filter.addAction(ACTION_ENTER_EDIT);
        filter.addAction(ACTION_RESET_LAYOUT);
        filter.addAction(ACTION_HIDE_OVERLAY);
        filter.addAction(ACTION_SHOW_OVERLAY);
        filter.addAction(ACTION_DEBUG_STICK);
        registerReceiver(mReceiver, filter);
        applyMappingState();
    }

    @Override
    public void onDestroy() {
        // Do not dispatch a release gesture here.  The accessibility client
        // is already going away; a late gesture result would be delivered to
        // a null client and can crash system_server on Android 11.
        mDestroyed = true;
        Log.d(TAG, "service destroyed");
        mHandler.removeCallbacksAndMessages(null);
        stopInput();
        discardAllPointers();
        removeOverlays();
        removeQuickToggle();
        try {
            unregisterReceiver(mReceiver);
        } catch (IllegalArgumentException ignored) {
        }
        super.onDestroy();
    }

    @Override
    public boolean onUnbind(Intent intent) {
        mDestroyed = true;
        Log.d(TAG, "service unbound");
        mHandler.removeCallbacksAndMessages(null);
        stopInput();
        discardAllPointers();
        removeOverlays();
        removeQuickToggle();
        return super.onUnbind(intent);
    }

    private void discardAllPointers() {
        for (Pointer pointer : mPointers.values()) {
            pointer.stroke = null;
            pointer.last = null;
            pointer.target = null;
        }
        mHeldButtons.clear();
        mPendingPress.clear();
        mRestartGesture = false;
        mDebugStickOverride = false;
        mHandler.removeCallbacks(mDebugStickReset);
    }

    private void loadSettings() {
        SharedPreferences prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        mSensLeftX = clamp(prefs.getFloat(KEY_SENS_LEFT_X, 1f), 0f, 2f);
        mSensLeftY = clamp(prefs.getFloat(KEY_SENS_LEFT_Y, 1f), 0f, 2f);
        mSensRightX = clamp(prefs.getFloat(KEY_SENS_RIGHT_X, 1f), 0f, 2f);
        mSensRightY = clamp(prefs.getFloat(KEY_SENS_RIGHT_Y, 1f), 0f, 2f);
        mCenterLeftStop = prefs.getBoolean(KEY_CENTER_LEFT_STOP, true);
        mCenterRightStop = prefs.getBoolean(KEY_CENTER_RIGHT_STOP, true);
        mButtonDelay.clear();
        for (String id : VirtualControlsView.CONTROL_IDS) {
            if (VirtualControlsView.LEFT_STICK.equals(id)
                    || VirtualControlsView.RIGHT_STICK.equals(id)) continue;
            mButtonDelay.put(id, (long) prefs.getInt(KEY_BUTTON_DELAY_PREFIX + id, 0));
        }
    }

    private void applyMappingState() {
        loadSettings();
        SharedPreferences prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        if (prefs.getBoolean(KEY_SHOW_QUICK_TOGGLE, true)) {
            ensureQuickToggle();
            updateQuickToggleLabel();
        } else {
            removeQuickToggle();
        }
        boolean enabled = prefs.getBoolean(KEY_ENABLED, false);
        if (enabled) {
            mEnabled = true;
            if (!mSuppressed) {
                if (!mViewAdded) attachOverlays();
                if (mClient == null) startInput();
            }
        } else {
            mEditing = false;
            releaseAllPointers(true);
            stopInput();
            removeOverlays();
            mEnabled = false;
        }
    }

    private void resetLayout() {
        if (!mEnabled || mSuppressed) return;
        mEditing = false;
        releaseAllPointers(true);
        removeOverlays();
        attachOverlays();
        if (mClient == null) startInput();
    }

    private void setSuppressed(boolean suppressed) {
        if (mSuppressed == suppressed) return;
        mSuppressed = suppressed;
        if (suppressed) {
            mEditing = false;
            releaseAllPointers(true);
            stopInput();
            removeOverlays();
        } else {
            applyMappingState();
        }
    }

    private void attachOverlays() {
        if (mWindowManager == null || mViewAdded) return;
        SharedPreferences prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        HashMap<String, float[]> saved = new HashMap<>();
        for (String id : VirtualControlsView.CONTROL_IDS) {
            String xKey = POS_PREFIX + id + "_x";
            String yKey = POS_PREFIX + id + "_y";
            if (prefs.contains(xKey) && prefs.contains(yKey)) {
                saved.put(id, new float[]{prefs.getFloat(xKey, 0f), prefs.getFloat(yKey, 0f)});
            }
        }
        mView = new VirtualControlsView(this, saved);
        mView.setListener((id, x, y) -> getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                .putFloat(POS_PREFIX + id + "_x", x)
                .putFloat(POS_PREFIX + id + "_y", y)
                .apply());
        mView.setEditing(false);
        mViewParams = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                flagsForEditing(false),
                PixelFormat.TRANSLUCENT);
        mViewParams.gravity = Gravity.TOP | Gravity.START;
        mWindowManager.addView(mView, mViewParams);
        mViewAdded = true;

        mEditButton = new Button(this);
        mEditButton.setText("编辑");
        mEditButton.setAllCaps(false);
        mEditButton.setTextSize(14f);
        mEditButton.setTextColor(Color.WHITE);
        mEditButton.setBackgroundColor(Color.argb(215, 15, 23, 42));
        mEditButton.setPadding(30, 16, 30, 16);
        mEditButton.setOnClickListener(v -> setEditing(!mEditing));
        WindowManager.LayoutParams buttonParams = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT);
        buttonParams.gravity = Gravity.TOP | Gravity.START;
        buttonParams.x = 24;
        buttonParams.y = 150;
        mWindowManager.addView(mEditButton, buttonParams);
        mButtonAdded = true;
        raiseQuickToggle();
    }

    private void ensureQuickToggle() {
        if (mWindowManager == null || mQuickToggleAdded) return;
        mQuickToggle = new Button(this);
        mQuickToggle.setAllCaps(false);
        mQuickToggle.setTextSize(14f);
        mQuickToggle.setTextColor(Color.WHITE);
        mQuickToggle.setPadding(30, 16, 30, 16);
        mQuickToggle.setOnClickListener(v -> toggleMappingFromOverlay());
        mQuickToggleParams = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT);
        mQuickToggleParams.gravity = Gravity.TOP | Gravity.START;
        mQuickToggleParams.x = 200;
        mQuickToggleParams.y = 150;
        mWindowManager.addView(mQuickToggle, mQuickToggleParams);
        mQuickToggleAdded = true;
        updateQuickToggleLabel();

        mCloseButton = new Button(this);
        mCloseButton.setAllCaps(false);
        mCloseButton.setText("关闭");
        mCloseButton.setTextSize(14f);
        mCloseButton.setTextColor(Color.WHITE);
        mCloseButton.setPadding(30, 16, 30, 16);
        mCloseButton.setBackgroundColor(Color.argb(225, 127, 29, 29));
        mCloseButton.setOnClickListener(v -> closeFloatingMapping());
        mCloseButtonParams = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT);
        mCloseButtonParams.gravity = Gravity.TOP | Gravity.START;
        mCloseButtonParams.x = 430;
        mCloseButtonParams.y = 150;
        mWindowManager.addView(mCloseButton, mCloseButtonParams);
        mCloseButtonAdded = true;
    }

    private void closeFloatingMapping() {
        SharedPreferences prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        prefs.edit()
                .putBoolean(KEY_ENABLED, false)
                .putBoolean(KEY_SHOW_QUICK_TOGGLE, false)
                .apply();
        applyMappingState();
    }

    private void updateQuickToggleLabel() {
        if (mQuickToggle == null) return;
        boolean on = getSharedPreferences(PREFS, MODE_PRIVATE).getBoolean(KEY_ENABLED, false);
        mQuickToggle.setText(on ? "映射：开" : "映射：关");
        mQuickToggle.setBackgroundColor(on
                ? Color.argb(230, 14, 116, 144)
                : Color.argb(230, 71, 85, 105));
    }

    private void raiseQuickToggle() {
        if (mWindowManager == null) return;
        if (mQuickToggleAdded && mQuickToggle != null && mQuickToggleParams != null) {
            try {
                mWindowManager.removeView(mQuickToggle);
            } catch (IllegalArgumentException ignored) {
            }
            try {
                mWindowManager.addView(mQuickToggle, mQuickToggleParams);
            } catch (IllegalArgumentException ignored) {
            }
        }
        if (mCloseButtonAdded && mCloseButton != null && mCloseButtonParams != null) {
            try {
                mWindowManager.removeView(mCloseButton);
            } catch (IllegalArgumentException ignored) {
            }
            try {
                mWindowManager.addView(mCloseButton, mCloseButtonParams);
            } catch (IllegalArgumentException ignored) {
            }
        }
    }

    private void toggleMappingFromOverlay() {
        SharedPreferences prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        boolean enabled = !prefs.getBoolean(KEY_ENABLED, false);
        prefs.edit().putBoolean(KEY_ENABLED, enabled).apply();
        applyMappingState();
    }

    private void removeQuickToggle() {
        if (mWindowManager != null) {
            if (mQuickToggleAdded && mQuickToggle != null) {
                try {
                    mWindowManager.removeView(mQuickToggle);
                } catch (IllegalArgumentException ignored) {
                }
            }
            if (mCloseButtonAdded && mCloseButton != null) {
                try {
                    mWindowManager.removeView(mCloseButton);
                } catch (IllegalArgumentException ignored) {
                }
            }
        }
        mQuickToggleAdded = false;
        mQuickToggle = null;
        mQuickToggleParams = null;
        mCloseButtonAdded = false;
        mCloseButton = null;
        mCloseButtonParams = null;
    }

    private void removeOverlays() {
        mHandler.removeCallbacks(mTick);
        mTickScheduled = false;
        if (mWindowManager != null) {
            if (mButtonAdded && mEditButton != null) {
                try {
                    mWindowManager.removeView(mEditButton);
                } catch (IllegalArgumentException ignored) {
                }
            }
            if (mViewAdded && mView != null) {
                try {
                    mWindowManager.removeView(mView);
                } catch (IllegalArgumentException ignored) {
                }
            }
        }
        mButtonAdded = false;
        mViewAdded = false;
        mEditButton = null;
        mView = null;
        mViewParams = null;
    }

    private int flagsForEditing(boolean editing) {
        int flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS;
        if (!editing) flags |= WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE;
        return flags;
    }

    private void setEditing(boolean editing) {
        if (mView == null || mEditing == editing) return;
        if (editing) releaseAllPointers(true);
        mEditing = editing;
        mView.setEditing(editing);
        mViewParams.flags = flagsForEditing(editing);
        try {
            mWindowManager.updateViewLayout(mView, mViewParams);
        } catch (IllegalArgumentException ignored) {
        }
        if (mEditButton != null) mEditButton.setText(editing ? "完成" : "编辑");
        if (editing) {
            mHandler.removeCallbacks(mTick);
            mTickScheduled = false;
            clearButtonState();
            mView.clearInput();
        } else {
            scheduleTick(0L);
        }
    }

    private void startInput() {
        if (mClient != null) return;
        mClient = new RcClient(this);
        mClient.start();
    }

    private void stopInput() {
        mHandler.removeCallbacks(mTick);
        mTickScheduled = false;
        if (mClient != null) {
            mClient.stop();
            mClient = null;
        }
        clearButtonState();
        if (mView != null) mView.clearInput();
    }

    private void clearButtonState() {
        for (Runnable pending : mPendingPress.values()) mHandler.removeCallbacks(pending);
        mPendingPress.clear();
        mHeldButtons.clear();
        for (int i = 0; i < mFrontDown.length; i++) mFrontDown[i] = false;
    }

    @Override
    public void onState(RcState state) {
        mHandler.post(() -> handleState(state));
    }

    @Override
    public void onConnection(boolean connected, String detail) {
        if (!connected) Log.d(TAG, "RC link: " + detail);
    }

    private void handleState(RcState state) {
        if (mView == null || !mEnabled) return;
        for (int i = 0; i < FRONT_BUTTONS.length; i++) {
            boolean down = state.pressed(FRONT_BUTTONS[i]);
            if (down != mFrontDown[i]) {
                mFrontDown[i] = down;
                mView.setActive(FRONT_IDS[i], down);
                if (down) pressButton(FRONT_IDS[i]); else releaseButton(FRONT_IDS[i]);
            }
        }

        float lx = clamp(state.axis(RcState.AXIS_LEFT_X) * mSensLeftX, -1f, 1f);
        float ly = clamp(state.axis(RcState.AXIS_LEFT_Y) * mSensLeftY, -1f, 1f);
        float rx = clamp(state.axis(RcState.AXIS_RIGHT_X) * mSensRightX, -1f, 1f);
        float ry = clamp(state.axis(RcState.AXIS_RIGHT_Y) * mSensRightY, -1f, 1f);
        mView.setStickValue(VirtualControlsView.LEFT_STICK, lx, ly);
        mView.setStickValue(VirtualControlsView.RIGHT_STICK, rx, ry);
        Pointer left = mPointers.get(VirtualControlsView.LEFT_STICK);
        Pointer right = mPointers.get(VirtualControlsView.RIGHT_STICK);
        if (mDebugStickOverride) {
            mView.setStickValue(VirtualControlsView.LEFT_STICK, mDebugStickX, mDebugStickY);
            setStickTarget(left, stickTarget(
                    VirtualControlsView.LEFT_STICK, mDebugStickX, mDebugStickY,
                    mCenterLeftStop, 0));
        } else {
            setStickTarget(left, stickTarget(
                    VirtualControlsView.LEFT_STICK, lx, ly, mCenterLeftStop, 0));
        }
        setStickTarget(right, stickTarget(
                VirtualControlsView.RIGHT_STICK, rx, ry, mCenterRightStop, 1));
        scheduleTick(0L);
    }

    private void setStickTarget(Pointer pointer, PointF target) {
        if (pointer == null) return;
        boolean wasActive = pointer.target != null;
        boolean nowActive = target != null;
        pointer.target = target;
        if (wasActive != nowActive) {
            mRestartGesture = true;
            scheduleTickNow();
        }
    }

    private PointF stickTarget(String id, float ax, float ay,
                               boolean stopAtCenter, int index) {
        if (mView == null) return null;
        float magnitude = (float) Math.hypot(ax, ay);
        if (!stopAtCenter) {
            // "持续输出信号": keep a centre touch even when the stick is mid.
            return magnitude < DEADZONE ? centerPoint(id) : target(id, ax, ay);
        }

        Pointer pointer = mPointers.get(id);
        if (pointer == null) return null;
        boolean engaged = pointer.target != null;
        if (magnitude < DEADZONE) {
            mStickArmed[index] = true;
            mStickPeak[index] = 0f;
            return null;
        }
        if (!engaged) {
            if (!mStickArmed[index]) return null;
            mStickPeak[index] = magnitude;
            return target(id, ax, ay);
        }

        if (magnitude > mStickPeak[index]) mStickPeak[index] = magnitude;
        if (magnitude < mStickPeak[index] - STICK_RETURN_DROP) {
            // The stick is being pulled back: stop output now.  It will be
            // re-armed after it actually reaches the centre again.
            mStickArmed[index] = false;
            mStickPeak[index] = 0f;
            return null;
        }
        return target(id, ax, ay);
    }

    private void pressButton(String id) {
        Pointer pointer = mPointers.get(id);
        if (pointer == null || mView == null) return;
        mHeldButtons.add(id);
        Runnable pending = mPendingPress.remove(id);
        if (pending != null) mHandler.removeCallbacks(pending);
        long delay = mButtonDelay.getOrDefault(id, 0L);
        mDispatchLogCount = 0;
        Log.d(TAG, "press " + id + " delay=" + delay + " tickScheduled=" + mTickScheduled);
        if (delay <= 0L) {
            pointer.target = buttonTarget(id);
            mRestartGesture = true;
            scheduleTickNow();
            return;
        }
        final Runnable press = new Runnable() {
            @Override
            public void run() {
                mPendingPress.remove(id);
                if (!mHeldButtons.contains(id) || !mEnabled || mEditing) return;
                Pointer p = mPointers.get(id);
                if (p != null) {
                    p.target = buttonTarget(id);
                    mRestartGesture = true;
                    scheduleTickNow();
                }
            }
        };
        mPendingPress.put(id, press);
        mHandler.postDelayed(press, delay);
    }

    private void releaseButton(String id) {
        mHeldButtons.remove(id);
        Runnable pending = mPendingPress.remove(id);
        if (pending != null) mHandler.removeCallbacks(pending);
        Pointer pointer = mPointers.get(id);
        if (pointer != null) {
            pointer.target = null;
            mRestartGesture = true;
            scheduleTickNow();
        }
    }

    private PointF centerPoint(String id) {
        if (mView == null) return null;
        float[] center = mView.center(id);
        return center == null ? null : new PointF(center[0], center[1]);
    }

    private PointF buttonTarget(String id) {
        return centerPoint(id);
    }

    private PointF target(String id, float ax, float ay) {
        if (mView == null) return null;
        if (Math.hypot(ax, ay) < DEADZONE) return null;
        float[] center = mView.center(id);
        if (center == null) return null;
        float radius = mView.radius(id);
        return new PointF(center[0] + ax * radius, center[1] - ay * radius);
    }

    private static float clamp(float value, float min, float max) {
        if (value < min) return min;
        if (value > max) return max;
        return value;
    }

    private void scheduleTick(long delayMs) {
        if (mEditing || !mEnabled || mView == null) return;
        if (!mTickScheduled) {
            mTickScheduled = true;
            mHandler.postDelayed(mTick, delayMs);
        }
    }

    /** Rebuild immediately when the set of active pointers changes. */
    private void scheduleTickNow() {
        if (mEditing || !mEnabled || mView == null) return;
        mHandler.removeCallbacks(mTick);
        mTickScheduled = true;
        mHandler.post(mTick);
    }

    private boolean hasActivePointer() {
        for (Pointer pointer : mPointers.values()) {
            if (pointer.target != null) return true;
        }
        return false;
    }

    /**
     * Adds new pointers from their visual centres and continues every active
     * pointer.  A pointer that has no target anymore receives a final 1 ms
     * continuation and is then lifted.  No control has a timeout: as long as
     * its physical input stays active, its touch stays down.
     */
    private void dispatchStep() {
        if (mDestroyed) return;
        if (mRestartGesture && hasActivePointer()) {
            dispatchRestartGesture();
            return;
        }
        mRestartGesture = false;
        GestureDescription.Builder builder = new GestureDescription.Builder();
        boolean any = false;
        for (Pointer pointer : mPointers.values()) {
            if (pointer.target != null) {
                Path path = new Path();
                PointF from;
                if (pointer.stroke != null && pointer.last != null) {
                    from = pointer.last;
                } else if (pointer.stick) {
                    float[] center = mView.center(pointer.id);
                    if (center == null) continue;
                    from = new PointF(center[0], center[1]);
                } else {
                    from = pointer.target;
                }
                path.moveTo(from.x, from.y);
                path.lineTo(pointer.target.x, pointer.target.y);
                StrokeDescription next = pointer.stroke == null
                        ? new StrokeDescription(path, 0, STROKE_MS, true)
                        : pointer.stroke.continueStroke(path, 0, STROKE_MS, true);
                builder.addStroke(next);
                pointer.stroke = next;
                pointer.last = new PointF(pointer.target.x, pointer.target.y);
                any = true;
            } else if (pointer.stroke != null && pointer.last != null) {
                Path path = new Path();
                path.moveTo(pointer.last.x, pointer.last.y);
                path.lineTo(pointer.last.x, pointer.last.y);
                builder.addStroke(pointer.stroke.continueStroke(path, 0, 1L, false));
                pointer.stroke = null;
                pointer.last = null;
                any = true;
            }
        }
        if (any) dispatchBuilder(builder);
    }

    /**
     * A gesture cannot safely add or remove pointers while continuing another
     * gesture on every Android build.  When the set of active controls changes,
     * cancel the old gesture and start a fresh one with every currently active
     * pointer.  This keeps buttons working while a stick is deflected (and
     * vice versa), at the cost of a brief lift/re-touch of the remaining
     * pointers.
     */
    private void dispatchRestartGesture() {
        GestureDescription.Builder builder = new GestureDescription.Builder();
        boolean any = false;
        for (Pointer pointer : mPointers.values()) {
            if (pointer.target != null) {
                Path path = new Path();
                PointF from;
                if (pointer.stroke != null && pointer.last != null) {
                    from = pointer.target;
                } else if (pointer.stick) {
                    float[] center = mView.center(pointer.id);
                    if (center == null) continue;
                    from = new PointF(center[0], center[1]);
                } else {
                    from = pointer.target;
                }
                path.moveTo(from.x, from.y);
                path.lineTo(pointer.target.x, pointer.target.y);
                StrokeDescription next =
                        new StrokeDescription(path, 0, STROKE_MS, true);
                builder.addStroke(next);
                pointer.stroke = next;
                pointer.last = new PointF(pointer.target.x, pointer.target.y);
                any = true;
            } else {
                pointer.stroke = null;
                pointer.last = null;
            }
        }
        mRestartGesture = false;
        if (any) dispatchBuilder(builder);
    }

    private void dispatchBuilder(GestureDescription.Builder builder) {
        try {
            boolean accepted = dispatchGesture(builder.build(), null, null);
            if (mDispatchLogCount++ < 24) {
                StringBuilder targets = new StringBuilder();
                for (Pointer p : mPointers.values()) {
                    if (p.target != null) {
                        if (targets.length() > 0) targets.append(',');
                        targets.append(p.id).append('@')
                                .append((int) p.target.x).append(':')
                                .append((int) p.target.y);
                    }
                }
                Log.d(TAG, "dispatch accepted=" + accepted + " active=" + targets);
            }
        } catch (RuntimeException error) {
            Log.e(TAG, "gesture dispatch failed", error);
            for (Pointer pointer : mPointers.values()) {
                pointer.stroke = null;
                pointer.last = null;
            }
        }
    }

    private void releaseAllPointers(boolean clearTargets) {
        if (mDestroyed) {
            discardAllPointers();
            return;
        }
        mRestartGesture = false;
        GestureDescription.Builder builder = new GestureDescription.Builder();
        boolean any = false;
        for (Pointer pointer : mPointers.values()) {
            if (pointer.stroke != null && pointer.last != null) {
                Path path = new Path();
                path.moveTo(pointer.last.x, pointer.last.y);
                path.lineTo(pointer.last.x, pointer.last.y);
                builder.addStroke(pointer.stroke.continueStroke(path, 0, 1L, false));
                any = true;
            }
            pointer.stroke = null;
            pointer.last = null;
            if (clearTargets) pointer.target = null;
        }
        if (any) {
            try {
                dispatchGesture(builder.build(), null, null);
            } catch (IllegalArgumentException ignored) {
            }
        }
    }

    @Override
    public boolean onKeyEvent(KeyEvent event) {
        if (!mEnabled || mEditing) return false;
        RcState.TopButton top = RcState.topButtonForKey(event.getKeyCode());
        if (top == null) return false;
        String id = top.name();
        if (event.getAction() == KeyEvent.ACTION_DOWN) {
            if (event.getRepeatCount() == 0) {
                if (mView != null) mView.setActive(id, true);
                pressButton(id);
            }
        } else if (event.getAction() == KeyEvent.ACTION_UP) {
            if (mView != null) mView.setActive(id, false);
            releaseButton(id);
        }
        return true;
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        // Controls are read from the local DJI service; no window events needed.
    }

    @Override
    public void onInterrupt() {
    }
}
