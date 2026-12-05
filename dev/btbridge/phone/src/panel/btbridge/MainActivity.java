package panel.btbridge;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.admin.DevicePolicyManager;
import android.bluetooth.BluetoothAdapter;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageInfo;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.AudioManager;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.provider.Settings;
import android.text.format.DateFormat;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.CompoundButton;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;

import java.util.Date;
import java.util.TimeZone;

/**
 * "Panel settings": a landscape settings screen with only what the panel needs (display, sound, Bluetooth & link,
 * time, battery, about, restart), with a row to the full Android Settings. Styled after MIUI 12's own Settings (dark):
 * black background, a centred title with a back arrow, grey upper-case section headers, rows with a round coloured
 * icon, a title, a grey summary and a chevron or switch, MIUI blue (#0D84FF) for switches and sliders. Two columns,
 * as the panel lies on its side. Also takes commands from a PC (see handle()).
 */
public class MainActivity extends Activity {
    // sampled from MIUI 12 Settings (dark) on this phone
    private static final int BG = 0xFF000000, TEXT = 0xFFE6E6E6, MUTED = 0xFF8C8C8C, CHEVRON = 0xFF5C5C5C,
            BLUE = 0xFF0D84FF, PRESSED = 0xFF141414, TRACK_OFF = 0xFF3A3A3A;
    private final Handler handler = new Handler();
    private TextView linkSummary, linkDetail, timeSummary, timeDetail, batterySummary, batteryDetail, bandSummary;
    private final Runnable refresh = this::refresh;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        handle(getIntent());
        startForegroundService(new Intent(this, BridgeService.class));
        setContentView(build());
    }

    /** A command sent while this screen already exists (am start brings it forward without a new instance). */
    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handle(intent);
    }

    /** Extras from a PC: --es pc AA:BB:.. | --es lockdown on|off [--ez remove_owner true] | --ei idle_minutes N */
    private void handle(Intent intent) {
        String pc = intent.getStringExtra("pc");
        if (pc != null && pc.matches("[0-9A-Fa-f]{2}(:[0-9A-Fa-f]{2}){5}")) {
            getSharedPreferences(BridgeService.PREFS, MODE_PRIVATE).edit()
                    .putString(BridgeService.PREF_PC, pc.toUpperCase()).apply();
        }
        String lockdown = intent.getStringExtra("lockdown");
        if ("off".equals(lockdown)) {
            Lockdown.setWanted(this, false);
            BridgeService.lockdownStatus = Lockdown.release(this, intent.getBooleanExtra("remove_owner", false));
        } else if ("on".equals(lockdown)) {
            Lockdown.setWanted(this, true);
            BridgeService.lockdownStatus = Lockdown.apply(this);
        }
        int idleMinutes = intent.getIntExtra("idle_minutes", 0);
        if (idleMinutes > 0 && idleMinutes <= 240) {
            getSharedPreferences(BridgeService.PREFS, MODE_PRIVATE).edit().putInt(IdleClock.PREF_MIN, idleMinutes).apply();
        }
    }

    @Override protected void onResume() { super.onResume(); handler.post(refresh); }

    @Override protected void onPause() { handler.removeCallbacks(refresh); super.onPause(); }

    // ------------------------------------------------------------------ layout

    private View build() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BG);
        root.setForceDarkAllowed(false); // MIUI dark mode would recolour the MIUI colours sampled above
        root.setPadding(dp(24), dp(10), dp(24), 0);

        // MIUI title bar: back arrow on the left, the title in the middle
        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView back = text("←", 26, TEXT, false);
        back.setPadding(dp(8), dp(4), dp(16), dp(4));
        back.setOnClickListener(v -> finish());
        head.addView(back);
        TextView title = text("Panel settings", 20, TEXT, true);
        title.setGravity(Gravity.CENTER);
        head.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        View balance = new View(this); // keeps the title centred against the arrow
        head.addView(balance, new LinearLayout.LayoutParams(dp(50), 1));
        root.addView(head, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(56)));

        LinearLayout columns = new LinearLayout(this);
        columns.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout left = column(), right = column();
        display(left); sound(left); time(left);
        bluetooth(right); battery(right); about(right);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
        columns.addView(left, lp);
        View gap = new View(this);
        columns.addView(gap, new LinearLayout.LayoutParams(dp(32), 1));
        columns.addView(right, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        ScrollView scroll = new ScrollView(this);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.addView(columns);
        root.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
        return root;
    }

    private void display(LinearLayout col) {
        header(col, "Display");
        DevicePolicyManager dpm = (DevicePolicyManager) getSystemService(DEVICE_POLICY_SERVICE);
        int min = 15, max = 2047;
        int now = Settings.System.getInt(getContentResolver(), Settings.System.SCREEN_BRIGHTNESS, 1024);
        col.addView(slider(0xFFFFB300, "☀", "Brightness", max - min, Math.max(0, now - min),
                p -> systemSetting(dpm, Settings.System.SCREEN_BRIGHTNESS, String.valueOf(p + min))));
        col.addView(switchRow(0xFFFF9500, "A", "Auto brightness", null,
                Settings.System.getInt(getContentResolver(), Settings.System.SCREEN_BRIGHTNESS_MODE, 0) == 1,
                (b, on) -> systemSetting(dpm, Settings.System.SCREEN_BRIGHTNESS_MODE, on ? "1" : "0")));
        bandSummary = summary("");
        col.addView(switchRow(0xFF5E5E5E, "◐", "Black camera band", bandSummary, CameraBand.wanted(this), (b, on) -> {
            CameraBand.setWanted(this, on);
            CameraBand band = BridgeService.cameraBand;
            if (band != null) band.refresh();
        }));
    }

    private void sound(LinearLayout col) {
        header(col, "Sound");
        AudioManager am = (AudioManager) getSystemService(AUDIO_SERVICE);
        col.addView(slider(0xFF34C759, "♪", "Media", am.getStreamMaxVolume(AudioManager.STREAM_MUSIC),
                am.getStreamVolume(AudioManager.STREAM_MUSIC), p -> volume(am, AudioManager.STREAM_MUSIC, p)));
        col.addView(slider(0xFFFF3B30, "♫", "Notifications", am.getStreamMaxVolume(AudioManager.STREAM_NOTIFICATION),
                am.getStreamVolume(AudioManager.STREAM_NOTIFICATION), p -> volume(am, AudioManager.STREAM_NOTIFICATION, p)));
    }

    private void volume(AudioManager am, int stream, int p) { try { am.setStreamVolume(stream, p, 0); } catch (Exception ignored) { } }

    private void bluetooth(LinearLayout col) {
        header(col, "Bluetooth & link");
        linkSummary = summary("");
        col.addView(infoRow(BLUE, "B", "PC link", linkSummary));
        linkDetail = summary("");
        linkDetail.setPadding(dp(56), 0, 0, dp(8));
        col.addView(linkDetail);
        col.addView(linkRow(0xFF5AC8FA, "+", "Pair new device", "Bluetooth settings",
                v -> open(new Intent(Settings.ACTION_BLUETOOTH_SETTINGS))));
    }

    private void time(LinearLayout col) {
        header(col, "Time");
        timeSummary = summary("");
        col.addView(infoRow(0xFF8E7CF0, "◷", "Clock", timeSummary));
        timeDetail = summary("");
        timeDetail.setPadding(dp(56), 0, 0, dp(8));
        col.addView(timeDetail);
        col.addView(switchRow(0xFF5856D6, "⏰", "Big clock when not in use",
                summary("When the PC and the phone are both idle, or the PC is gone"), IdleClock.wanted(this),
                (b, on) -> IdleClock.setWanted(this, on)));
        TextView after = summary("Show it after");
        after.setPadding(dp(56), dp(2), 0, dp(4));
        col.addView(after);
        HorizontalScrollView chips = new HorizontalScrollView(this);
        chips.setHorizontalScrollBarEnabled(false);
        chips.setPadding(dp(56), 0, 0, dp(10));
        chips.setClipToPadding(false);
        chips.addView(IdleClock.minuteChips(this, BLUE));
        col.addView(chips);
    }

    private void battery(LinearLayout col) {
        header(col, "Battery");
        batterySummary = summary("");
        col.addView(infoRow(0xFF34C759, "⚡", "Battery", batterySummary));
        batteryDetail = summary("");
        batteryDetail.setPadding(dp(56), 0, 0, dp(8));
        col.addView(batteryDetail);
    }

    private void about(LinearLayout col) {
        header(col, "About & system");
        col.addView(infoRow(0xFF8E8E93, "i", Build.MANUFACTURER + " " + Build.MODEL,
                summary("Android " + Build.VERSION.RELEASE + " · " + Build.VERSION.INCREMENTAL
                        + "\nPanel settings " + version(getPackageName()) + " · PhoneBox " + version(Lockdown.PHONEBOX))));
        col.addView(linkRow(0xFFFF9500, "↻", "Restart", "Restart the phone", v -> new AlertDialog.Builder(this)
                .setTitle("Restart the phone?")
                .setPositiveButton("Restart", (d, w) -> {
                    DevicePolicyManager dpm = (DevicePolicyManager) getSystemService(DEVICE_POLICY_SERVICE);
                    try { dpm.reboot(Lockdown.admin(this)); } catch (Exception ignored) { }
                }).setNegativeButton("Cancel", null).show()));
        col.addView(linkRow(0xFF0D84FF, "⚙", "Settings", "The panel's landscape Settings: MIUI's menu, side by side",
                v -> open(new Intent(this, SettingsActivity.class))));
        col.addView(linkRow(0xFF8E8E93, "⚙", "MIUI Settings", "The phone's own Settings app (upright with auto-rotate)",
                v -> open(new Intent(Settings.ACTION_SETTINGS))));
    }

    // ------------------------------------------------------------------ live values

    private void refresh() {
        BluetoothAdapter bt = BluetoothAdapter.getDefaultAdapter();
        linkSummary.setText(BridgeService.status);
        linkDetail.setText("Bluetooth " + (bt != null && bt.isEnabled() ? "on" : "off") + " · PC " + BridgeService.pcAddress(this)
                + " · " + BridgeService.openStreams + " open streams");
        Date now = new Date();
        String last = getSharedPreferences(BridgeService.PREFS, MODE_PRIVATE).getString(Lockdown.PREF_LAST_SYNC, "not yet");
        timeSummary.setText(DateFormat.getTimeFormat(this).format(now) + "  ·  " + DateFormat.getLongDateFormat(this).format(now));
        timeDetail.setText(TimeZone.getDefault().getID() + " · synced from the PC " + last);
        Intent b = registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        if (b != null) {
            int level = b.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) * 100 / Math.max(1, b.getIntExtra(BatteryManager.EXTRA_SCALE, 100));
            int status = b.getIntExtra(BatteryManager.EXTRA_STATUS, 0);
            boolean charging = status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL;
            batterySummary.setText(level + "%  ·  " + (charging ? "charging" : "on battery"));
            batteryDetail.setText("Temperature " + b.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) / 10f + " °C · health "
                    + (b.getIntExtra(BatteryManager.EXTRA_HEALTH, 0) == BatteryManager.BATTERY_HEALTH_GOOD ? "good" : "check"));
        }
        bandSummary.setText(CameraBand.status);
        handler.postDelayed(refresh, 1000);
    }

    // ------------------------------------------------------------------ MIUI-style rows

    private LinearLayout column() {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        return c;
    }

    private void header(LinearLayout col, String title) {
        TextView h = text(title.toUpperCase(), 13, MUTED, false);
        h.setLetterSpacing(0.04f);
        h.setPadding(0, dp(18), 0, dp(6));
        col.addView(h);
    }

    /** A row: round coloured icon, title (and summary below), and whatever goes on the right. */
    private LinearLayout row(int color, String glyph, String title, TextView summary, View end) {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setMinimumHeight(dp(62));
        r.setPadding(0, dp(8), 0, dp(8));
        r.addView(icon(color, glyph), new LinearLayout.LayoutParams(dp(36), dp(36)));
        LinearLayout words = new LinearLayout(this);
        words.setOrientation(LinearLayout.VERTICAL);
        words.setPadding(dp(20), 0, dp(12), 0);
        words.addView(text(title, 17, TEXT, false));
        if (summary != null) words.addView(summary);
        r.addView(words, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        if (end != null) r.addView(end);
        return r;
    }

    private TextView icon(int color, String glyph) {
        TextView i = text(glyph, 16, 0xFFFFFFFF, true);
        i.setGravity(Gravity.CENTER);
        i.setPadding(0, 0, 0, 0);
        GradientDrawable bg = new GradientDrawable();
        bg.setShape(GradientDrawable.OVAL);
        bg.setColor(color);
        i.setBackground(bg);
        return i;
    }

    private LinearLayout infoRow(int color, String glyph, String title, TextView summary) { return row(color, glyph, title, summary, null); }

    /** A row that opens something: chevron on the right, MIUI's pressed shade while touched. */
    private LinearLayout linkRow(int color, String glyph, String title, String summary, View.OnClickListener click) {
        LinearLayout r = row(color, glyph, title, summary(summary), text("›", 26, CHEVRON, false));
        GradientDrawable pressed = new GradientDrawable();
        pressed.setColor(PRESSED);
        pressed.setCornerRadius(dp(12));
        android.graphics.drawable.StateListDrawable states = new android.graphics.drawable.StateListDrawable();
        states.addState(new int[]{android.R.attr.state_pressed}, pressed);
        r.setBackground(states);
        r.setClickable(true);
        r.setOnClickListener(click);
        return r;
    }

    private LinearLayout switchRow(int color, String glyph, String title, TextView summary, boolean on, CompoundButton.OnCheckedChangeListener change) {
        Switch s = new Switch(this);
        s.setChecked(on);
        s.setThumbTintList(new ColorStateList(new int[][]{{android.R.attr.state_checked}, {}}, new int[]{0xFFFFFFFF, 0xFFBDBDBD}));
        s.setTrackTintList(new ColorStateList(new int[][]{{android.R.attr.state_checked}, {}}, new int[]{BLUE, TRACK_OFF}));
        s.setOnCheckedChangeListener(change);
        LinearLayout r = row(color, glyph, title, summary, s);
        r.setOnClickListener(v -> s.toggle());
        return r;
    }

    /** An icon row with a slider under its title, in MIUI blue. */
    private LinearLayout slider(int color, String glyph, String title, int max, int value, java.util.function.IntConsumer change) {
        SeekBar bar = new SeekBar(this);
        bar.setMax(max);
        bar.setProgress(value);
        bar.setProgressTintList(ColorStateList.valueOf(BLUE));
        bar.setThumbTintList(ColorStateList.valueOf(0xFFFFFFFF));
        bar.setProgressBackgroundTintList(ColorStateList.valueOf(TRACK_OFF));
        bar.setPadding(0, dp(8), 0, dp(4));
        bar.setOnSeekBarChangeListener(new OnUserSeek(change));
        LinearLayout r = row(color, glyph, title, null, null);
        LinearLayout words = (LinearLayout) r.getChildAt(1);
        words.addView(bar, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return r;
    }

    // ------------------------------------------------------------------ helpers

    private void systemSetting(DevicePolicyManager dpm, String key, String value) {
        try { dpm.setSystemSetting(Lockdown.admin(this), key, value); }
        catch (Exception e) { try { Settings.System.putString(getContentResolver(), key, value); } catch (Exception ignored) { } }
    }

    private void open(Intent i) {
        try { startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); } catch (Exception ignored) { }
    }

    private String version(String pkg) {
        try { PackageInfo p = getPackageManager().getPackageInfo(pkg, 0); return p.versionName; } catch (Exception e) { return "?"; }
    }

    private TextView summary(String s) { return text(s, 13, MUTED, false); }

    private TextView text(String s, int sp, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        t.setPadding(0, dp(2), 0, dp(2));
        return t;
    }

    private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    /**
     * A SeekBar listener that reports only the user's own moves. A static class, not an anonymous one: the d8 in
     * build-tools 34 crashes on the outer-instance parameter javac 21+ writes for anonymous and inner classes.
     */
    static final class OnUserSeek implements SeekBar.OnSeekBarChangeListener {
        private final java.util.function.IntConsumer onChange;
        OnUserSeek(java.util.function.IntConsumer onChange) { this.onChange = onChange; }
        @Override public void onProgressChanged(SeekBar s, int progress, boolean fromUser) { if (fromUser) onChange.accept(progress); }
        @Override public void onStartTrackingTouch(SeekBar s) { }
        @Override public void onStopTrackingTouch(SeekBar s) { }
    }
}
