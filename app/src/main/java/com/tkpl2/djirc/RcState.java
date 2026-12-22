package com.tkpl2.djirc;

import android.view.KeyEvent;

/**
 * One RC state report (DUML 0x06/0xAE payload), decoded. Immutable.
 *
 * <p>Payload layout, verified on the TKPL2 (RC Plus 2 Enterprise, firmware
 * 01.41.02.08): bytes 0-2 buttons, 3 unused, 4 top-right wheel (relative),
 * 5-16 six axes as little-endian int16 minus 1024 (about +-660), "+" meaning
 * right / up / clockwise.
 *
 * <p>The six top buttons (L1-L3, R1-R3) are not in this report: they arrive
 * as Android key events F1-F6 from gpio-keys; see {@link #topButtonForKey}.
 */
public final class RcState {
    /** Full deflection reported by the sticks and wheels. */
    public static final int AXIS_RANGE = 660;

    public static final int AXIS_RIGHT_X = 0, AXIS_RIGHT_Y = 1, AXIS_LEFT_Y = 2,
            AXIS_LEFT_X = 3, AXIS_LEFT_WHEEL = 4, AXIS_RIGHT_WHEEL = 5;
    public static final String[] AXIS_NAMES = {
        "Right stick X", "Right stick Y", "Left stick Y", "Left stick X", "Left wheel", "Right wheel",
    };
    private static final int AXES_OFFSET = 5;

    /** Mode switch positions (byte 2, bits 0-1). */
    public static final int MODE_S = 0, MODE_N = 1, MODE_F = 2;

    /** A button bit in the report: payload byte and mask. */
    public enum Button {
        PAUSE(0, 0x10, "Pause"),
        RTH(0, 0x20, "RTH"),
        SHUTTER_HALF(0, 0x80, "Shutter (half)"),
        SHUTTER_FULL(0, 0x40, "Shutter (full)"),
        RECORD(1, 0x01, "Record"),
        /** Red-lit button above the left stick (found with the tester, 2026-10-31). */
        RED(1, 0x04, "Red button"),
        FIVE_D_PRESS(1, 0x08, "5D press"),
        FIVE_D_RIGHT(1, 0x10, "5D right"),
        FIVE_D_LEFT(1, 0x20, "5D left"),
        FIVE_D_DOWN(1, 0x40, "5D down"),
        FIVE_D_UP(1, 0x80, "5D up"),
        C1(2, 0x04, "C1"),
        C2(2, 0x08, "C2"),
        C3(2, 0x10, "C3");

        public final int index, mask;
        public final String label;

        Button(int index, int mask, String label) {
            this.index = index;
            this.mask = mask;
            this.label = label;
        }
    }

    /** The F1-F6 top row. */
    public enum TopButton {
        L1(KeyEvent.KEYCODE_F1), L2(KeyEvent.KEYCODE_F2), L3(KeyEvent.KEYCODE_F3),
        R1(KeyEvent.KEYCODE_F4), R2(KeyEvent.KEYCODE_F5), R3(KeyEvent.KEYCODE_F6);

        public final int keyCode;

        TopButton(int keyCode) {
            this.keyCode = keyCode;
        }
    }

    /** Bits of bytes 0-2 that some control above explains (mode switch included). */
    public static final int[] KNOWN_BITS = { 0xF0, 0xFD, 0x1F };

    public final long timeMillis;
    private final byte[] payload;
    private final int[] axes = new int[6];

    public RcState(byte[] buf, int payloadOffset, long timeMillis) {
        this.timeMillis = timeMillis;
        payload = new byte[Duml.RC_STATE_PAYLOAD];
        System.arraycopy(buf, payloadOffset, payload, 0, payload.length);
        for (int i = 0; i < axes.length; i++) {
            int at = AXES_OFFSET + 2 * i;
            axes[i] = ((payload[at] & 0xFF) | (payload[at + 1] & 0xFF) << 8) - 1024;
        }
    }

    /** Raw axis value, about -660..660. */
    public int axisRaw(int axis) {
        return axes[axis];
    }

    /** Axis value clamped to -1..1. */
    public float axis(int axis) {
        float f = axes[axis] / (float) AXIS_RANGE;
        return f > 1f ? 1f : (f < -1f ? -1f : f);
    }

    public boolean pressed(Button button) {
        return (payload[button.index] & button.mask) != 0;
    }

    public int buttonByte(int index) {
        return payload[index] & 0xFF;
    }

    public int mode() {
        return payload[2] & 0x03;
    }

    public static String modeName(int mode) {
        switch (mode) {
            case MODE_S: return "S";
            case MODE_N: return "N";
            case MODE_F: return "F";
            default: return "?" + mode;
        }
    }

    /** The top-right wheel moved during this report. */
    public boolean topWheelActive() {
        return (payload[4] & 0x80) != 0;
    }

    /** +1 clockwise (right), -1 counter-clockwise (left), 0 idle. */
    public int topWheelDirection() {
        if (!topWheelActive()) return 0;
        return (payload[4] & 0x40) != 0 ? 1 : -1;
    }

    /** Detent speed 1-5 while active, 0 when idle. */
    public int topWheelSpeed() {
        return topWheelActive() ? (payload[4] >> 1) & 0x1F : 0;
    }

    /** A copy of the 17-byte payload. */
    public byte[] payload() {
        return payload.clone();
    }

    public String payloadHex() {
        StringBuilder sb = new StringBuilder(payload.length * 3);
        for (byte b : payload) sb.append(String.format("%02x ", b & 0xFF));
        return sb.toString().trim();
    }

    /** The top button behind an F1-F6 key code, or null. */
    public static TopButton topButtonForKey(int keyCode) {
        for (TopButton b : TopButton.values()) if (b.keyCode == keyCode) return b;
        return null;
    }
}
