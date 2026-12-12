package ch.plum.sottrrecomp;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.os.Handler;
import android.os.Looper;
import android.util.SparseArray;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.View;

/**
 * Native mobile touch controls for Shadow of the Tomb Raider (no Xbox pad
 * UI): a left virtual joystick and a right action cluster (jump / interact
 * / axe / crouch / scramble / sprint / aim / bow / survival instinct),
 * pause/settings/menu at top right, drag-anywhere-else camera look.
 * Internally every action drives XInput pad 0 + Windows.Gaming.Input
 * (the game sees its original Xbox controller) AND the matching keyboard
 * key, because the game asks for keyboard input at its dialogs
 * ("[Enter] YES [Esc] NO") and only reads keys via raw input.
 *
 * Context buttons: nativeInputContext() reports prompt state (cursor
 * shown = menus/dialogs, profile-create dialog likely). In context mode
 * the action cluster is replaced by YES/NO + arrows; in gameplay
 * (cursor hidden) the action cluster shows. A ⌨ toggle opens a full
 * keyboard grid linking every key the game asks for.
 */
public class PadView extends View {
    static final int DPAD_UP = 0x1, DPAD_DOWN = 0x2, DPAD_LEFT = 0x4, DPAD_RIGHT = 0x8;
    static final int START = 0x10, BACK = 0x20, LS = 0x40, RS = 0x80, LB = 0x100, RB = 0x200;
    static final int A = 0x1000, B = 0x2000, X = 0x4000, Y = 0x8000;
    static final int LT = 1 << 16, RT = 1 << 17;

    private static final int GAME = 0, CONTEXT = 1, ALWAYS = 2, KEYS = 3;

