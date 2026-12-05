package panel.btbridge;

import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.os.BatteryManager;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.text.format.DateFormat;
import android.util.Log;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.Date;

/**
 * A bold, bright clock over the panel when nobody is using it: no keyboard or mouse input on the PC (the bridge sends
 * the PC's idle time in IDLE frames) and no touch on the phone, both for the chosen minutes (5 by default). A touch on
 * the phone, or input on the PC, brings the panel back. When the PC is gone (link down, or PhoneBox not answering on
 * it) the clock shows after 20 s with the reason; a touch hides it for 30 s. PhoneBox itself keeps the PC's last readings
 * on screen without the PC, so they looked frozen: 3 s into such an outage, with PhoneBox in front, its panel is started
 * afresh (see clearPanel), so every page's readings are empty until the PC is back. Drawn as an overlay (the same permission as the camera band); phone touches are seen by a 1-pixel overlay that
 * receives ACTION_OUTSIDE for touches anywhere else, and reads nothing of them.
 */
final class IdleClock {
    static final String PREF = "idle_clock", PREF_MIN = "idle_clock_minutes";
    private static final int TEXT = 0xFFF1F5F7, MUTED = 0xFF9FB0B6, ACCENT = 0xFF2DD4BF;
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    /** How long the PC may be gone before the clock shows, and how long a touch keeps that clock away. */
    private static final long OFFLINE_AFTER_MS = 20_000, OFFLINE_TOUCH_MS = 30_000;
    private static View view, watcher;
    private static TextView time, date, note;
    private static BatteryView battery;
    private static boolean linkUp, agentUp = true, started;
    private static String offlineNote = "PC not connected";
    private static long offlineSince; // SystemClock.elapsedRealtime() when the PC went away; 0 while it is there
    /** How long the PC may be gone before PhoneBox's panel is started afresh (a link that drops and is back sooner, no). */
    private static final long CLEAR_AFTER_MS = 3000;
    /** Whether PhoneBox's panel shows nothing old: restarted in this outage, or no PC data yet since this app started. */
    private static boolean panelClear = true;
    /** The app in front, from the Control center's window events (the system UI and this app's own windows left out). */
    private static String front = Lockdown.PHONEBOX;
    private static long lastTouch = SystemClock.elapsedRealtime();
    private static int pcIdle; // seconds, from the last IDLE frame
    private static Runnable tickRun;

    private IdleClock() { }

    static boolean wanted(Context c) { return prefs(c).getBoolean(PREF, true); }
    static void setWanted(Context c, boolean on) {
        prefs(c).edit().putBoolean(PREF, on).apply();
        Context a = c.getApplicationContext();
        MAIN.post(() -> evaluate(a));
    }
    static int minutes(Context c) { return prefs(c).getInt(PREF_MIN, 5); }
    private static android.content.SharedPreferences prefs(Context c) { return c.getSharedPreferences(BridgeService.PREFS, Context.MODE_PRIVATE); }

    /** Starts the touch watcher and the check every 5 s (BridgeService.onCreate; safe to call again). */
    static void start(Context ctx) {
        Context c = ctx.getApplicationContext();
        MAIN.post(() -> {
            if (started) return;
            started = true;
            addWatcher(c);
            Runnable check = new Runnable5(c);
            MAIN.post(check);
        });
    }

    /** The check every 5 s: the phone's idle time grows without any frame from the PC. */
    static final class Runnable5 implements Runnable {
        private final Context c;
        Runnable5(Context c) { this.c = c; }
        @Override public void run() { evaluate(c); MAIN.postDelayed(this, 5000); }
    }

