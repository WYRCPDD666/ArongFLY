package ru.alikdrone.hub;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.util.DisplayMetrics;
import android.view.MotionEvent;
import android.view.View;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;

/**
 * The user-positionable on-screen controls.  The view is intentionally
 * independent from the mapping engine: it only draws the controls, accepts
 * drags in edit mode and exposes the current control positions to the
 * accessibility service.
 */
final class VirtualControlsView extends View {
    interface Listener {
        void onControlMoved(String id, float x, float y);
    }

    static final String LEFT_STICK = "left_stick";
    static final String RIGHT_STICK = "right_stick";
    static final String[] CONTROL_IDS = {
            LEFT_STICK, RIGHT_STICK,
            "L1", "L2", "L3", "R1", "R2", "R3",
            "C1", "C2", "C3", "RED", "SHUTTER_FULL"
    };
    private static final String[] BUTTON_LABELS = {
            "L1", "L2", "L3", "R1", "R2", "R3",
            "C1", "C2", "C3", "红键", "快门"
    };
    private static final String[] FRONT_BUTTON_IDS = {"C1", "C2", "C3", "RED", "SHUTTER_FULL"};

    private static final class Control {
        final String id;
        final String label;
        final boolean stick;
        float x, y;
        float radius;
        float size = 1f;
        float ax, ay;
        boolean active;

        Control(String id, String label, boolean stick, float x, float y, float radius) {
            this.id = id;
            this.label = label;
            this.stick = stick;
            this.x = x;
            this.y = y;
            this.radius = radius;
        }
    }

    private final ArrayList<Control> mControls = new ArrayList<>();
    private final HashMap<String, Control> mById = new HashMap<>();
    private final Paint mFill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mStroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mText = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mSmall = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF mRect = new RectF();

    private final float mButtonWidth;
    private final float mButtonHeight;
    private boolean mEditing;
    private Listener mListener;
    private Control mDragging;
    private float mDragDx, mDragDy;

    VirtualControlsView(Context context, Map<String, float[]> savedPositions) {
        super(context);
        setWillNotDraw(false);
        setFocusable(false);
        setClickable(false);
        DisplayMetrics dm = context.getResources().getDisplayMetrics();
        float w = dm.widthPixels > 0 ? dm.widthPixels : 1920f;
        float h = dm.heightPixels > 0 ? dm.heightPixels : 1200f;
        float scale = Math.min(w / 1920f, h / 1200f);
        mButtonWidth = Math.max(110f, 156f * scale);
        mButtonHeight = Math.max(62f, 86f * scale);

        add(new Control(LEFT_STICK, "左摇杆", true, w * 0.16f, h * 0.70f, 150f * scale));
        add(new Control(RIGHT_STICK, "右摇杆", true, w * 0.84f, h * 0.70f, 150f * scale));

        float[] topX = {0.30f, 0.38f, 0.46f, 0.54f, 0.62f, 0.70f};
        for (int i = 0; i < 6; i++) {
            add(new Control(CONTROL_IDS[2 + i], BUTTON_LABELS[i], false,
                    w * topX[i], h * 0.20f, 0f));
        }
        float[] frontX = {0.20f, 0.28f, 0.36f, 0.44f, 0.52f};
        for (int i = 0; i < FRONT_BUTTON_IDS.length; i++) {
            add(new Control(FRONT_BUTTON_IDS[i], BUTTON_LABELS[6 + i], false,
                    w * frontX[i], h * 0.36f, 0f));
        }

        if (savedPositions != null) {
            for (Control control : mControls) {
                float[] pos = savedPositions.get(control.id);
                if (pos != null) {
                    control.x = clamp(pos[0], 0f, w);
                    control.y = clamp(pos[1], 0f, h);
                }
            }
        }

        SharedPreferences prefs = context.getSharedPreferences(
                ControllerMapService.PREFS, Context.MODE_PRIVATE);
        for (Control control : mControls) {
            if (control.stick) {
                float range = clamp(prefs.getFloat(
                        ControllerMapService.KEY_STICK_RANGE_PREFIX + control.id, 1f),
                        0.5f, 2f);
                control.radius *= range;
            } else {
                control.size = clamp(prefs.getFloat(
                        ControllerMapService.KEY_BUTTON_SIZE_PREFIX + control.id, 1f),
                        0.5f, 2f);
            }
        }

        mFill.setStyle(Paint.Style.FILL);
        mStroke.setStyle(Paint.Style.STROKE);
        mStroke.setStrokeWidth(2f);
        mText.setTextAlign(Paint.Align.CENTER);
        mText.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        mSmall.setTextAlign(Paint.Align.CENTER);
    }

    private void add(Control control) {
        mControls.add(control);
        mById.put(control.id, control);
    }

    void setListener(Listener listener) {
        mListener = listener;
    }

    void setEditing(boolean editing) {
        mEditing = editing;
        mDragging = null;
        invalidate();
    }

    boolean isEditing() {
        return mEditing;
    }

    void setActive(String id, boolean active) {
        Control control = mById.get(id);
        if (control != null && control.active != active) {
            control.active = active;
            invalidate();
        }
    }

    void setStickValue(String id, float ax, float ay) {
        Control control = mById.get(id);
        if (control != null && control.stick) {
            control.ax = clamp(ax, -1f, 1f);
            control.ay = clamp(ay, -1f, 1f);
            invalidate();
        }
    }

