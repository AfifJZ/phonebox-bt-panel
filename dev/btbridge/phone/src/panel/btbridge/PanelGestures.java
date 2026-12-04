package panel.btbridge;

import android.accessibilityservice.AccessibilityService;
import android.app.admin.DevicePolicyManager;
import android.bluetooth.BluetoothAdapter;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.AudioManager;
import android.os.BatteryManager;
import android.provider.Settings;
import android.text.format.DateFormat;
import android.util.Log;
import android.view.Display;
import android.view.DisplayCutout;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;

import java.util.Date;

/**
 * Panel gestures, drawn as accessibility overlays: swipe in from the left or right edge = Back; swipe down from the
 * top edge = the quick panel (brightness, volume, auto-brightness, Bluetooth, camera band, battery, link, Panel
 * settings). Stands in for MIUI's gestures (which need MIUI's own launcher) and for the pull-down shade (Android
 * disables Quick Settings in lock task mode). Enabled by BridgeService through the secure accessibility settings.
 */
public class PanelGestures extends AccessibilityService {
    static final String PREF = "edge_gestures";
    static final String COMPONENT = "panel.btbridge/panel.btbridge.PanelGestures";
    private static final int BG = 0xF0182228, TEXT = 0xFFE6EEF0, MUTED = 0xFF8FA3A8, ACCENT = 0xFF2DD4BF;
    static volatile PanelGestures instance;

    private WindowManager wm;
    private View left, right, top, scrim, panel;
    private TextView info;

    @Override protected void onServiceConnected() {
        instance = this;
        wm = (WindowManager) getSystemService(WINDOW_SERVICE);
        refresh();
    }

    @Override public void onAccessibilityEvent(AccessibilityEvent event) { }
    @Override public void onInterrupt() { }

    @Override public void onDestroy() {
        removeStrips();
        hidePanel();
        instance = null;
        super.onDestroy();
    }

    static boolean wanted(Context c) {
        return c.getSharedPreferences(BridgeService.PREFS, MODE_PRIVATE).getBoolean(PREF, true);
    }

    static void setWanted(Context c, boolean on) {
        c.getSharedPreferences(BridgeService.PREFS, MODE_PRIVATE).edit().putBoolean(PREF, on).apply();
        PanelGestures g = instance;
        if (g != null) g.refresh();
    }