    private static final class Btn {
        final String glyph, label;
        final int bits, vk, kind;
        final RectF r = new RectF();
        Btn(String glyph, String label, int bits, int kind) { this(glyph, label, bits, 0, kind); }
        Btn(String glyph, String label, int bits, int vk, int kind) {
            this.glyph = glyph; this.label = label; this.bits = bits; this.vk = vk; this.kind = kind;
        }
    }

    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG), stroke = new Paint(Paint.ANTI_ALIAS_FLAG),
            text = new Paint(Paint.ANTI_ALIAS_FLAG), small = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Btn[] btns = {
        // gameplay action cluster (screenshot layout, right side)
        new Btn("⤴", "JUMP", A, GAME),
        new Btn("✋", "USE", X, GAME),
        new Btn("⛏", "AXE", RB, GAME),
        new Btn("⤵", "CROUCH", B, GAME),
        new Btn("≫", "DODGE", LB, GAME),
        new Btn("»", "SPRINT", LS, GAME),
        new Btn("◎", "AIM", LT, GAME),
        new Btn("➹", "BOW", RT, GAME),
        new Btn("◉", "INSTINCT", RS, GAME),
        new Btn("+", "HEAL", DPAD_UP, GAME),
        new Btn("▦", "MAP", BACK, GAME),
        // context / prompt buttons (only when the game asks for input)
        new Btn("✓", "YES", A, CONTEXT),
        new Btn("✕", "NO", B, CONTEXT),
        new Btn("▲", "", DPAD_UP, CONTEXT),
        new Btn("▼", "", DPAD_DOWN, CONTEXT),
        new Btn("◀", "", DPAD_LEFT, CONTEXT),
        new Btn("▶", "", DPAD_RIGHT, CONTEXT),
        // top-right, always
        new Btn("❚❚", "", START, ALWAYS),          // pause
        new Btn("⚙", "", 0, 0x1B, ALWAYS),         // settings = Esc
        new Btn("☰", "", BACK, ALWAYS),            // menu/map
        // keyboard grid: every key the game asks for (pure VK, no pad bit)
        new Btn("Enter", "", 0, 0x0D, KEYS), new Btn("Esc", "", 0, 0x1B, KEYS),
        new Btn("Space", "", 0, 0x20, KEYS), new Btn("Shift", "", 0, 0x10, KEYS),
        new Btn("Ctrl", "", 0, 0x11, KEYS), new Btn("Tab", "", 0, 0x09, KEYS),
        new Btn("W", "", 0, 0x57, KEYS), new Btn("A", "", 0, 0x41, KEYS),
        new Btn("S", "", 0, 0x53, KEYS), new Btn("D", "", 0, 0x44, KEYS),
        new Btn("E", "", 0, 0x45, KEYS), new Btn("F", "", 0, 0x46, KEYS),
        new Btn("Q", "", 0, 0x51, KEYS), new Btn("C", "", 0, 0x43, KEYS),
        new Btn("R", "", 0, 0x52, KEYS), new Btn("H", "", 0, 0x48, KEYS),
        new Btn("M", "", 0, 0x4D, KEYS), new Btn("V", "", 0, 0x56, KEYS),
        new Btn("1", "", 0, 0x31, KEYS), new Btn("2", "", 0, 0x32, KEYS),
        new Btn("3", "", 0, 0x33, KEYS), new Btn("4", "", 0, 0x34, KEYS),
        new Btn("↑", "", 0, 0x26, KEYS), new Btn("↓", "", 0, 0x28, KEYS),
        new Btn("←", "", 0, 0x25, KEYS), new Btn("→", "", 0, 0x27, KEYS),
    };
    private final RectF toggle = new RectF(), keysToggle = new RectF(), ctxToggle = new RectF();
    private boolean shown, keysShown, contextMode, contextForced;
    private float lookX, lookY;
    static final float LOOK_GAIN = 1.0f;
    private final SparseArray<Integer> owner = new SparseArray<>();
    private float stickCx, stickCy, stickR, lx, ly, rsX0, rsY0;
    private long rsT0;
    private boolean rsMoved;
    private int held, stickBits;
    private final boolean[] vkDown = new boolean[256];
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable contextPoll = new Runnable() {
        @Override public void run() {
            if (!contextForced) {
                try {
                    int ctx = SottrActivity.nativeInputContext();
                    boolean want = (ctx & 3) != 0; // cursor shown or profile prompt
                    if (want != contextMode) { contextMode = want; invalidate(); }
                } catch (Throwable ignored) { }
            }
            handler.postDelayed(this, 400);
        }
    };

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
        stroke.setColor(Color.argb(110, 255, 255, 255));
        text.setColor(Color.argb(240, 255, 255, 255));
        text.setTypeface(Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD));
        text.setTextAlign(Paint.Align.CENTER);
        small.setColor(Color.argb(220, 255, 255, 255));
        small.setTypeface(Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD));
        small.setTextAlign(Paint.Align.CENTER);
        handler.postDelayed(contextPoll, 600);
    }

    private void place(int i, float cx, float cy, float r) {
        btns[i].r.set(cx - r, cy - r, cx + r, cy + r);
    }

    @Override protected void onSizeChanged(int w, int h, int ow, int oh) {
        float u = Math.min(w, h) / 12f;
        stickR = u * 1.55f; stickCx = u * 2.3f; stickCy = h - u * 2.6f;
        // right action cluster, big JUMP like the reference screenshot
        place(0, w - u * 2.8f, h - u * 3.0f, u * 1.02f);   // JUMP
        place(1, w - u * 4.8f, h - u * 4.7f, u * 0.76f);   // USE
        place(2, w - u * 1.8f, h - u * 6.0f, u * 0.70f);   // AXE
        place(3, w - u * 6.4f, h - u * 3.3f, u * 0.70f);   // CROUCH
        place(4, w - u * 1.45f, h - u * 4.15f, u * 0.70f); // DODGE
        place(5, w - u * 1.7f, h - u * 1.5f, u * 0.70f);   // SPRINT
        place(6, w - u * 6.1f, h - u * 1.5f, u * 0.70f);   // AIM
        place(7, w - u * 4.4f, h - u * 1.5f, u * 0.76f);   // BOW
        place(8, w - u * 7.8f, h - u * 1.5f, u * 0.66f);   // INSTINCT
        place(9, w - u * 6.6f, h - u * 5.3f, u * 0.54f);   // HEAL
        place(10, u * 1.0f, u * 3.4f, u * 0.60f);           // MAP (left, below keys toggle)
        // context YES/NO + arrows, bottom centre
        place(11, w / 2f + u * 1.9f, h - u * 2.3f, u * 0.95f); // YES
        place(12, w / 2f - u * 1.9f, h - u * 2.3f, u * 0.95f); // NO
        float ax = w / 2f, ay = h - u * 5.2f, ar = u * 0.52f, ad = u * 1.05f;
        place(13, ax, ay - ad, ar); place(14, ax, ay + ad, ar);
        place(15, ax - ad, ay, ar); place(16, ax + ad, ay, ar);
        // top right pause / settings / menu (below the HUD pill)
        place(17, w - u * 2.5f, u * 2.0f, u * 0.62f);
        place(18, w - u * 1.05f, u * 2.0f, u * 0.62f);
        place(19, w - u * 1.05f, u * 3.45f, u * 0.62f);
        // keyboard grid, bottom centre rows
        int cols = 9;
        float kw = u * 1.55f, kh = u * 0.95f;
        float x0 = w / 2f - cols * kw / 2f, y0 = h - u * 4.4f;
        for (int i = 20; i < btns.length; i++) {
            int k = i - 20, col = k % cols, row = k / cols;
            btns[i].r.set(x0 + col * kw + 3, y0 + row * kh + 3,
                    x0 + (col + 1) * kw - 3, y0 + (row + 1) * kh - 3);
        }
        toggle.set(w / 2f - u * 0.95f, u * 0.25f, w / 2f + u * 0.95f, u * 0.95f);
        keysToggle.set(u * 0.35f, u * 0.35f, u * 1.65f, u * 1.25f);
        ctxToggle.set(u * 0.35f, u * 1.55f, u * 1.65f, u * 2.45f);
        text.setTextSize(u * 0.52f);
        small.setTextSize(u * 0.30f);
    }

    private boolean visible(Btn b) {
        if (!shown) return false;
        if (b.kind == ALWAYS) return true;
        if (b.kind == KEYS) return keysShown;
        if (keysShown) return false;
        return b.kind == (contextMode ? CONTEXT : GAME);
    }

    @Override protected void onDraw(Canvas cv) {
        fill.setColor(Color.argb(70, 0, 0, 0));
        cv.drawRoundRect(toggle, toggle.height() / 2, toggle.height() / 2, fill);
        small.setTextSize(Math.max(22f, toggle.height() * 0.42f));
        cv.drawText(shown ? "Touch ✕" : "Touch", toggle.centerX(), toggle.centerY() + small.getTextSize() / 3, small);
        if (!shown) return;
        // ⌨ and prompt toggles, top left
        for (int i = 0; i < 2; i++) {
            RectF r = i == 0 ? keysToggle : ctxToggle;
            boolean on = i == 0 ? keysShown : contextMode;
            fill.setColor(on ? Color.argb(120, 255, 255, 255) : Color.argb(48, 0, 0, 0));
            cv.drawRoundRect(r, r.height() * 0.28f, r.height() * 0.28f, fill);
            cv.drawRoundRect(r, r.height() * 0.28f, r.height() * 0.28f, stroke);
            cv.drawText(i == 0 ? "⌨ Keys" : "✓/✕", r.centerX(), r.centerY() + small.getTextSize() / 3, small);
        }
        // left joystick: glass ring, direction ticks, light knob
        fill.setColor(Color.argb(34, 255, 255, 255));
        cv.drawCircle(stickCx, stickCy, stickR, fill);
        cv.drawCircle(stickCx, stickCy, stickR, stroke);
        small.setTextSize(stickR * 0.24f);
        cv.drawText("▲", stickCx, stickCy - stickR * 0.72f, small);
        cv.drawText("▼", stickCx, stickCy + stickR * 0.88f, small);
        cv.drawText("◀", stickCx - stickR * 0.82f, stickCy + small.getTextSize() / 3, small);
        cv.drawText("▶", stickCx + stickR * 0.82f, stickCy + small.getTextSize() / 3, small);
        fill.setColor(Color.argb(130, 255, 255, 255));
        cv.drawCircle(stickCx + lx * stickR * 0.55f, stickCy - ly * stickR * 0.55f, stickR * 0.40f, fill);
        for (Btn b : btns) {
            if (!visible(b)) continue;
            boolean down = (b.bits != 0 && (held & b.bits) != 0) || (b.vk != 0 && vkDown[b.vk]);
            fill.setColor(down ? Color.argb(130, 255, 255, 255) : Color.argb(46, 0, 0, 0));
            RectF r = b.r;
            if (b.kind == KEYS || b.kind == ALWAYS) {
                cv.drawRoundRect(r, r.height() * 0.28f, r.height() * 0.28f, fill);
                cv.drawRoundRect(r, r.height() * 0.28f, r.height() * 0.28f, stroke);
            } else {
                cv.drawOval(r, fill);
                cv.drawOval(r, stroke);
            }
            float gs = Math.min(r.width(), r.height()) * (b.kind == KEYS ? 0.34f : 0.44f);
            text.setTextSize(gs);
            float gy = b.label.isEmpty() ? r.centerY() + gs / 3 : r.centerY() + gs * 0.18f;
            cv.drawText(b.glyph, r.centerX(), gy, text);
            if (!b.label.isEmpty()) {
                small.setTextSize(Math.min(r.width(), r.height()) * 0.20f);
                cv.drawText(b.label, r.centerX(), r.centerY() + r.height() * 0.34f, small);
            }
        }
    }

    private int hit(float x, float y) {
        if (toggle.contains(x, y)) return -3;
        if (!shown) return -2;
        if (keysToggle.contains(x, y)) return -5;
        if (ctxToggle.contains(x, y)) return -6;
        int best = -2; float bestDist = Float.MAX_VALUE;
        for (int i = 0; i < btns.length; i++) {
            if (!visible(btns[i])) continue;
            RectF r = new RectF(btns[i].r);
            r.inset(-r.width() * 0.30f, -r.height() * 0.30f);
            if (!r.contains(x, y)) continue;
            float ddx = x - btns[i].r.centerX(), ddy = y - btns[i].r.centerY();
            float dist = ddx * ddx + ddy * ddy;
            if (dist < bestDist) { bestDist = dist; best = i; }
        }
        if (best >= 0) return best;
        float dx = x - stickCx, dy = y - stickCy;
        if (dx * dx + dy * dy < stickR * stickR * 2.1f) return -1;
        return -2;
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        int a = e.getActionMasked(), idx = e.getActionIndex(), id = e.getPointerId(idx);
        switch (a) {
        case MotionEvent.ACTION_DOWN: case MotionEvent.ACTION_POINTER_DOWN: {
            int h = hit(e.getX(idx), e.getY(idx));
            if (!shown && h != -3) return false;
            if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
            android.util.Log.d("SOTTRPad", "[input] touch hit=" + h
                    + (h >= 0 ? " btn=" + btns[h].glyph + "/" + btns[h].label : "")
                    + " ctx=" + contextMode + " x=" + (int) e.getX(idx) + " y=" + (int) e.getY(idx));
            if (h == -3) { shown = !shown; release(); invalidate(); return true; }
            if (h == -5) { keysShown = !keysShown; release(); invalidate(); return true; }
            if (h == -6) { contextForced = true; contextMode = !contextMode; release(); invalidate(); return true; }
            owner.put(id, h);
            if (h == -2) { rsX0 = lookX = e.getX(idx); rsY0 = lookY = e.getY(idx); rsT0 = e.getEventTime(); rsMoved = false; }
            recompute();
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
            if (h != null && h == -2 && !rsMoved && e.getEventTime() - rsT0 < 600)
                SottrActivity.nativeTap(e.getX(idx) / getWidth(), e.getY(idx) / getHeight());
            if (owner.size() == 0) { lx = ly = 0; }
            recompute();
            return true;
        }
        }
        return true;
    }

    private void move(MotionEvent e) {
        boolean changed = false;
        for (int i = 0; i < e.getPointerCount(); i++) {
            Integer h = owner.get(e.getPointerId(i));
            if (h == null) continue;
            float x = e.getX(i), y = e.getY(i);
            if (h == -1) {
                float dx = (x - stickCx) / stickR, dy = (y - stickCy) / stickR, m = (float) Math.hypot(dx, dy);
                if (m > 1) { dx /= m; dy /= m; }
                if (dx != lx || -dy != ly) { lx = dx; ly = -dy; changed = true; }
            } else if (h == -2) {
                if (Math.hypot(x - rsX0, y - rsY0) > Math.max(stickR * 0.15f, 12f)) rsMoved = true;
                if (rsMoved) SottrActivity.nativeLook((x - lookX) * LOOK_GAIN / getWidth(), (y - lookY) * LOOK_GAIN / getHeight());
                lookX = x; lookY = y;
            }
        }
        // In menus/prompts the joystick also drives arrows/D-pad.
        int sb = 0;
        if (contextMode) {
            if (ly > 0.55f) sb |= DPAD_UP;
            if (ly < -0.55f) sb |= DPAD_DOWN;
            if (lx < -0.55f) sb |= DPAD_LEFT;
            if (lx > 0.55f) sb |= DPAD_RIGHT;
        }
        if (sb != stickBits) { stickBits = sb; changed = true; }
        if (changed) recompute();
    }

    private void release() { owner.clear(); lx = ly = 0; stickBits = 0; recompute(); }

    /* Every action also sends its keyboard key: dialogs prompt for
     * Enter/Esc, gameplay keys are Space/E/F/C/Q/Shift/Tab/M/H/R/1-4.
     * A/JUMP/YES = Enter+Space, B/CROUCH/NO = Esc+C, USE = E, AXE = F,
     * DODGE/SPRINT = Shift, INSTINCT = Q, MAP = M, AIM = right mouse,
     * BOW = left mouse (VK 0x01/0x02 routed to nativeMouseButton). */
    private static final int[][] KEY_MAP = {
        {A, 0x0D}, {A, 0x20}, {START, 0x1B}, {B, 0x1B}, {B, 0x43},
        {DPAD_UP, 0x26}, {DPAD_DOWN, 0x28}, {DPAD_LEFT, 0x25}, {DPAD_RIGHT, 0x27},
        {X, 0x45}, {RB, 0x46}, {LB, 0x10}, {LS, 0x10}, {RS, 0x51},
        {BACK, 0x4D}, {LT, 0x02}, {RT, 0x01}, {Y, 0x09},
    };
    private void recompute() {
        held = stickBits;
        boolean[] want = new boolean[256];
        for (int i = 0; i < owner.size(); i++) {
            Integer oh = owner.valueAt(i);
            if (oh == null || oh < 0) continue;
            held |= btns[oh].bits;
            if (btns[oh].vk != 0) want[btns[oh].vk] = true;
        }
        for (int[] m : KEY_MAP) if ((held & m[0]) != 0) want[m[1]] = true;
        // HEAL (dpad-up in gameplay) also presses H.
        if (!contextMode && (held & DPAD_UP) != 0) want[0x48] = true;
        for (int vk = 0; vk < 256; vk++) {
            if (want[vk] != vkDown[vk]) {
                vkDown[vk] = want[vk];
                try {
                    if (vk == 0x01 || vk == 0x02) SottrActivity.nativeMouseButton(vk, want[vk]);
                    else SottrActivity.nativeKey(vk, want[vk]);
                } catch (Throwable ignored) { }
            }
        }
        SottrActivity.nativeSetPad(held & 0xFFFF, (held & LT) != 0 ? 255 : 0, (held & RT) != 0 ? 255 : 0,
                (int) (lx * 32767), (int) (ly * 32767), 0, 0);
        invalidate();
    }
}