    void clearInput() {
        boolean changed = false;
        for (Control control : mControls) {
            if (control.active) {
                control.active = false;
                changed = true;
            }
            if (control.stick && (control.ax != 0f || control.ay != 0f)) {
                control.ax = 0f;
                control.ay = 0f;
                changed = true;
            }
        }
        if (changed) invalidate();
    }

    float[] center(String id) {
        Control control = mById.get(id);
        return control == null ? null : new float[]{control.x, control.y};
    }

    float radius(String id) {
        Control control = mById.get(id);
        return control == null ? 0f : control.radius;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (mEditing) {
            canvas.drawColor(Color.argb(110, 0, 0, 0));
            mSmall.setTextSize(28f);
            mSmall.setColor(Color.WHITE);
            canvas.drawText("编辑布局：拖动摇杆/按键到目标位置，完成后点“完成”", getWidth() / 2f,
                    58f, mSmall);
        }

        for (Control control : mControls) {
            if (control.stick) {
                drawStick(canvas, control);
            } else {
                drawButton(canvas, control);
            }
        }
    }

    private void drawStick(Canvas canvas, Control control) {
        float r = control.radius;
        mFill.setColor(Color.argb(control.active ? 110 : 70, 15, 23, 42));
        canvas.drawCircle(control.x, control.y, r, mFill);
        mStroke.setColor(Color.argb(control.active ? 255 : 200, 125, 211, 252));
        mStroke.setStrokeWidth(control.active ? 5f : 3f);
        canvas.drawCircle(control.x, control.y, r, mStroke);
        mStroke.setStrokeWidth(2f);
        mStroke.setColor(Color.argb(120, 255, 255, 255));
        canvas.drawLine(control.x - r, control.y, control.x + r, control.y, mStroke);
        canvas.drawLine(control.x, control.y - r, control.x, control.y + r, mStroke);

        float kx = control.x + control.ax * r;
        float ky = control.y - control.ay * r;
        mFill.setColor(Color.argb(230, 255, 255, 255));
        canvas.drawCircle(kx, ky, Math.max(24f, r * 0.18f), mFill);
        mFill.setColor(Color.argb(180, 56, 189, 248));
        canvas.drawCircle(kx, ky, Math.max(10f, r * 0.08f), mFill);

        mText.setTextSize(30f);
        mText.setColor(Color.WHITE);
        canvas.drawText(control.label, control.x, control.y + r + 42f, mText);
    }

    private void drawButton(Canvas canvas, Control control) {
        float width = mButtonWidth * control.size;
        float height = mButtonHeight * control.size;
        mRect.set(control.x - width / 2f, control.y - height / 2f,
                control.x + width / 2f, control.y + height / 2f);
        mFill.setColor(control.active ? Color.argb(240, 0, 229, 255)
                : Color.argb(165, 15, 23, 42));
        canvas.drawRoundRect(mRect, 24f, 24f, mFill);
        mStroke.setColor(control.active ? Color.WHITE : Color.argb(220, 125, 211, 252));
        mStroke.setStrokeWidth(control.active ? 4f : 2f);
        canvas.drawRoundRect(mRect, 24f, 24f, mStroke);
        mText.setTextSize(Math.max(22f, Math.min(48f, mButtonHeight * 0.42f * control.size)));
        mText.setColor(Color.WHITE);
        canvas.drawText(control.label, control.x, control.y + mText.getTextSize() / 3f, mText);
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (!mEditing) return false;
        float rawX = event.getRawX();
        float rawY = event.getRawY();
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                mDragging = findControl(rawX, rawY);
                if (mDragging != null) {
                    mDragDx = rawX - mDragging.x;
                    mDragDy = rawY - mDragging.y;
                }
                return true;
            case MotionEvent.ACTION_MOVE:
                if (mDragging != null) {
                    float x = rawX - mDragDx;
                    float y = rawY - mDragDy;
                    float margin = mDragging.stick
                            ? mDragging.radius + 20f
                            : Math.max(24f, Math.max(mButtonWidth, mButtonHeight) * mDragging.size / 2f);
                    mDragging.x = clamp(x, margin, getWidth() - margin);
                    mDragging.y = clamp(y, margin, getHeight() - margin);
                    invalidate();
                }
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                if (mDragging != null) {
                    Control moved = mDragging;
                    mDragging = null;
                    if (mListener != null) {
                        mListener.onControlMoved(moved.id, moved.x, moved.y);
                    }
                }
                return true;
            default:
                return true;
        }
    }

    private Control findControl(float x, float y) {
        for (int i = mControls.size() - 1; i >= 0; i--) {
            Control control = mControls.get(i);
            if (control.stick) {
                float dx = x - control.x;
                float dy = y - control.y;
                if (dx * dx + dy * dy <= control.radius * control.radius) return control;
            } else {
                float width = mButtonWidth * control.size;
                float height = mButtonHeight * control.size;
                if (Math.abs(x - control.x) <= width / 2f
                        && Math.abs(y - control.y) <= height / 2f) return control;
            }
        }
        return null;
    }

    private static float clamp(float value, float min, float max) {
        if (value < min) return min;
        if (value > max) return max;
        return value;
    }
}
