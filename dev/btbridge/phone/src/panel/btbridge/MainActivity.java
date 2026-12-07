package panel.btbridge;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.admin.DevicePolicyManager;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothClass;
import android.bluetooth.BluetoothDevice;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.res.Resources;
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

import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.TimeZone;

/**
 * "Panel settings": a landscape settings screen with only what the panel needs (the PC link and the choice of PC,
 * display, sound, time, the panel's options, permissions, battery, about), with a row to the phone's own Settings app.
 * Dark, in the panel's teal: a centred title with a back arrow, upper-case section headers, rows with a round coloured
 * icon, a title, a grey summary and a chevron or switch. Two columns, as the panel lies on its side. Also takes
 * commands from a PC (see handle()).
 */
public class MainActivity extends Activity {
    private static final int BG = 0xFF0B1416, TEXT = 0xFFF1F5F7, MUTED = 0xFF9FB0B6, CHEVRON = 0xFF5C6E74,
            ACCENT = 0xFF2DD4BF, PRESSED = 0xFF16242A, TRACK_OFF = 0xFF33434A, WARN = 0xFFF59E0B;
    private final Handler handler = new Handler();
    private TextView linkSummary, linkDetail, pcSummary, timeSummary, timeDetail, batterySummary, batteryDetail, permSummary;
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
        String pc = intent.getStringExtra("pc"); // AA:BB:.. (or AA-BB-.., as Windows writes it)
        if (pc != null) pc = pc.replace('-', ':').toUpperCase(java.util.Locale.ROOT);
        if (pc != null && BluetoothAdapter.checkBluetoothAddress(pc)) BridgeService.choosePc(this, pc);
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
        root.setForceDarkAllowed(false); // a system dark mode would recolour the colours above
        root.setPadding(dp(24), dp(10), dp(24), 0);

