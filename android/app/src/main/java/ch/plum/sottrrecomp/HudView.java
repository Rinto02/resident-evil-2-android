package ch.plum.sottrrecomp;

import android.app.ActivityManager;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Typeface;
import android.os.BatteryManager;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.View;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.util.Locale;

/**
 * GameHub-style slim performance bar: dark blue strip, actual-driver badge, FPS,
 * segmented CPU / GPU / RAM bars with %, CPU temp + battery temp.
 * Default on. Tap toggles full/compact (badge+FPS), long-press hides.
 * FPS turns red at 0 when no frame presented for >1s (hang visible).
 * GPU% comes from the native KGSL memstore sampler (sysfs is blocked on
 * the test device); sysfs is only a fallback.
 */
public class HudView extends View {
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private boolean compact = false;
    private boolean running = false;

    private double fps = 0, frameMs = 0;
    private boolean hung = true;
    private int cpuPct = -1, gpuPct = -1, ramPct = -1;
    private float cpuTemp = -1, battTemp = -1;
    private String badge = "VULKAN";

    private long lastPresents = -1, lastPollMs = 0, lastCpuTicks = -1;
    private String gpuPath = null;
    private boolean gpuProbed = false;

    private final Runnable poll = new Runnable() {
        @Override public void run() {
            if (!running) return;
            update();
            handler.postDelayed(this, 500);
        }
    };

    public HudView(Context ctx) {
        super(ctx);
        setClickable(true);
        setFocusable(false);
        setOnClickListener(v -> { compact = !compact; requestLayout(); invalidate(); });
        setOnLongClickListener(v -> { setVisibility(GONE); stop(); return true; });
    }

    public void start() {
        if (running) return;
        running = true;
        handler.post(poll);
    }

    public void stop() {
        running = false;
        handler.removeCallbacks(poll);
    }

    @Override protected void onDetachedFromWindow() {
        stop();
        super.onDetachedFromWindow();
    }

    private float dp(float v) { return v * getResources().getDisplayMetrics().density; }

    @Override protected void onMeasure(int wSpec, int hSpec) {
        int w = MeasureSpec.getSize(wSpec);
        
        setMeasuredDimension(compact ? (int) dp(210) : Math.min(w, (int) dp(830)), (int) dp(28));
    }

    private void update() {
        long now = SystemClock.elapsedRealtime();
        long[] st = null;
        try { st = SottrActivity.nativeHudStats(); } catch (Throwable ignored) { }
        long presents = (st != null && st.length >= 3) ? st[0] : 0;
        long intervalUs = (st != null && st.length >= 3) ? st[1] : 0;
        long ageMs = (st != null && st.length >= 3) ? st[2] : -1;
        int nativeGpu = (st != null && st.length >= 4) ? (int) st[3] : -1;

        fps = 0;
        if (lastPresents >= 0 && now > lastPollMs && presents > lastPresents) {
            fps = (presents - lastPresents) * 1000.0 / (now - lastPollMs);
        }
        hung = presents == 0 || ageMs > 1000;
        if (hung) fps = 0;
        frameMs = (!hung && intervalUs > 0) ? intervalUs / 1000.0 : (fps > 0 ? 1000.0 / fps : 0);

        updateCpu(now);
        gpuPct = nativeGpu >= 0 ? nativeGpu : readGpuSysfs();
        ramPct = readRamPct();
        try {
            String b = SottrActivity.nativeHudBadge();
            if (b != null && !b.isEmpty()) {
                b = b.toUpperCase(Locale.US);
                if (b.length() > 24) b = b.substring(0, 24);
                if (!b.equals(badge)) { badge = b; requestLayout(); }
            }
        } catch (Throwable ignored) { }
        cpuTemp = readCpuTemp();
        battTemp = readBattTemp();
        lastPresents = presents;
        lastPollMs = now;
        invalidate();
    }

