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
import android.provider.Settings;
import android.text.format.DateFormat;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.Date;

/**
 * A bold, bright clock over the panel while the PC has had no keyboard or mouse input for a while (5 minutes by
 * default). The PC bridge sends its idle time (IDLE frames); input on the PC, or a tap on the clock, brings the panel
 * back. Drawn as an overlay (the same permission as the camera band).
 */
final class IdleClock {
    static final String PREF = "idle_clock", PREF_MIN = "idle_clock_minutes";
    private static final int TEXT = 0xFFF1F5F7, MUTED = 0xFF9FB0B6, ACCENT = 0xFF2DD4BF;
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static View view;
    private static TextView time, date, note;
    private static BatteryView battery;
    private static boolean dismissed, offline, linkUp, agentUp = true;
    private static String offlineNote = "PC not connected";
    /** How long the PC may be gone (link down, or PhoneBox not answering on it) before the clock shows. */
    private static final long OFFLINE_AFTER_MS = 20_000;
    private static int lastIdle;
    private static Runnable offlineTimer;

    private IdleClock() { }

    static boolean wanted(Context c) { return prefs(c).getBoolean(PREF, true); }
    static void setWanted(Context c, boolean on) { prefs(c).edit().putBoolean(PREF, on).apply(); if (!on) MAIN.post(IdleClock::hide); }
    static int minutes(Context c) { return prefs(c).getInt(PREF_MIN, 5); }
    private static android.content.SharedPreferences prefs(Context c) { return c.getSharedPreferences(BridgeService.PREFS, Context.MODE_PRIVATE); }

    /**
     * The link to the PC is down (any thread): 20 s later the clock shows "PC not connected" (PC asleep, off or away)
     * instead of the panel's last readings, which PhoneBox keeps on screen without a PC.
     */
    static void onLinkDown(Context ctx) {
        Context c = ctx.getApplicationContext();
        MAIN.post(() -> { linkUp = false; goOffline(c, "PC not connected"); });
    }

    /** The link is back (any thread): an offline clock goes, unless PhoneBox on the PC is still not answering. */
    static void onLinkUp(Context ctx) {
        MAIN.post(() -> { linkUp = true; agentUp = true; backOnline(); });
    }

    /** Whether PhoneBox's agent answers on the PC, from the PC bridge (any thread); the link itself may be fine. */
    static void onAgentState(Context ctx, boolean up) {
        Context c = ctx.getApplicationContext();
        MAIN.post(() -> {
            if (up == agentUp) return;
            agentUp = up;
            if (!up) goOffline(c, "PhoneBox is not running on the PC");
            else if (linkUp) backOnline();
        });
    }

    private static void goOffline(Context c, String note) {
        offlineNote = note;
        if (offline) { if (view != null) show(c, -1); return; }
        if (offlineTimer != null) return;
        offlineTimer = () -> {
            offlineTimer = null;
            offline = true;
            if (wanted(c) && !dismissed) show(c, -1);
        };
        MAIN.postDelayed(offlineTimer, OFFLINE_AFTER_MS);
    }

    private static void backOnline() {
        if (offlineTimer != null) { MAIN.removeCallbacks(offlineTimer); offlineTimer = null; }
        if (offline) { offline = false; dismissed = false; hide(); }
    }

    /** The PC's idle time from the bridge (any thread). */
    static void onPcIdle(Context ctx, int seconds) {
        Context c = ctx.getApplicationContext();
        MAIN.post(() -> {
            int threshold = minutes(c) * 60;
            // PhoneBox is gone (not answering on the PC): its readings are stale, so the offline clock stays (a tap hides it)
            if (offline) { lastIdle = seconds; if (wanted(c) && !dismissed) show(c, -1); return; }
            if (seconds < lastIdle || seconds < threshold) dismissed = false; // input on the PC re-arms the clock
            lastIdle = seconds;
            if (wanted(c) && seconds >= threshold && !dismissed) show(c, seconds);
            else hide();
        });
    }

    private static void show(Context c, int idleSeconds) {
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
            root.setOnClickListener(v -> { dismissed = true; hide(); });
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
                tick(c);
            } catch (Exception e) { Log.w(BridgeService.TAG, "idle clock: " + e.getMessage()); view = null; return; }
        }
        note.setText(idleSeconds < 0 ? offlineNote : "PC idle " + idleSeconds / 60 + " min");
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
        MAIN.postDelayed(() -> tick(c), 1000);
    }

    static void hide() {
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