    private static void addWatcher(Context c) {
        if (watcher != null || !Settings.canDrawOverlays(c)) return;
        View w = new View(c);
        w.setOnTouchListener((v, e) -> {
            if (e.getActionMasked() == MotionEvent.ACTION_OUTSIDE || e.getActionMasked() == MotionEvent.ACTION_DOWN) touched(c);
            return false;
        });
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(1, 1,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                        | WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH,
                PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.TOP | Gravity.START;
        lp.setTitle("PanelTouchWatcher");
        try { ((WindowManager) c.getSystemService(Context.WINDOW_SERVICE)).addView(w, lp); watcher = w; }
        catch (Exception e) { Log.w(BridgeService.TAG, "touch watcher: " + e.getMessage()); }
    }

    /** A touch on the phone (main thread): the panel is in use. */
    private static void touched(Context c) {
        lastTouch = SystemClock.elapsedRealtime();
        if (view != null) hide();
    }

    /** The link to the PC is down (any thread). */
    static void onLinkDown(Context ctx) {
        Context c = ctx.getApplicationContext();
        MAIN.post(() -> { linkUp = false; away(c, "PC not connected"); });
    }

    /** The link is back (any thread). */
    static void onLinkUp(Context ctx) {
        Context c = ctx.getApplicationContext();
        MAIN.post(() -> { linkUp = true; agentUp = true; offlineSince = 0; panelClear = false; evaluate(c); });
    }

    /** Whether PhoneBox's agent answers on the PC, from the PC bridge (any thread); the link itself may be fine. */
    static void onAgentState(Context ctx, boolean up) {
        Context c = ctx.getApplicationContext();
        MAIN.post(() -> {
            if (up == agentUp) return;
            agentUp = up;
            if (!up) away(c, "PhoneBox is not running on the PC");
            else if (linkUp) { offlineSince = 0; panelClear = false; evaluate(c); }
        });
    }

    private static void away(Context c, String why) {
        offlineNote = why;
        if (offlineSince == 0) offlineSince = SystemClock.elapsedRealtime();
        MAIN.postDelayed(() -> clearPanel(c), CLEAR_AFTER_MS + 50);
        evaluate(c);
    }

    /** Another app came to the front (main thread, from the Control center's accessibility events). */
    static void onFrontApp(Context ctx, String pkg) {
        if (pkg.equals("com.android.systemui") || pkg.equals(ctx.getPackageName())) return; // pull-down, this app's overlays
        front = pkg;
        clearPanel(ctx.getApplicationContext()); // PhoneBox back in front during an outage: cleared now
    }

    /**
     * With the PC gone for CLEAR_AFTER_MS and PhoneBox in front, starts PhoneBox's panel afresh, once per outage. PhoneBox
     * keeps the last readings it had (CPU, charts, AI quotas, sessions, processes, media) when nothing more comes; a fresh
     * panel has only its saved layout, so every reading is empty ("PC not connected") until the PC answers again, which
     * fills them in by itself. Not while another app is in front: then it happens when PhoneBox comes back.
     */
    private static void clearPanel(Context c) {
        if (panelClear || offlineSince == 0 || SystemClock.elapsedRealtime() - offlineSince < CLEAR_AFTER_MS || !Lockdown.PHONEBOX.equals(front)) return;
        panelClear = true;
        try {
            c.startActivity(new Intent().setComponent(Lockdown.PHONEBOX_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK));
            Log.i(BridgeService.TAG, "PC gone: PhoneBox's panel started afresh (" + offlineNote + ")");
        } catch (Exception e) { Log.w(BridgeService.TAG, "panel restart: " + e.getMessage()); }
    }

    /** The PC's idle time from the bridge (any thread). */
    static void onPcIdle(Context ctx, int seconds) {
        Context c = ctx.getApplicationContext();
        MAIN.post(() -> { pcIdle = seconds; evaluate(c); });
    }

    /** Shows or hides the clock from the PC's and the phone's idle times and whether the PC is there (main thread). */
    private static void evaluate(Context c) {
        long now = SystemClock.elapsedRealtime();
        long phoneIdleMs = now - lastTouch;
        boolean show;
        String text;
        if (offlineSince != 0) {
            show = now - offlineSince >= OFFLINE_AFTER_MS && phoneIdleMs >= OFFLINE_TOUCH_MS;
            text = offlineNote;
        } else {
            long idleMs = Math.min(pcIdle * 1000L, phoneIdleMs);
            show = idleMs >= minutes(c) * 60_000L;
            text = "";
        }
        if (show && wanted(c)) show(c, text); else hide();
    }

    private static void show(Context c, String text) {
        if (NoteCard.showing() || ApprovalCard.showing()) return; // an agent's note or question stays in front
        if (view == null) {
            if (!Settings.canDrawOverlays(c)) return;
            LinearLayout root = new LinearLayout(c);
            root.setOrientation(LinearLayout.VERTICAL);
            root.setGravity(Gravity.CENTER);
            root.setBackgroundColor(Color.BLACK);
            root.setForceDarkAllowed(false);
            time = text(c, 150, TEXT, Typeface.create("sans-serif-medium", Typeface.BOLD));
            time.setIncludeFontPadding(false);
            date = text(c, 26, ACCENT, Typeface.create("sans-serif-medium", Typeface.NORMAL));
            LinearLayout row = new LinearLayout(c);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            battery = new BatteryView(c);
            row.addView(battery, new LinearLayout.LayoutParams(dp(c, 74), dp(c, 34)));
            note = text(c, 18, MUTED, Typeface.DEFAULT);
            note.setPadding(dp(c, 18), 0, 0, 0);
            row.addView(note);
            root.addView(time);
            root.addView(date);
            LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            rp.topMargin = dp(c, 22);
            root.addView(row, rp);
            root.setOnClickListener(v -> touched(c));
            WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                    WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
                    WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                            | WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON,
                    PixelFormat.OPAQUE);
            lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
            lp.setTitle("IdleClock");
            try {
                ((WindowManager) c.getSystemService(Context.WINDOW_SERVICE)).addView(root, lp);
                view = root;
                tickRun = () -> tick(c);
                tick(c);
            } catch (Exception e) { Log.w(BridgeService.TAG, "idle clock: " + e.getMessage()); view = null; return; }
        }
        // only the reason the PC is gone; an idle panel needs no words
        note.setText(text);
        note.setVisibility(text.isEmpty() ? View.GONE : View.VISIBLE);
    }

