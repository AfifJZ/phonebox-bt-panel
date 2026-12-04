package panel.btbridge;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.admin.DevicePolicyManager;
import android.bluetooth.BluetoothAdapter;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageInfo;
import android.graphics.Color;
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
import android.widget.Button;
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
 * time, battery, about, restart). Full Android Settings opens only through Advanced, which starts a 10-minute
 * maintenance window in the lockdown. Also takes commands from a PC (see handle()).
 */
public class MainActivity extends Activity {
    private static final int BG = 0xFF0B1416, CARD = 0xFF16222A, TEXT = 0xFFE6EEF0, MUTED = 0xFF8FA3A8, ACCENT = 0xFF2DD4BF;
    private final Handler handler = new Handler();
    private TextView linkText, timeText, batteryText, maintText, bandText;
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

    /** Extras from a PC: --es pc AA:BB:.. | --es lockdown on|off [--ez remove_owner true] | --es maintenance on|off */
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
        String maintenance = intent.getStringExtra("maintenance");
        if ("on".equals(maintenance)) Lockdown.startMaintenance(this, 10);
        else if ("off".equals(maintenance)) Lockdown.endMaintenance(this);
    }

    @Override protected void onResume() { super.onResume(); handler.post(refresh); }

    @Override protected void onPause() { handler.removeCallbacks(refresh); super.onPause(); }

    // ------------------------------------------------------------------ layout

    private View build() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BG);
        root.setPadding(dp(20), dp(12), dp(20), dp(12));

        LinearLayout head = row();
        TextView title = text("Panel settings", 22, TEXT, true);
        head.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        maintText = text("", 13, ACCENT, false);
        head.addView(maintText);
        head.addView(button("Done", v -> { Lockdown.endMaintenance(this); finish(); }));
        root.addView(head);

        LinearLayout grid = new LinearLayout(this);
        grid.setOrientation(LinearLayout.VERTICAL);
        LinearLayout r1 = row(), r2 = row();
        r1.addView(display()); r1.addView(sound()); r1.addView(bluetooth());
        r2.addView(time()); r2.addView(battery()); r2.addView(about());
        grid.addView(r1); grid.addView(r2);
        ScrollView scroll = new ScrollView(this);
        scroll.addView(grid);
        root.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
        return root;
    }

    private LinearLayout display() {
        LinearLayout c = card("Display");
        DevicePolicyManager dpm = (DevicePolicyManager) getSystemService(DEVICE_POLICY_SERVICE);
        int min = 15, max = 2047;
        int now = Settings.System.getInt(getContentResolver(), Settings.System.SCREEN_BRIGHTNESS, 1024);
        c.addView(text("Brightness", 13, MUTED, false));
        SeekBar bright = new SeekBar(this);
        bright.setMax(max - min);
        bright.setProgress(Math.max(0, now - min));
        bright.setOnSeekBarChangeListener(new OnUserSeek(p -> systemSetting(dpm, Settings.System.SCREEN_BRIGHTNESS, String.valueOf(p + min))));
        c.addView(bright);
        Switch auto = toggle("Auto brightness",
                Settings.System.getInt(getContentResolver(), Settings.System.SCREEN_BRIGHTNESS_MODE, 0) == 1,
                (b, on) -> systemSetting(dpm, Settings.System.SCREEN_BRIGHTNESS_MODE, on ? "1" : "0"));
        c.addView(auto);
        c.addView(toggle("Black camera band", CameraBand.wanted(this), (b, on) -> {
            CameraBand.setWanted(this, on);
            CameraBand band = BridgeService.cameraBand;
            if (band != null) band.refresh();
        }));
        bandText = text("", 12, MUTED, false);
        c.addView(bandText);
        c.addView(toggle("Edge gestures (Back, quick panel)", PanelGestures.wanted(this),
                (b, on) -> PanelGestures.setWanted(this, on)));

        return c;
    }

    private LinearLayout sound() {
        LinearLayout c = card("Sound");
        AudioManager am = (AudioManager) getSystemService(AUDIO_SERVICE);
        c.addView(text("Media", 13, MUTED, false));
        c.addView(volume(am, AudioManager.STREAM_MUSIC));
        c.addView(text("Notifications", 13, MUTED, false));
        c.addView(volume(am, AudioManager.STREAM_NOTIFICATION));
        return c;
    }

    private SeekBar volume(AudioManager am, int stream) {
        SeekBar s = new SeekBar(this);
        s.setMax(am.getStreamMaxVolume(stream));
        s.setProgress(am.getStreamVolume(stream));
        s.setOnSeekBarChangeListener(new OnUserSeek(p -> { try { am.setStreamVolume(stream, p, 0); } catch (Exception ignored) { } }));
        return s;
    }

    private LinearLayout bluetooth() {
        LinearLayout c = card("Bluetooth & link");
        linkText = text("", 14, TEXT, false);
        c.addView(linkText);
        c.addView(button("Pair new device", v -> {
            Lockdown.startMaintenance(this, 10);
            open(new Intent(Settings.ACTION_BLUETOOTH_SETTINGS));
        }));
        return c;
    }

    private LinearLayout time() {
        LinearLayout c = card("Time");
        timeText = text("", 14, TEXT, false);
        c.addView(timeText);
        c.addView(toggle("Big clock when the PC is idle or away", IdleClock.wanted(this), (b, on) -> IdleClock.setWanted(this, on)));
        c.addView(text("Show it after", 13, MUTED, false));
        HorizontalScrollView chips = new HorizontalScrollView(this);
        chips.addView(IdleClock.minuteChips(this));
        c.addView(chips);
        return c;
    }

    private LinearLayout battery() {
        LinearLayout c = card("Battery");
        batteryText = text("", 14, TEXT, false);
        c.addView(batteryText);
        return c;
    }

    private LinearLayout about() {
        LinearLayout c = card("About & system");
        c.addView(text(Build.MANUFACTURER + " " + Build.MODEL + "\nAndroid " + Build.VERSION.RELEASE + " · " + Build.VERSION.INCREMENTAL
                + "\nPanel settings " + version(getPackageName()) + " · PhoneBox " + version(Lockdown.PHONEBOX), 13, MUTED, false));
        LinearLayout buttons = row();
        buttons.addView(button("Restart", v -> new AlertDialog.Builder(this).setTitle("Restart the phone?")
                .setPositiveButton("Restart", (d, w) -> {
                    DevicePolicyManager dpm = (DevicePolicyManager) getSystemService(DEVICE_POLICY_SERVICE);
                    try { dpm.reboot(Lockdown.admin(this)); } catch (Exception ignored) { }
                }).setNegativeButton("Cancel", null).show()));
        buttons.addView(button("Advanced", v -> new AlertDialog.Builder(this).setTitle("Open full Android Settings?")
                .setMessage("Full Settings and Security can open for 10 minutes, or until you press Done here.")
                .setPositiveButton("Open", (d, w) -> {
                    Lockdown.startMaintenance(this, 10);
                    open(new Intent(Settings.ACTION_SETTINGS));
                }).setNegativeButton("Cancel", null).show()));
        c.addView(buttons);
        return c;
    }

    // ------------------------------------------------------------------ live values

    private void refresh() {
        BluetoothAdapter bt = BluetoothAdapter.getDefaultAdapter();
        linkText.setText("Bluetooth: " + (bt != null && bt.isEnabled() ? "on" : "off")
                + "\nPC: " + BridgeService.pcAddress(this)
                + "\nLink: " + BridgeService.status
                + "\nOpen streams: " + BridgeService.openStreams);
        Date now = new Date();
        String last = getSharedPreferences(BridgeService.PREFS, MODE_PRIVATE).getString(Lockdown.PREF_LAST_SYNC, "not yet");
        timeText.setText(DateFormat.getTimeFormat(this).format(now) + "   " + DateFormat.getLongDateFormat(this).format(now)
                + "\n" + TimeZone.getDefault().getID() + "\nSynced from PC: " + last);
        Intent b = registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        if (b != null) {
            int level = b.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) * 100 / Math.max(1, b.getIntExtra(BatteryManager.EXTRA_SCALE, 100));
            int status = b.getIntExtra(BatteryManager.EXTRA_STATUS, 0);
            boolean charging = status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL;
            batteryText.setText(level + "%  " + (charging ? "charging" : "on battery")
                    + "\nTemperature " + b.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) / 10f + " °C"
                    + "\nHealth " + (b.getIntExtra(BatteryManager.EXTRA_HEALTH, 0) == BatteryManager.BATTERY_HEALTH_GOOD ? "good" : "check"));
        }
        bandText.setText("Camera band: " + CameraBand.status);
        long left = Lockdown.maintenanceLeftMs(this);
        maintText.setText(left > 0 ? "Full Settings open: " + (left / 60000 + 1) + " min   " : "");
        handler.postDelayed(refresh, 1000);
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

    private LinearLayout card(String title) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setPadding(dp(16), dp(12), dp(16), dp(12));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(CARD);
        bg.setCornerRadius(dp(14));
        c.setBackground(bg);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1);
        lp.setMargins(dp(6), dp(6), dp(6), dp(6));
        c.setLayoutParams(lp);
        c.addView(text(title, 15, ACCENT, true));
        return c;
    }

    private LinearLayout row() {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        return r;
    }

    private TextView text(String s, int sp, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setPadding(0, dp(4), 0, dp(4));
        return t;
    }

    private Button button(String label, View.OnClickListener click) {
        Button b = new Button(this);
        b.setText(label);
        b.setAllCaps(false);
        b.setTextColor(BG);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(ACCENT);
        bg.setCornerRadius(dp(10));
        b.setBackground(bg);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(dp(4), dp(6), dp(4), dp(2));
        b.setLayoutParams(lp);
        b.setOnClickListener(click);
        return b;
    }

    private Switch toggle(String label, boolean on, CompoundButton.OnCheckedChangeListener change) {
        Switch s = new Switch(this);
        s.setText(label);
        s.setTextColor(TEXT);
        s.setChecked(on);
        s.setOnCheckedChangeListener(change);
        return s;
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