    @Override protected void onDraw(Canvas c) {
        float w = getWidth(), h = getHeight();
        // Dark blue bar with subtle scanlines
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(Color.argb(205, 8, 22, 38));
        c.drawRect(0, 0, w, h, paint);
        paint.setColor(Color.argb(28, 120, 200, 255));
        for (float y = dp(3); y < h; y += dp(4)) c.drawRect(0, y, w, y + 1, paint);
        // Cyan corner brackets
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(dp(2));
        paint.setColor(Color.rgb(110, 210, 250));
        float cl = dp(10);
        Path p = new Path();
        p.moveTo(1, cl); p.lineTo(1, 1); p.lineTo(cl, 1);
        p.moveTo(w - cl, 1); p.lineTo(w - 1, 1); p.lineTo(w - 1, cl);
        p.moveTo(w - 1, h - cl); p.lineTo(w - 1, h - 1); p.lineTo(w - cl, h - 1);
        p.moveTo(cl, h - 1); p.lineTo(1, h - 1); p.lineTo(1, h - cl);
        c.drawPath(p, paint);

        float x = dp(10);
        float mid = h / 2f;
        // DXVK badge
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(Color.rgb(140, 220, 252));
        paint.setTypeface(Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD));
        paint.setTextSize(dp(9));
        float badgeW = paint.measureText(badge) + dp(14), badgeH = dp(17);
        c.drawRect(x, mid - badgeH / 2, x + badgeW, mid + badgeH / 2, paint);
        paint.setColor(Color.rgb(8, 30, 48));
        paint.setTypeface(Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD));
        paint.setTextSize(dp(9));
        paint.setTextAlign(Paint.Align.CENTER);
        c.drawText(badge, x + badgeW / 2, mid + dp(3.5f), paint);
        x += badgeW + dp(9);

        // Big FPS
        paint.setTextAlign(Paint.Align.LEFT);
        paint.setColor(hung ? Color.rgb(255, 82, 82) : Color.WHITE);
        paint.setTypeface(Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD));
        paint.setTextSize(dp(14));
        String fpsStr = String.format(Locale.US, "%03.0f", Math.min(999, fps));
        c.drawText(fpsStr, x, mid + dp(7), paint);
        float fpsW = paint.measureText(fpsStr);
        paint.setTextSize(dp(8));
        paint.setColor(Color.rgb(140, 220, 252));
        c.drawText("FPS", x + fpsW + dp(3), mid - dp(2), paint);
        paint.setColor(Color.rgb(255, 213, 79));
        paint.setTextSize(dp(8));
        c.drawText(frameMs > 0 ? String.format(Locale.US, "⚡%.1fms", frameMs) : "⚡--ms",
                x + fpsW + dp(3), mid + dp(8), paint);
        x += fpsW + dp(42);
        if (compact) return;

        x = separator(c, x, h);
        x = metric(c, x, mid, "CPU", cpuPct);
        x = metric(c, x, mid, "GPU", gpuPct);
        x = metric(c, x, mid, "RAM", ramPct);
        x = separator(c, x, h);
        x = temp(c, x, mid, "CPU", cpuTemp, Color.rgb(255, 179, 64));
        temp(c, x, mid, "Battery", battTemp, Color.rgb(140, 220, 252));
    }

    private float separator(Canvas c, float x, float h) {
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(Color.argb(110, 140, 220, 252));
        c.drawRect(x, dp(5), x + 1, h - dp(5), paint);
        return x + dp(10);
    }

    /** Label + 8 slanted segment bars + % value. Returns next x. */
    private float metric(Canvas c, float x, float mid, String label, int pct) {
        paint.setTypeface(Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD));
        paint.setTextSize(dp(10));
        paint.setColor(Color.rgb(140, 220, 252));
        c.drawText(label, x, mid + dp(3.5f), paint);
        x += paint.measureText(label) + dp(7);
        int lit = pct < 0 ? 0 : (int) Math.round(pct / 100.0 * 8);
        float bw = dp(3), gap = dp(2), bh = dp(11), slant = dp(2);
        for (int i = 0; i < 8; i++) {
            paint.setColor(i < lit ? Color.rgb(110, 210, 250) : Color.argb(70, 110, 160, 200));
            Path seg = new Path();
            float sx = x + i * (bw + gap);
            seg.moveTo(sx + slant, mid - bh / 2);
            seg.lineTo(sx + slant + bw, mid - bh / 2);
            seg.lineTo(sx + bw, mid + bh / 2);
            seg.lineTo(sx, mid + bh / 2);
            seg.close();
            c.drawPath(seg, paint);
        }
        x += 8 * (bw + gap) + dp(5);
        paint.setTextSize(dp(14));
        paint.setColor(Color.WHITE);
        String v = pct >= 0 ? String.valueOf(pct) : "--";
        c.drawText(v, x, mid + dp(5), paint);
        return x + paint.measureText(v) + dp(11);
    }

    private float temp(Canvas c, float x, float mid, String label, float t, int color) {
        paint.setTypeface(Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD));
        paint.setTextSize(dp(10));
        paint.setColor(Color.rgb(140, 220, 252));
        c.drawText(label, x, mid + dp(3.5f), paint);
        x += paint.measureText(label) + dp(6);
        paint.setTextSize(dp(14));
        paint.setColor(t >= 55 ? Color.rgb(255, 82, 82) : color);
        String v = t > 0 ? String.format(Locale.US, "%.0f°", t) : "--°";
        c.drawText(v, x, mid + dp(5), paint);
        return x + paint.measureText(v) + dp(11);
    }

    /** Process CPU as % of total device capacity, from /proc/self/stat. */
    private void updateCpu(long now) {
        long ticks = -1;
        try (BufferedReader r = new BufferedReader(new FileReader("/proc/self/stat"))) {
            String line = r.readLine();
            if (line != null) {
                int close = line.lastIndexOf(')');
                if (close >= 0) {
                    String[] f = line.substring(close + 2).split(" ");
                    if (f.length > 12) ticks = Long.parseLong(f[11]) + Long.parseLong(f[12]);
                }
            }
        } catch (Throwable ignored) { }
        if (ticks >= 0 && lastCpuTicks >= 0 && lastPollMs > 0 && now > lastPollMs) {
            int cores = Math.max(1, Runtime.getRuntime().availableProcessors());
            double pct = (ticks - lastCpuTicks) * 1000.0 / ((now - lastPollMs) * cores);
            cpuPct = (int) Math.max(0, Math.min(100, Math.round(pct)));
        }
        if (ticks >= 0) lastCpuTicks = ticks;
    }

    private int readRamPct() {
        try {
            ActivityManager am = (ActivityManager) getContext().getSystemService(Context.ACTIVITY_SERVICE);
            ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
            am.getMemoryInfo(mi);
            if (mi.totalMem > 0) return (int) Math.round((mi.totalMem - mi.availMem) * 100.0 / mi.totalMem);
        } catch (Throwable ignored) { }
        return -1;
    }

    private float readCpuTemp() {
        try {
            File[] zones = new File("/sys/class/thermal").listFiles();
            float best = -1;
            if (zones != null) {
                for (File z : zones) {
                    if (!z.getName().startsWith("thermal_zone")) continue;
                    String type = readSmall(new File(z, "type").getAbsolutePath());
                    if (type == null) continue;
                    String t = type.toLowerCase(Locale.US);
                    if (!(t.contains("cpu") || t.contains("soc") || t.contains("apc"))) continue;
                    String v = readSmall(new File(z, "temp").getAbsolutePath());
                    if (v == null) continue;
                    float c = Float.parseFloat(v.trim());
                    if (c > 1000) c /= 1000f;
                    if (c >= 15 && c <= 115 && c > best) best = c;
                }
            }
            return best;
        } catch (Throwable ignored) { return -1; }
    }

    private float readBattTemp() {
        try {
            Intent i = getContext().registerReceiver(null,
                    new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
            if (i != null) {
                int t = i.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, -1);
                if (t > 0) return t / 10f;
            }
        } catch (Throwable ignored) { }
        return -1;
    }

    /** Fallback only: KGSL/devfreq sysfs (blocked on test device, native sampler is primary). */
    private int readGpuSysfs() {
        if (!gpuProbed) {
            gpuProbed = true;
            String[] candidates = {
                "/sys/class/kgsl/kgsl-3d0/gpu_busy_percentage",
                "/sys/class/kgsl/kgsl-3d0/devfreq/gpu_load",
                "/sys/class/kgsl/kgsl-3d0/gpu_load",
            };
            for (String p : candidates) {
                if (parsePct(readSmall(p)) >= 0) { gpuPath = p; break; }
            }
            if (gpuPath == null) {
                try {
                    File[] devfreq = new File("/sys/class/devfreq").listFiles();
                    if (devfreq != null) {
                        for (File f : devfreq) {
                            String n = f.getName().toLowerCase(Locale.US);
                            if (n.contains("gpu") || n.contains("kgsl") || n.contains("3d")) {
                                String p = new File(f, "load").getAbsolutePath();
                                if (parsePct(readSmall(p)) >= 0) { gpuPath = p; break; }
                            }
                        }
                    }
                } catch (Throwable ignored) { }
            }
        }
        return gpuPath != null ? parsePct(readSmall(gpuPath)) : -1;
    }

    private static int parsePct(String s) {
        if (s == null) return -1;
        try {
            int v = Integer.parseInt(s.trim().split("[\\s@%]")[0]);
            return (v >= 0 && v <= 100) ? v : -1;
        } catch (Throwable ignored) { return -1; }
    }

    private static String readSmall(String path) {
        try (BufferedReader r = new BufferedReader(new FileReader(path))) {
            return r.readLine();
        } catch (Throwable ignored) { return null; }
    }
}