    private static void tick(Context c) {
        if (view == null) return;
        Date now = new Date();
        time.setText(DateFormat.format(DateFormat.is24HourFormat(c) ? "HH:mm" : "h:mm", now));
        date.setText(DateFormat.format("EEEE d MMMM", now));
        Intent b = c.registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        if (b != null) {
            int level = b.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) * 100 / Math.max(1, b.getIntExtra(BatteryManager.EXTRA_SCALE, 100));
            int st = b.getIntExtra(BatteryManager.EXTRA_STATUS, 0);
            battery.set(level, st == BatteryManager.BATTERY_STATUS_CHARGING || st == BatteryManager.BATTERY_STATUS_FULL);
        }
        MAIN.postDelayed(tickRun, 1000);
    }

    static void hide() {
        if (tickRun != null) MAIN.removeCallbacks(tickRun);
        if (view == null) return;
        try { ((WindowManager) view.getContext().getSystemService(Context.WINDOW_SERVICE)).removeView(view); } catch (Exception ignored) { }
        view = null;
    }

    private static TextView text(Context c, int sp, int color, Typeface face) {
        TextView t = new TextView(c);
        t.setTextSize(sp);
        t.setTextColor(color);
        t.setTypeface(face);
        t.setGravity(Gravity.CENTER);
        return t;
    }

    private static int dp(Context c, int v) { return Math.round(v * c.getResources().getDisplayMetrics().density); }

    static final int[] CHOICES = {1, 2, 5, 10, 15, 30};

    static void setMinutes(Context c, int minutes) { prefs(c).edit().putInt(PREF_MIN, minutes).apply(); }

    /** A row of minute chips (1, 2, 5, 10, 15, 30) for "show the clock after"; the chosen one is filled. */
    static LinearLayout minuteChips(Context c) { return minuteChips(c, ACCENT); }

    /** The same chips, filled with [accent] when chosen (Panel settings uses MIUI blue). */
    static LinearLayout minuteChips(Context c, int accent) {
        LinearLayout row = new LinearLayout(c);
        row.setOrientation(LinearLayout.HORIZONTAL);
        TextView[] chips = new TextView[CHOICES.length];
        for (int i = 0; i < CHOICES.length; i++) {
            int m = CHOICES[i];
            TextView chip = new TextView(c);
            chip.setText(m + " min");
            chip.setTextSize(14);
            chip.setGravity(Gravity.CENTER);
            chip.setPadding(dp(c, 12), dp(c, 8), dp(c, 12), dp(c, 8));
            chip.setMinWidth(dp(c, 52));
            chip.setMinHeight(dp(c, 40));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            lp.setMargins(0, dp(c, 4), dp(c, 6), dp(c, 4));
            chip.setLayoutParams(lp);
            chip.setOnClickListener(v -> { setMinutes(c, m); paint(c, chips, accent); });
            chips[i] = chip;
            row.addView(chip);
        }
        paint(c, chips, accent);
        return row;
    }

    private static void paint(Context c, TextView[] chips, int accent) {
        int chosen = minutes(c);
        for (int i = 0; i < chips.length; i++) {
            android.graphics.drawable.GradientDrawable bg = new android.graphics.drawable.GradientDrawable();
            bg.setCornerRadius(dp(c, 10));
            boolean on = CHOICES[i] == chosen;
            if (on) bg.setColor(accent); else bg.setStroke(dp(c, 1), 0xFF3A3A3A);
            chips[i].setBackground(bg);
            chips[i].setTextColor(on ? 0xFFFFFFFF : TEXT);
        }
    }

    /** A battery outline with its fill and the percentage inside. */
    static final class BatteryView extends View {
        private final Paint outline = new Paint(Paint.ANTI_ALIAS_FLAG), fill = new Paint(Paint.ANTI_ALIAS_FLAG), label = new Paint(Paint.ANTI_ALIAS_FLAG);
        private int level = -1;
        private boolean charging;

        BatteryView(Context c) {
            super(c);
            float d = c.getResources().getDisplayMetrics().density;
            outline.setStyle(Paint.Style.STROKE);
            outline.setStrokeWidth(2.5f * d);
            outline.setColor(0xFFCFD8DC);
            label.setColor(Color.WHITE);
            label.setTextAlign(Paint.Align.CENTER);
            label.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
            label.setTextSize(15 * d);
            label.setShadowLayer(3 * d, 0, d, 0xCC000000);
        }

        void set(int level, boolean charging) {
            if (level == this.level && charging == this.charging) return;
            this.level = level;
            this.charging = charging;
            invalidate();
        }

        @Override protected void onDraw(Canvas canvas) {
            float d = getResources().getDisplayMetrics().density, w = getWidth(), h = getHeight(), cap = 5 * d;
            RectF body = new RectF(outline.getStrokeWidth(), outline.getStrokeWidth(), w - cap - outline.getStrokeWidth(), h - outline.getStrokeWidth());
            canvas.drawRoundRect(body, 7 * d, 7 * d, outline);
            fill.setColor(0xFFCFD8DC);
            canvas.drawRoundRect(new RectF(w - cap - outline.getStrokeWidth(), h * 0.32f, w, h * 0.68f), 2 * d, 2 * d, fill);
            int lv = Math.max(0, Math.min(100, level));
            fill.setColor(charging ? 0xFF22C55E : lv <= 20 ? 0xFFEF4444 : lv <= 40 ? 0xFFF59E0B : 0xFF84CC16);
            float pad = 3.5f * d;
            RectF in = new RectF(body.left + pad, body.top + pad, body.right - pad, body.bottom - pad);
            canvas.drawRoundRect(new RectF(in.left, in.top, in.left + in.width() * lv / 100f, in.bottom), 4 * d, 4 * d, fill);
            String s = level < 0 ? "--" : (charging ? "⚡" : "") + lv + "%";
            canvas.drawText(s, body.centerX(), body.centerY() - (label.descent() + label.ascent()) / 2, label);
        }
    }
}