        // title bar: back arrow on the left, the title in the middle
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
        bluetooth(left); display(left); sound(left); time(left);
        options(right); permissions(right); battery(right); about(right);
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
        // the brightness range differs by phone (most 1-255, some 2047 or more): the system's own setting range
        int min = systemInt("config_screenBrightnessSettingMinimum", 1), max = Math.max(min + 1, systemInt("config_screenBrightnessSettingMaximum", 255));
        int now = Settings.System.getInt(getContentResolver(), Settings.System.SCREEN_BRIGHTNESS, (min + max) / 2);
        col.addView(slider(0xFFFFB300, "☀", "Brightness", max - min, Math.max(0, now - min),
                p -> systemSetting(dpm, Settings.System.SCREEN_BRIGHTNESS, String.valueOf(p + min))));
        col.addView(switchRow(0xFFFF9500, "A", "Auto brightness", null,
                Settings.System.getInt(getContentResolver(), Settings.System.SCREEN_BRIGHTNESS_MODE, 0) == 1,
                (b, on) -> systemSetting(dpm, Settings.System.SCREEN_BRIGHTNESS_MODE, on ? "1" : "0")));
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
        header(col, "PC link");
        linkSummary = summary("");
        col.addView(infoRow(ACCENT, "B", "Link", linkSummary));
        linkDetail = summary("");
        linkDetail.setPadding(dp(56), 0, 0, dp(8));
        col.addView(linkDetail);
        pcSummary = summary("");
        col.addView(linkRow(0xFF3B82F6, "▭", "Your PC", pcSummary, v -> choosePc()));
        col.addView(linkRow(0xFF5AC8FA, "+", "Pair new device", summary("Bluetooth settings: pair the PC here first"),
                v -> open(new Intent(Settings.ACTION_BLUETOOTH_SETTINGS))));
    }

    /** A list of the paired Bluetooth devices, computers first; the one tapped becomes the PC. */
    private void choosePc() {
        BluetoothAdapter bt = BluetoothAdapter.getDefaultAdapter();
        if (bt == null || !bt.isEnabled()) { message("Bluetooth is off", "Turn Bluetooth on, then choose your PC."); return; }
        List<BluetoothDevice> devices = new ArrayList<>(bt.getBondedDevices());
        if (devices.isEmpty()) { message("No paired devices", "Pair the PC first: Pair new device, then come back here."); return; }
        devices.sort((a, b) -> Boolean.compare(!isComputer(a), !isComputer(b)));
        String chosen = BridgeService.pcAddress(this);
        String[] names = new String[devices.size()];
        int checked = -1;
        for (int i = 0; i < names.length; i++) {
            BluetoothDevice d = devices.get(i);
            names[i] = (d.getName() == null ? "(no name)" : d.getName()) + (isComputer(d) ? "  ·  computer" : "") + "\n" + d.getAddress();
            if (d.getAddress().equalsIgnoreCase(chosen)) checked = i;
        }
        new AlertDialog.Builder(this, AlertDialog.THEME_DEVICE_DEFAULT_DARK)
                .setTitle("Choose your PC")
                .setSingleChoiceItems(names, checked, (dlg, which) -> {
                    BridgeService.choosePc(this, devices.get(which).getAddress());
                    dlg.dismiss();
                    refresh();
                })
                .setNegativeButton("Cancel", null).show();
    }

    private static boolean isComputer(BluetoothDevice d) {
        BluetoothClass c = d.getBluetoothClass();
        return c != null && c.getMajorDeviceClass() == BluetoothClass.Device.Major.COMPUTER;
    }

    private void message(String title, String text) {
        new AlertDialog.Builder(this, AlertDialog.THEME_DEVICE_DEFAULT_DARK).setTitle(title).setMessage(text).setPositiveButton("OK", null).show();
    }

    /** The optional extras: the weather route and the hidden navigation bar. */
    private void options(LinearLayout col) {
        header(col, "Panel options");
        boolean weatherPossible = WebTunnel.possible(this);
        LinearLayout weather = switchRow(0xFF0EA5E9, "☁", "Weather through the PC",
                summary(weatherPossible ? "For a phone without internet: PhoneBox's weather comes over the link. While on, other apps on the phone get no web access."
                        : "Needs the adb permission WRITE_SECURE_SETTINGS (see INSTALL.md) or device-owner mode"),
                WebTunnel.wanted(this), (b, on) -> WebTunnel.setWanted(this, on));
        weather.getChildAt(2).setEnabled(weatherPossible);
        col.addView(weather);
        if (NavBar.supported()) {
            boolean navPossible = NavBar.permitted(this);
            LinearLayout nav = switchRow(0xFF64748B, "▁", "Hide the navigation bar",
                    summary(navPossible ? "In every app; swipe up from the bottom edge to show it for a moment"
                            : "Needs the adb permission WRITE_SECURE_SETTINGS (see INSTALL.md)"),
                    NavBar.wanted(this), (b, on) -> NavBar.setWanted(this, on));
            nav.getChildAt(2).setEnabled(navPossible);
            col.addView(nav);
        } else {
            col.addView(infoRow(0xFF64748B, "▁", "Hide the navigation bar",
                    summary("Android 10 and older only. On this phone use gesture navigation instead (Settings › System › Gestures).")));
        }
    }

    /** What the panel needs from Android, and which of it is still missing. */
    private void permissions(LinearLayout col) {
        header(col, "Permissions");
        permSummary = summary("");
        col.addView(linkRow(0xFF8B5CF6, "✓", "Panel permissions", permSummary,
                v -> open(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.parse("package:" + getPackageName())))));
    }

    /** The missing permissions, or "all granted". */
    private String missingPermissions() {
        List<String> missing = new ArrayList<>();
        if (!Settings.canDrawOverlays(this)) missing.add("Display over other apps (big clock, cards)");
        if (!FrontApp.allowed(this)) missing.add("Usage access (which app is in front)");
        if (!Settings.System.canWrite(this) && !Lockdown.isOwner(this)) missing.add("Modify system settings (brightness)");
        if (checkSelfPermission(android.Manifest.permission.WRITE_SECURE_SETTINGS) != PackageManager.PERMISSION_GRANTED)
            missing.add("WRITE_SECURE_SETTINGS (optional extras, adb only)");
        return missing.isEmpty() ? "All granted" : "Missing: " + String.join(", ", missing) + ". The adb commands are in INSTALL.md.";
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
        chips.addView(IdleClock.minuteChips(this, ACCENT));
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
        if (Lockdown.isOwner(this)) { // only a device owner may restart the phone
            col.addView(linkRow(0xFFFF9500, "↻", "Restart", summary("Restart the phone"), v -> new AlertDialog.Builder(this, AlertDialog.THEME_DEVICE_DEFAULT_DARK)
                    .setTitle("Restart the phone?")
                    .setPositiveButton("Restart", (d, w) -> {
                        DevicePolicyManager dpm = (DevicePolicyManager) getSystemService(DEVICE_POLICY_SERVICE);
                        try { dpm.reboot(Lockdown.admin(this)); } catch (Exception ignored) { }
                    }).setNegativeButton("Cancel", null).show()));
        }
        col.addView(linkRow(0xFF8E8E93, "⚙", "Android settings", summary("The phone's own Settings app"),
                v -> open(new Intent(Settings.ACTION_SETTINGS))));
    }

    // ------------------------------------------------------------------ live values

    private void refresh() {
        BluetoothAdapter bt = BluetoothAdapter.getDefaultAdapter();
        linkSummary.setText(BridgeService.status);
        String pc = BridgeService.pcAddress(this);
        linkDetail.setText("Bluetooth " + (bt != null && bt.isEnabled() ? "on" : "off") + " · " + BridgeService.openStreams + " open streams");
        pcSummary.setText(pc == null ? "Not chosen yet: tap to choose" : pcName(bt, pc) + "  ·  " + pc);
        pcSummary.setTextColor(pc == null ? WARN : MUTED);
        Date now = new Date();
        String last = getSharedPreferences(BridgeService.PREFS, MODE_PRIVATE).getString(Lockdown.PREF_LAST_SYNC, "not yet");
        timeSummary.setText(DateFormat.getTimeFormat(this).format(now) + "  ·  " + DateFormat.getLongDateFormat(this).format(now));
        timeDetail.setText(TimeZone.getDefault().getID() + (Lockdown.isOwner(this) ? " · synced from the PC " + last
                : " · the phone's own clock (syncing it from the PC needs device-owner mode)"));
        String perms = missingPermissions();
        permSummary.setText(perms);
        permSummary.setTextColor(perms.startsWith("All") ? MUTED : WARN);
        Intent b = registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        if (b != null) {
            int level = b.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) * 100 / Math.max(1, b.getIntExtra(BatteryManager.EXTRA_SCALE, 100));
            int status = b.getIntExtra(BatteryManager.EXTRA_STATUS, 0);
            boolean charging = status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL;
            batterySummary.setText(level + "%  ·  " + (charging ? "charging" : "on battery"));
            batteryDetail.setText("Temperature " + b.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) / 10f + " °C · health "
                    + (b.getIntExtra(BatteryManager.EXTRA_HEALTH, 0) == BatteryManager.BATTERY_HEALTH_GOOD ? "good" : "check"));
        }
        handler.removeCallbacks(refresh);
        handler.postDelayed(refresh, 1000);
    }

    private static String pcName(BluetoothAdapter bt, String address) {
        try { String n = bt == null ? null : bt.getRemoteDevice(address).getName(); return n == null ? "PC" : n; }
        catch (Exception e) { return "PC"; }
    }

    /** An integer of the Android system's own resources (by name), or [fallback] when this phone has none. */
    private static int systemInt(String name, int fallback) {
        int id = Resources.getSystem().getIdentifier(name, "integer", "android");
        try { return id == 0 ? fallback : Resources.getSystem().getInteger(id); } catch (Exception e) { return fallback; }
    }

    // ------------------------------------------------------------------ rows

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

    /** A row that opens something: chevron on the right, a pressed shade while touched. */
    private LinearLayout linkRow(int color, String glyph, String title, TextView summary, View.OnClickListener click) {
        LinearLayout r = row(color, glyph, title, summary, text("›", 26, CHEVRON, false));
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
        s.setTrackTintList(new ColorStateList(new int[][]{{android.R.attr.state_checked}, {}}, new int[]{ACCENT, TRACK_OFF}));
        s.setOnCheckedChangeListener(change);
        LinearLayout r = row(color, glyph, title, summary, s);
        r.setOnClickListener(v -> { if (s.isEnabled()) s.toggle(); });
        return r;
    }

    /** An icon row with a slider under its title. */
    private LinearLayout slider(int color, String glyph, String title, int max, int value, java.util.function.IntConsumer change) {
        SeekBar bar = new SeekBar(this);
        bar.setMax(max);
        bar.setProgress(value);
        bar.setProgressTintList(ColorStateList.valueOf(ACCENT));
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
