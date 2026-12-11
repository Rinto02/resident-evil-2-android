package ch.plum.sottrrecomp;

import android.app.ActivityManager;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.BatteryManager;
import android.os.Debug;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.view.Gravity;
import android.widget.TextView;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.util.Locale;

/**
 * Slim GameHub-style performance pill: FPS | frame time | CPU% | GPU% | temp | RAM.
 * Default on, top-left, non-blocking. Tap toggles full/compact (FPS only),
 * long-press hides it for the session. FPS drops to 0 and turns red when no
 * frame has been presented for over a second, so a hang is visible at a glance.
 */
public class HudView extends TextView {
    private final Handler handler = new Handler(Looper.getMainLooper());
    private boolean compact = false;
    private boolean running = false;

    private long lastPresents = -1;
    private long lastPollMs = 0;
    private long lastCpuTicks = -1;
    private int cpuPct = -1;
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
        float d = getResources().getDisplayMetrics().density;
        setTextSize(11f);
        setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        setTextColor(Color.WHITE);
        setGravity(Gravity.CENTER_VERTICAL);
        setPadding(Math.round(10 * d), Math.round(4 * d), Math.round(10 * d), Math.round(4 * d));
        setClickable(true);
        setFocusable(false);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.argb(150, 10, 12, 16));
        bg.setCornerRadius(999f);
        bg.setStroke(Math.max(1, Math.round(d)), Color.argb(90, 255, 255, 255));
        setBackground(bg);
        setOnClickListener(v -> { compact = !compact; update(); });
        setOnLongClickListener(v -> { setVisibility(GONE); stop(); return true; });
        setText("FPS --");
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

    private void update() {
        long now = SystemClock.elapsedRealtime();
        long[] st = null;
        try { st = SottrActivity.nativeHudStats(); } catch (Throwable ignored) { }
        long presents = (st != null && st.length >= 3) ? st[0] : 0;
        long intervalUs = (st != null && st.length >= 3) ? st[1] : 0;
        long ageMs = (st != null && st.length >= 3) ? st[2] : -1;

        double fps = 0;
        if (lastPresents >= 0 && now > lastPollMs && presents > lastPresents) {
            fps = (presents - lastPresents) * 1000.0 / (now - lastPollMs);
        }
        boolean hung = presents == 0 || ageMs > 1000;
        if (hung) fps = 0;
        double frameMs = (!hung && intervalUs > 0) ? intervalUs / 1000.0
                : (fps > 0 ? 1000.0 / fps : 0);

        updateCpu(now);
        lastPresents = presents;
        lastPollMs = now;

        SpannableStringBuilder sb = new SpannableStringBuilder();
        int fpsColor = hung ? Color.rgb(255, 82, 82)
                : fps >= 50 ? Color.rgb(105, 240, 140)
                : fps >= 25 ? Color.rgb(255, 213, 79) : Color.rgb(255, 138, 101);
        append(sb, String.format(Locale.US, "%.0f FPS", fps), fpsColor);
        if (!compact) {
            append(sb, "  " + (frameMs > 0 ? String.format(Locale.US, "%.1fms", frameMs) : "--ms"),
                    Color.rgb(200, 205, 215));
            append(sb, "  CPU " + (cpuPct >= 0 ? cpuPct + "%" : "--%"), Color.rgb(130, 200, 255));
            int gpu = readGpuPct();
            append(sb, "  GPU " + (gpu >= 0 ? gpu + "%" : "--%"), Color.rgb(255, 171, 145));
            float temp = readTempC();
            append(sb, "  " + (temp > 0 ? String.format(Locale.US, "%.0f°C", temp) : "--°C"),
                    temp >= 45 ? Color.rgb(255, 82, 82) : Color.rgb(255, 213, 79));
            append(sb, "  RAM " + ramLabel(), Color.rgb(179, 157, 219));
        }
        setText(sb);
    }

    private static void append(SpannableStringBuilder sb, String s, int color) {
        int start = sb.length();
        sb.append(s);
        sb.setSpan(new ForegroundColorSpan(color), start, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
    }

    /** Process CPU as % of total device capacity, from /proc/self/stat utime+stime. */
    private void updateCpu(long now) {
        long ticks = -1;
        try (BufferedReader r = new BufferedReader(new FileReader("/proc/self/stat"))) {
            String line = r.readLine();
            if (line != null) {
                int close = line.lastIndexOf(')');
                if (close >= 0) {
                    String[] f = line.substring(close + 2).split(" ");
                    // f[0]=state(field3); utime=field14 -> f[11], stime=field15 -> f[12]
                    if (f.length > 12) ticks = Long.parseLong(f[11]) + Long.parseLong(f[12]);
                }
            }
        } catch (Throwable ignored) { }
        if (ticks >= 0 && lastCpuTicks >= 0 && lastPollMs > 0 && now > lastPollMs) {
            int cores = Math.max(1, Runtime.getRuntime().availableProcessors());
            // USER_HZ is 100 on Android.
            double pct = (ticks - lastCpuTicks) * 1000.0 / ((now - lastPollMs) * cores);
            cpuPct = (int) Math.max(0, Math.min(100, Math.round(pct)));
        }
        if (ticks >= 0) lastCpuTicks = ticks;
    }

    /** Adreno GPU busy % via KGSL/devfreq sysfs where readable; -1 when blocked. */
    private int readGpuPct() {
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
            // Formats: "73", "73 %", "73@902000000" (devfreq load)
            String t = s.trim().split("[\\s@%]")[0];
            int v = Integer.parseInt(t);
            return (v >= 0 && v <= 100) ? v : -1;
        } catch (Throwable ignored) { return -1; }
    }

    private static String readSmall(String path) {
        try (BufferedReader r = new BufferedReader(new FileReader(path))) {
            return r.readLine();
        } catch (Throwable ignored) { return null; }
    }

    /** SoC thermal zone if readable, else battery temperature. */
    private float readTempC() {
        try {
            File[] zones = new File("/sys/class/thermal").listFiles();
            float best = -1;
            if (zones != null) {
                for (File z : zones) {
                    if (!z.getName().startsWith("thermal_zone")) continue;
                    String type = readSmall(new File(z, "type").getAbsolutePath());
                    if (type == null) continue;
                    String t = type.toLowerCase(Locale.US);
                    if (!(t.contains("cpu") || t.contains("gpu") || t.contains("soc") || t.contains("apc"))) continue;
                    String v = readSmall(new File(z, "temp").getAbsolutePath());
                    if (v == null) continue;
                    float c = Float.parseFloat(v.trim());
                    if (c > 1000) c /= 1000f;
                    if (c >= 15 && c <= 115 && c > best) best = c;
                }
            }
            if (best > 0) return best;
        } catch (Throwable ignored) { }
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

    /** Process PSS against total RAM, e.g. "3.2/12G". */
    private String ramLabel() {
        try {
            double pssGb = Debug.getPss() / 1048576.0;
            ActivityManager am = (ActivityManager) getContext().getSystemService(Context.ACTIVITY_SERVICE);
            ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
            am.getMemoryInfo(mi);
            double totalGb = mi.totalMem / 1073741824.0;
            return String.format(Locale.US, "%.1f/%.0fG", pssGb, totalGb);
        } catch (Throwable ignored) { return "--"; }
    }
}
