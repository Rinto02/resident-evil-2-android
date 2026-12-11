package ch.plum.sottrrecomp;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Path;
import android.graphics.Typeface;
import android.util.SparseArray;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.View;

/**
 * Shadow of the Tomb Raider touch gamepad overlay: an Xbox-layout pad
 * (A bottom/green, B right/red, X left/blue, Y top/yellow, LB/RB, LT/RT,
 * View/Menu) driving XInput pad 0 + Windows.Gaming.Input, which the native
 * side identifies as an original Xbox controller (VID 045E/PID 028E), plus
 * right-side drag look (SottrActivity.native*). Every button is also
 * mirrored to a keyboard key (see KEY_MAP) so early dialogs that only poll
 * keyboard (profile-create Enter=YES/Esc=NO) register any tap.
 */
public class PadView extends View {
    static final int DPAD_UP = 0x1, DPAD_DOWN = 0x2, DPAD_LEFT = 0x4, DPAD_RIGHT = 0x8;
    static final int START = 0x10, BACK = 0x20, LS = 0x40, RS = 0x80, LB = 0x100, RB = 0x200;
    static final int A = 0x1000, B = 0x2000, X = 0x4000, Y = 0x8000;
    static final int LT = 1 << 16, RT = 1 << 17;

    private static final class Btn {
        final String label; final int bits; final RectF r = new RectF(); final boolean round;
        final int shape; // 0 glass round/rect, 1 angled-left, 2 angled-right, 3 dpad arrow, 4 pill
        Btn(String label, int bits, boolean round) { this(label, bits, round, 0); }
        Btn(String label, int bits, boolean round, int shape) {
            this.label = label; this.bits = bits; this.round = round; this.shape = shape;
        }
    }

    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG), stroke = new Paint(Paint.ANTI_ALIAS_FLAG),
            text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Btn[] btns = {
        new Btn("A", A, true), new Btn("B", B, true), new Btn("X", X, true), new Btn("Y", Y, true),
        new Btn("LB", LB, false, 1), new Btn("RB", RB, false, 2),
        new Btn("LT", LT, false, 1), new Btn("RT", RT, false, 2),
        new Btn("⧉", BACK, false, 4), new Btn("≡", START, false, 4),
        new Btn("L3", LS, true), new Btn("R3", RS, true),
        new Btn("", DPAD_UP, false, 3), new Btn("", DPAD_DOWN, false, 3),
        new Btn("", DPAD_LEFT, false, 3), new Btn("", DPAD_RIGHT, false, 3),
    };
    private final RectF toggle = new RectF();
    private boolean shown;
    private float lookX, lookY;
    static final float LOOK_GAIN = 1.0f;
    private final SparseArray<Integer> owner = new SparseArray<>();
    private float stickCx, stickCy, stickR, rStickCx, rStickCy, rStickR, lx, ly, rx, ry, rsX0, rsY0;
    private long rsT0;
    private boolean rsMoved;
    private int held;
    private int prevHeld;

    static boolean isRealGamepad(InputDevice d) {
        if (d == null || d.isVirtual()) return false;
        int src = d.getSources();
        boolean hasPad = (src & InputDevice.SOURCE_GAMEPAD) == InputDevice.SOURCE_GAMEPAD
                || (src & InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK;
        if (!hasPad) return false;
        String name = d.getName();
        if (name != null) {
            String lo = name.toLowerCase(java.util.Locale.ROOT);
            if (lo.contains("uinput-fpc") || lo.contains("fingerprint") || lo.contains("fpc")
                    || lo.contains("goodix") || lo.contains("gpio-keys") || lo.contains("touchscreen")
                    || lo.contains("synaptics") || lo.contains("focaltech") || lo.contains("atmel")
                    || lo.contains("elan") || lo.contains("sensor") || lo.contains("virtual")
                    || lo.contains("qwerty")) {
                return false;
            }
        }
        return true;
    }

    private static boolean hasHardwareGamepad() {
        for (int id : InputDevice.getDeviceIds()) {
            if (isRealGamepad(InputDevice.getDevice(id))) return true;
        }
        return false;
    }

    public void hideForGamepad() {
        if (shown) {
            shown = false;
            release();
            invalidate();
        }
    }

    public PadView(Context c, String touchMode) {
        super(c);
        if ("on".equals(touchMode)) shown = true;
        else if ("off".equals(touchMode)) shown = false;
        else shown = !hasHardwareGamepad();
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeWidth(1.6f);
        stroke.setColor(Color.argb(95, 255, 255, 255));
        text.setColor(Color.argb(235, 255, 255, 255));
        text.setTypeface(Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD));
        text.setTextAlign(Paint.Align.CENTER);
    }

    @Override protected void onSizeChanged(int w, int h, int ow, int oh) {
        float u = Math.min(w, h) / 12f;
        stickR = u * 1.55f; stickCx = u * 2.3f; stickCy = h - u * 2.5f;
        float cx = w - u * 2.6f, cy = h - u * 3.1f, b = u * 0.85f, d = u * 1.35f;
        btns[0].r.set(cx - b, cy + d - b, cx + b, cy + d + b);   // A bottom
        btns[1].r.set(cx + d - b, cy - b, cx + d + b, cy + b);   // B right
        btns[2].r.set(cx - d - b, cy - b, cx - d + b, cy + b);   // X left
        btns[3].r.set(cx - b, cy - d - b, cx + b, cy - d + b);   // Y top
        float sw = u * 2.7f, sh = u * 1.15f;
        btns[6].r.set(u * 0.45f, u * 0.65f, u * 0.45f + sw, u * 0.65f + sh);            // LT top-left angled
        btns[4].r.set(u * 0.45f, u * 2.05f, u * 0.45f + sw, u * 2.05f + sh);            // LB
        btns[7].r.set(w - u * 0.45f - sw, u * 0.65f, w - u * 0.45f, u * 0.65f + sh);    // RT
        btns[5].r.set(w - u * 0.45f - sw, u * 2.05f, w - u * 0.45f, u * 2.05f + sh);    // RB
        float pw = u * 1.9f, ph = u * 0.85f;
        btns[8].r.set(w / 2f - pw - u * 0.45f, h - ph - u * 0.35f, w / 2f - u * 0.45f, h - u * 0.35f); // View pill bottom
        btns[9].r.set(w / 2f + u * 0.45f, h - ph - u * 0.35f, w / 2f + u * 0.45f + pw, h - u * 0.35f); // Menu pill
        float sb = u * 0.58f;
        btns[10].r.set(u * 0.95f - sb, u * 4.1f - sb, u * 0.95f + sb, u * 4.1f + sb);   // L3 left circle
        rStickR = u * 1.5f;
        rStickCx = w - u * 6.6f;
        rStickCy = h - u * 2.6f;
        btns[11].r.set(w - u * 0.95f - sb, u * 4.1f - sb, w - u * 0.95f + sb, u * 4.1f + sb); // R3
        float dcx = stickCx + u * 3.6f, dcy = h - u * 3.3f, db = u * 0.52f, dd = u * 1.12f;
        btns[12].r.set(dcx - db, dcy - dd - db, dcx + db, dcy - dd + db);
        btns[13].r.set(dcx - db, dcy + dd - db, dcx + db, dcy + dd + db);
        btns[14].r.set(dcx - dd - db, dcy - db, dcx - dd + db, dcy + db);
        btns[15].r.set(dcx + dd - db, dcy - db, dcx + dd + db, dcy + db);
        toggle.set(w / 2f - u * 0.85f, u * 0.25f, w / 2f + u * 0.85f, u * 0.95f);
        text.setTextSize(u * 0.42f);
    }

    @Override protected void onDraw(Canvas cv) {
        fill.setColor(Color.argb(70, 0, 0, 0));
        cv.drawRoundRect(toggle, toggle.height() / 2, toggle.height() / 2, fill);
        cv.drawText(shown ? "Pad ✕" : "Pad", toggle.centerX(), toggle.centerY() + text.getTextSize() / 3, text);
        if (!shown) return;
        // sticks: translucent glass base + light knob
        for (int i = 0; i < 2; i++) {
            float cx = i == 0 ? stickCx : rStickCx, cy = i == 0 ? stickCy : rStickCy;
            float r = i == 0 ? stickR : rStickR;
            float kx = i == 0 ? lx : rx, ky = i == 0 ? ly : ry;
            fill.setColor(Color.argb(38, 255, 255, 255));
            cv.drawCircle(cx, cy, r, fill);
            cv.drawCircle(cx, cy, r, stroke);
            fill.setColor(Color.argb(120, 255, 255, 255));
            cv.drawCircle(cx + kx * r * 0.55f, cy - ky * r * 0.55f, r * 0.42f, fill);
        }
        Path path = new Path();
        for (int i = 0; i < btns.length; i++) {
            Btn b = btns[i];
            boolean down = (held & b.bits) != 0;
            fill.setColor(down ? Color.argb(115, 255, 255, 255) : Color.argb(42, 255, 255, 255));
            RectF r = b.r;
            if (b.round) {
                cv.drawOval(r, fill); cv.drawOval(r, stroke);
            } else if (b.shape == 1 || b.shape == 2) {
                float slant = r.height() * 0.55f;
                path.reset();
                if (b.shape == 1) { // angled left (LT/LB)
                    path.moveTo(r.left + slant, r.top); path.lineTo(r.right, r.top);
                    path.lineTo(r.right - slant * 0.4f, r.bottom); path.lineTo(r.left, r.bottom);
                } else {            // angled right (RT/RB)
                    path.moveTo(r.left, r.top); path.lineTo(r.right - slant, r.top);
                    path.lineTo(r.right, r.bottom); path.lineTo(r.left + slant * 0.4f, r.bottom);
                }
                path.close();
                cv.drawPath(path, fill); cv.drawPath(path, stroke);
            } else if (b.shape == 3) { // dpad arrow pentagon, i: 12 up 13 down 14 left 15 right
                float cx = r.centerX(), cy = r.centerY(), hw = r.width() / 2, hh = r.height() / 2;
                path.reset();
                if (i == 12) { path.moveTo(cx - hw, cy + hh); path.lineTo(cx - hw, cy - hh * 0.2f); path.lineTo(cx, cy - hh); path.lineTo(cx + hw, cy - hh * 0.2f); path.lineTo(cx + hw, cy + hh); }
                else if (i == 13) { path.moveTo(cx - hw, cy - hh); path.lineTo(cx + hw, cy - hh); path.lineTo(cx + hw, cy + hh * 0.2f); path.lineTo(cx, cy + hh); path.lineTo(cx - hw, cy + hh * 0.2f); }
                else if (i == 14) { path.moveTo(cx + hw, cy - hh); path.lineTo(cx - hw * 0.2f, cy - hh); path.lineTo(cx - hw, cy); path.lineTo(cx - hw * 0.2f, cy + hh); path.lineTo(cx + hw, cy + hh); }
                else { path.moveTo(cx - hw, cy - hh); path.lineTo(cx + hw * 0.2f, cy - hh); path.lineTo(cx + hw, cy); path.lineTo(cx + hw * 0.2f, cy + hh); path.lineTo(cx - hw, cy + hh); }
                path.close();
                cv.drawPath(path, fill); cv.drawPath(path, stroke);
            } else { // pill
                cv.drawRoundRect(r, r.height() / 2, r.height() / 2, fill);
                cv.drawRoundRect(r, r.height() / 2, r.height() / 2, stroke);
            }
            if (!b.label.isEmpty())
                cv.drawText(b.label, r.centerX(), r.centerY() + text.getTextSize() / 3, text);
        }
    }

    private int hit(float x, float y) {
        if (toggle.contains(x, y)) return -3;
        if (!shown) return -2;
        /* Buttons BEFORE stick zones: the generous stick capture radii used
         * to steal face/shoulder/LS/RS taps near the sticks (device log
         * showed only RS/RB registering at the profile dialog). */
        int best = -2; float bestDist = Float.MAX_VALUE;
        for (int i = 0; i < btns.length; i++) {
            RectF r = new RectF(btns[i].r);
            r.inset(-r.width() * 0.35f, -r.height() * 0.35f);
            if (!r.contains(x, y)) continue;
            float ddx = x - btns[i].r.centerX(), ddy = y - btns[i].r.centerY();
            float dist = ddx * ddx + ddy * ddy;
            if (dist < bestDist) { bestDist = dist; best = i; }
        }
        if (best >= 0) return best;
        float dx = x - stickCx, dy = y - stickCy;
        if (dx * dx + dy * dy < stickR * stickR * 2.1f) return -1;
        float rdx = x - rStickCx, rdy = y - rStickCy;
        if (rdx * rdx + rdy * rdy < rStickR * rStickR * 1.9f) return -4;
        return -2;
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        int a = e.getActionMasked(), idx = e.getActionIndex(), id = e.getPointerId(idx);
        switch (a) {
        case MotionEvent.ACTION_DOWN: case MotionEvent.ACTION_POINTER_DOWN: {
            int h = hit(e.getX(idx), e.getY(idx));
            /* BG3 PadView: never swallow touches outside the controls.
             * Hidden pad (except its toggle) lets the SDL surface/menu
             * receive the touch as mouse input. */
            if (!shown && h != -3) return false;
            if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
            android.util.Log.d("SOTTRPad", "[input] touch hit=" + h + (h >= 0 ? " btn=" + btns[h].label : "") + " x=" + (int) e.getX(idx) + " y=" + (int) e.getY(idx));
            if (h == -3) { shown = !shown; release(); invalidate(); return true; }
            owner.put(id, h);
            if (h == -2) { rsX0 = lookX = e.getX(idx); rsY0 = lookY = e.getY(idx); rsT0 = e.getEventTime(); rsMoved = false; }
            if (h >= 0) { held |= btns[h].bits; send(); }
            move(e);
            return true;
        }
        case MotionEvent.ACTION_MOVE:
            move(e);
            return true;
        case MotionEvent.ACTION_UP: case MotionEvent.ACTION_POINTER_UP: case MotionEvent.ACTION_CANCEL: {
            Integer h = owner.get(id);
            owner.remove(id);
            if (a == MotionEvent.ACTION_CANCEL || a == MotionEvent.ACTION_UP) owner.clear();
            if (h != null) {
                if (h == -1) { lx = 0; ly = 0; }
                if (h == -4) { rx = 0; ry = 0; }
                if (h == -2) {
                    if (!rsMoved && e.getEventTime() - rsT0 < 600)
                        SottrActivity.nativeTap(e.getX(idx) / getWidth(), e.getY(idx) / getHeight());
                }
            }
            /* Recompute held from remaining pointers (BG3 per-pointer
             * tracking): two fingers on one button, lifting one must not
             * release it while the other still holds. */
            held = 0;
            for (int i = 0; i < owner.size(); i++) {
                Integer oh = owner.valueAt(i);
                if (oh != null && oh >= 0) held |= btns[oh].bits;
            }
            if (owner.size() == 0) { lx = ly = rx = ry = 0; }
            send();
            return true;
        }
        }
        return true;
    }

    private void move(MotionEvent e) {
        boolean padChanged = false;
        for (int i = 0; i < e.getPointerCount(); i++) {
            Integer h = owner.get(e.getPointerId(i));
            if (h == null) continue;
            float x = e.getX(i), y = e.getY(i);
            if (h == -1) {
                float dx = (x - stickCx) / stickR, dy = (y - stickCy) / stickR, m = (float) Math.hypot(dx, dy);
                if (m > 1) { dx /= m; dy /= m; }
                if (dx != lx || -dy != ly) { lx = dx; ly = -dy; padChanged = true; }
            } else if (h == -4) {
                float dx = (x - rStickCx) / rStickR, dy = (y - rStickCy) / rStickR, m = (float) Math.hypot(dx, dy);
                if (m > 1) { dx /= m; dy /= m; }
                if (dx != rx || -dy != ry) { rx = dx; ry = -dy; padChanged = true; }
            } else if (h == -2) {
                if (Math.hypot(x - rsX0, y - rsY0) > Math.max(stickR * 0.15f, 12f)) rsMoved = true;
                if (rsMoved) SottrActivity.nativeLook((x - lookX) * LOOK_GAIN / getWidth(), (y - lookY) * LOOK_GAIN / getHeight());
                lookX = x; lookY = y;
            }
        }
        if (padChanged) send();
    }

    private void release() { owner.clear(); held = 0; lx = ly = rx = ry = 0; send(); }

    /* SOTTR's early dialogs (profile create YES/NO) prompt for keyboard
     * Enter/Esc and may not poll the pad yet, so mirror EVERY pad button
     * as a keyboard key too, so any tap registers somewhere (nativeKey is
     * logged natively): A/Menu=Enter, B=Esc, D-Pad=arrows, X=R, Y=Tab,
     * LB=Q, RB=E, LS=Shift, RS=C, View=M (map), LT=V, RT=F. XInput/WGI
     * state is still sent unchanged for gameplay. */
    private static final int[][] KEY_MAP = {
        {A, 0x0D}, {START, 0x0D}, {B, 0x1B},
        {DPAD_UP, 0x26}, {DPAD_DOWN, 0x28}, {DPAD_LEFT, 0x25}, {DPAD_RIGHT, 0x27},
        {X, 0x52}, {Y, 0x09}, {LB, 0x51}, {RB, 0x45},
        {LS, 0x10}, {RS, 0x43}, {BACK, 0x4D}, {LT, 0x56}, {RT, 0x46},
    };
    private void send() {
        if (held != prevHeld) {
            /* Per-VK edge: A and Menu share Enter, so a VK is down while
             * any button mapped to it is held; send only on VK transitions. */
            for (int i = 0; i < KEY_MAP.length; i++) {
                int[] m = KEY_MAP[i];
                boolean dup = false;
                for (int j = 0; j < i; j++) if (KEY_MAP[j][1] == m[1]) dup = true;
                if (dup) continue; // shared VK (Enter) handled by first entry
                boolean down = false, wasDown = false;
                for (int[] n : KEY_MAP) {
                    if (n[1] != m[1]) continue;
                    if ((held & n[0]) != 0) down = true;
                    if ((prevHeld & n[0]) != 0) wasDown = true;
                }
                if (down != wasDown) {
                    try { SottrActivity.nativeKey(m[1], down); } catch (Throwable ignored) { }
                }
            }
            prevHeld = held;
        }
        SottrActivity.nativeSetPad(held & 0xFFFF, (held & LT) != 0 ? 255 : 0, (held & RT) != 0 ? 255 : 0,
                (int) (lx * 32767), (int) (ly * 32767), (int) (rx * 32767), (int) (ry * 32767));
        invalidate();
    }
}