    /** Turns this service on in the system's accessibility settings (needs WRITE_SECURE_SETTINGS, granted over adb). */
    static void ensureEnabled(Context c) {
        try {
            String list = Settings.Secure.getString(c.getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
            if (list == null) list = "";
            if (!(":" + list + ":").contains(":" + COMPONENT + ":")) {
                Settings.Secure.putString(c.getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
                        list.isEmpty() ? COMPONENT : list + ":" + COMPONENT);
            }
            Settings.Secure.putString(c.getContentResolver(), Settings.Secure.ACCESSIBILITY_ENABLED, "1");
        } catch (Exception e) { Log.w(BridgeService.TAG, "gestures: can't enable accessibility service: " + e.getMessage()); }
    }

    /** Adds or removes the edge strips to match the switch and the camera side. Main thread. */
    void refresh() {
        removeStrips();
        if (!wanted(this)) return;
        int edge = dp(12);
        int camLeft = 0, camRight = 0;
        Display d = wm.getDefaultDisplay();
        DisplayCutout cut = d == null ? null : d.getCutout();
        if (cut != null) { camLeft = cut.getSafeInsetLeft(); camRight = cut.getSafeInsetRight(); }
        left = strip(Gravity.LEFT | Gravity.TOP, Math.max(edge, camLeft), WindowManager.LayoutParams.MATCH_PARENT, 1);
        right = strip(Gravity.RIGHT | Gravity.TOP, Math.max(edge, camRight), WindowManager.LayoutParams.MATCH_PARENT, -1);
        top = strip(Gravity.LEFT | Gravity.TOP, WindowManager.LayoutParams.MATCH_PARENT, dp(14), 0);
    }

    private View strip(int gravity, int w, int h, int backDirection) {
        View v = new View(this);
        v.setBackgroundColor(Color.TRANSPARENT);
        float[] down = new float[2];
        int threshold = dp(36);
        v.setOnTouchListener((view, e) -> {
            if (e.getActionMasked() == MotionEvent.ACTION_DOWN) { down[0] = e.getRawX(); down[1] = e.getRawY(); return true; }
            if (e.getActionMasked() == MotionEvent.ACTION_UP) {
                float dx = e.getRawX() - down[0], dy = e.getRawY() - down[1];
                if (backDirection == 1 && dx > threshold && Math.abs(dy) < dx) performGlobalAction(GLOBAL_ACTION_BACK);
                else if (backDirection == -1 && -dx > threshold && Math.abs(dy) < -dx) performGlobalAction(GLOBAL_ACTION_BACK);
                else if (backDirection == 0 && dy > threshold && Math.abs(dx) < dy) showPanel();
            }
            return true;
        });
        WindowManager.LayoutParams lp = overlay(w, h, false);
        lp.gravity = gravity;
        try { wm.addView(v, lp); } catch (Exception ex) { Log.w(BridgeService.TAG, "gestures: " + ex.getMessage()); return null; }
        return v;
    }

    private void removeStrips() {
        for (View v : new View[]{left, right, top}) if (v != null) try { wm.removeView(v); } catch (Exception ignored) { }
        left = right = top = null;
    }

    private WindowManager.LayoutParams overlay(int w, int h, boolean dim) {
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(w, h,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                        | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT);
        lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
        return lp;
    }

    // ------------------------------------------------------------------ quick panel

    void showPanel() {
        if (panel != null) return;
        scrim = new View(this);
        scrim.setBackgroundColor(0x99000000);
        scrim.setOnClickListener(v -> hidePanel());
        WindowManager.LayoutParams sp = overlay(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT, true);
        try { wm.addView(scrim, sp); } catch (Exception e) { scrim = null; return; }

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(18), dp(14), dp(18), dp(14));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(BG);
        bg.setCornerRadius(dp(18));
        card.setBackground(bg);

        info = label("", 14, TEXT, false);
        card.addView(info);
        updateInfo();

        DevicePolicyManager dpm = (DevicePolicyManager) getSystemService(DEVICE_POLICY_SERVICE);
        int min = 15, max = 2047;
        card.addView(label("Brightness", 12, MUTED, false));
        SeekBar bright = new SeekBar(this);
        bright.setMax(max - min);
        bright.setProgress(Math.max(0, Settings.System.getInt(getContentResolver(), Settings.System.SCREEN_BRIGHTNESS, 1024) - min));
        bright.setOnSeekBarChangeListener(new MainActivity.OnUserSeek(p -> systemSetting(dpm, Settings.System.SCREEN_BRIGHTNESS, String.valueOf(p + min))));
        card.addView(bright);

        AudioManager am = (AudioManager) getSystemService(AUDIO_SERVICE);
        card.addView(label("Media volume", 12, MUTED, false));
        SeekBar vol = new SeekBar(this);
        vol.setMax(am.getStreamMaxVolume(AudioManager.STREAM_MUSIC));
        vol.setProgress(am.getStreamVolume(AudioManager.STREAM_MUSIC));
        vol.setOnSeekBarChangeListener(new MainActivity.OnUserSeek(p -> { try { am.setStreamVolume(AudioManager.STREAM_MUSIC, p, 0); } catch (Exception ignored) { } }));
        card.addView(vol);

        LinearLayout toggles = new LinearLayout(this);
        toggles.setOrientation(LinearLayout.HORIZONTAL);
        toggles.addView(toggle("Auto brightness", Settings.System.getInt(getContentResolver(), Settings.System.SCREEN_BRIGHTNESS_MODE, 0) == 1,
                on -> systemSetting(dpm, Settings.System.SCREEN_BRIGHTNESS_MODE, on ? "1" : "0")));
        BluetoothAdapter bt = BluetoothAdapter.getDefaultAdapter();
        toggles.addView(toggle("Bluetooth", bt != null && bt.isEnabled(), on -> {
            if (bt == null) return;
            if (on) bt.enable(); else bt.disable();
        }));
        toggles.addView(toggle("Camera band", CameraBand.wanted(this), on -> {
            CameraBand.setWanted(this, on);
            CameraBand band = BridgeService.cameraBand;
            if (band != null) band.refresh();
        }));
        card.addView(toggles);
        card.addView(label("Big clock after the PC is idle", 12, MUTED, false));
        card.addView(IdleClock.minuteChips(this));

        LinearLayout buttons = new LinearLayout(this);
        buttons.setOrientation(LinearLayout.HORIZONTAL);
        buttons.setGravity(Gravity.END);
        buttons.addView(button("Panel settings", v -> {
            hidePanel();
            startActivity(new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        }));
        buttons.addView(button("Close", v -> hidePanel()));
        card.addView(buttons);

        WindowManager.LayoutParams lp = overlay(dp(520), WindowManager.LayoutParams.WRAP_CONTENT, false);
        lp.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
        lp.y = dp(10);
        try { wm.addView(card, lp); panel = card; } catch (Exception e) { hidePanel(); }
    }

    void hidePanel() {
        if (panel != null) try { wm.removeView(panel); } catch (Exception ignored) { }
        if (scrim != null) try { wm.removeView(scrim); } catch (Exception ignored) { }
        panel = scrim = null;
        info = null;
    }

    private void updateInfo() {
        if (info == null) return;
        Intent b = registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        String battery = "";
        if (b != null) {
            int level = b.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) * 100 / Math.max(1, b.getIntExtra(BatteryManager.EXTRA_SCALE, 100));
            int st = b.getIntExtra(BatteryManager.EXTRA_STATUS, 0);
            battery = level + "%" + (st == BatteryManager.BATTERY_STATUS_CHARGING || st == BatteryManager.BATTERY_STATUS_FULL ? " charging" : "");
        }
        info.setText(DateFormat.getTimeFormat(this).format(new Date()) + "   ·   Battery " + battery
                + "   ·   " + (BridgeService.status.startsWith("Connected") ? "PC linked" : "PC: " + BridgeService.status));
        info.postDelayed(this::updateInfo, 2000);
    }

    // ------------------------------------------------------------------ helpers

    private void systemSetting(DevicePolicyManager dpm, String key, String value) {
        try { dpm.setSystemSetting(Lockdown.admin(this), key, value); }
        catch (Exception e) { try { Settings.System.putString(getContentResolver(), key, value); } catch (Exception ignored) { } }
    }

    private TextView label(String s, int sp, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setPadding(0, dp(4), 0, dp(2));
        return t;
    }

    private Switch toggle(String label, boolean on, java.util.function.Consumer<Boolean> change) {
        Switch s = new Switch(this);
        s.setText(label);
        s.setTextColor(TEXT);
        s.setChecked(on);
        s.setPadding(0, 0, dp(18), 0);
        s.setOnCheckedChangeListener((b, checked) -> change.accept(checked));
        return s;
    }

    private Button button(String text, View.OnClickListener click) {
        Button b = new Button(this);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextColor(0xFF0B1416);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(ACCENT);
        bg.setCornerRadius(dp(10));
        b.setBackground(bg);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(dp(8), dp(8), 0, 0);
        b.setLayoutParams(lp);
        b.setOnClickListener(click);
        return b;
    }

    private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }
}
