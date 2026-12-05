package panel.btbridge;

import android.app.Activity;
import android.app.ActivityManager;
import android.app.AlertDialog;
import android.app.NotificationManager;
import android.app.admin.DevicePolicyManager;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.media.AudioManager;
import android.net.Uri;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.StatFs;
import android.os.SystemClock;
import android.provider.Settings;
import android.text.format.DateFormat;
import android.text.format.Formatter;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.TimeZone;

import static panel.btbridge.MiuiUi.*;

/**
 * A landscape copy of MIUI 12's Settings: MIUI's own main menu (its groups and order, read from Settings.apk's
 * res/xml/settings_headers.xml) on the left, the chosen page on the right. Pages this app can really control as device
 * owner are rebuilt here (Display, Sound & vibration, Bluetooth, Battery, My device, Apps, Additional settings with
 * Date & time and Developer options); every other entry opens MIUI's own page (upright with auto-rotate), and entries
 * whose app was removed are left out, as MIUI does. MIUI Settings stays as it is: this is an alternative.
 */
public class SettingsActivity extends Activity {
    private static final int NONE = 0, DEVICE = 1, BLUETOOTH = 2, DISPLAY = 3, SOUND = 4, BATTERY = 5, APPS = 6, ADDITIONAL = 7, DEVELOPER = 8;

    /** One menu entry: a page of its own here, or a link to MIUI's page. */
    static final class Entry {
        final String title, glyph; final int color, page; final Intent link;
        Entry(String title, int color, String glyph, int page, Intent link) { this.title = title; this.color = color; this.glyph = glyph; this.page = page; this.link = link; }
    }

    private final Handler handler = new Handler();
    private final List<View> menuRows = new ArrayList<>();
    private LinearLayout page;
    private TextView pageTitle;
    private Runnable live;
    /**
     * The page on show, kept across the screen being rebuilt: a MIUI page that opens upright rotates the phone, and on
     * the way back Android recreates this screen, which used to start over on Display.
     */
    private static int lastPage = DISPLAY;
    private static String lastTitle = "Display";

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        setContentView(build());
    }

    @Override protected void onPause() { if (live != null) handler.removeCallbacks(live); super.onPause(); }

    @Override protected void onResume() { super.onResume(); if (live != null) handler.post(live); }

    // ------------------------------------------------------------------ menu (MIUI's order)

    /**
     * MIUI's menu, in its order, trimmed to what the panel uses (the user's choice, 2026-12-05). Left out: Mi Account,
     * apps updater, SIM & mobile networks, Wi-Fi, hotspot, VPN, Connection & sharing, users, lock screen, home screen,
     * wallpaper, passwords, privacy, location, accounts, Mi AI, screen time, special features, feedback; all still in
     * MIUI Settings itself.
     */
    private List<List<Entry>> menu() {
        List<List<Entry>> g = new ArrayList<>();
        g.add(group(new Entry("My device", BLUE, "i", DEVICE, null)));
        g.add(group(new Entry("Bluetooth", BLUE, "B", BLUETOOTH, null)));
        g.add(group(
                new Entry("Display", 0xFFFFB300, "☀", DISPLAY, null),
                new Entry("Sound & vibration", 0xFF34C759, "♪", SOUND, null),
                new Entry("Notifications", 0xFFFF3B30, "!", NONE, action("android.settings.ALL_APPS_NOTIFICATION_SETTINGS"))));
        g.add(group(
                new Entry("Battery & performance", 0xFF34C759, "⚡", BATTERY, null),
                new Entry("Apps", BLUE, "⚙", APPS, null),
                // MIUI's Security app: app permissions such as "Display pop-up window", which the panel's overlays need
                new Entry("Security", 0xFF34C759, "✓", NONE, getPackageManager().getLaunchIntentForPackage("com.miui.securitycenter")),
                new Entry("Additional settings", 0xFF8E8E93, "…", ADDITIONAL, null)));
        return g;
    }

    /** The entries whose page is here or whose MIUI page still exists (removed apps are left out). */
    private List<Entry> group(Entry... entries) {
        List<Entry> l = new ArrayList<>();
        for (Entry e : entries) if (e.page != NONE || (e.link != null && getPackageManager().resolveActivity(e.link, 0) != null)) l.add(e);
        return l;
    }

    private static Intent action(String a) { return new Intent(a); }
    private static Intent comp(String pkg, String cls) { return new Intent(Intent.ACTION_MAIN).setClassName(pkg, cls); }
    private static Intent miuiSettings() { return new Intent(Settings.ACTION_SETTINGS); }
    /** One of MIUI Settings' own pages, opened directly (its SubSettings shows the page named by its fragment class). */
    private static Intent sub(String fragment) {
        return new Intent(Intent.ACTION_MAIN).setClassName("com.android.settings", "com.android.settings.SubSettings")
                .putExtra(":settings:show_fragment", "com.android.settings." + fragment);
    }
    /** A link row, left out when its MIUI page is gone (its app removed), as MIUI leaves it out. */
    private void linkIf(String title, int color, String glyph, String summary, Intent i) {
        if (getPackageManager().resolveActivity(i, 0) == null) return;
        page.addView(linkRow(this, color, glyph, title, summary, v -> launch(i)));
    }

    // ------------------------------------------------------------------ layout

    private View build() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.HORIZONTAL);
        root.setBackgroundColor(BG);
        root.setForceDarkAllowed(false);
        root.setPadding(dp(this, 20), dp(this, 8), dp(this, 20), 0);

        // left: back arrow, "Settings", MIUI's menu
        LinearLayout left = column(this);
        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView back = text(this, "←", 26, TEXT, false);
        back.setPadding(dp(this, 6), dp(this, 4), dp(this, 14), dp(this, 4));
        back.setOnClickListener(v -> finish());
        head.addView(back);
        head.addView(text(this, "Settings", 20, TEXT, true));
        left.addView(head, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(this, 56)));
        LinearLayout list = column(this);
        Entry first = null;
        for (List<Entry> grp : menu()) {
            if (grp.isEmpty()) continue;
            View gap = new View(this);
            list.addView(gap, new LinearLayout.LayoutParams(1, dp(this, 12)));
            for (Entry e : grp) {
                LinearLayout r = row(this, e.color, e.glyph, e.title, null, e.page == NONE ? chevron(this) : null);
                r.setMinimumHeight(dp(this, 52));
                r.setTag(e);
                pressable(this, r);
                r.setOnClickListener(v -> choose(e, r));
                menuRows.add(r);
                list.addView(r);
                if (first == null && e.page == DISPLAY) first = e;
            }
        }
        ScrollView leftScroll = new ScrollView(this);
        leftScroll.setVerticalScrollBarEnabled(false);
        leftScroll.addView(list);
        left.addView(leftScroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
        root.addView(left, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 38));

        View divider = new View(this);
        divider.setBackgroundColor(DIVIDER);
        LinearLayout.LayoutParams dl = new LinearLayout.LayoutParams(dp(this, 1), ViewGroup.LayoutParams.MATCH_PARENT);
        dl.setMargins(dp(this, 16), dp(this, 12), dp(this, 24), 0);
        root.addView(divider, dl);

        // right: the chosen page
        LinearLayout right = column(this);
        pageTitle = text(this, "", 20, TEXT, true);
        pageTitle.setGravity(Gravity.CENTER_VERTICAL);
        right.addView(pageTitle, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(this, 56)));
        page = column(this);
        page.setPadding(0, 0, 0, dp(this, 24));
        ScrollView rightScroll = new ScrollView(this);
        rightScroll.setVerticalScrollBarEnabled(false);
        rightScroll.addView(page);
        right.addView(rightScroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
        root.addView(right, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 62));

        if (first != null) showPage(lastTitle, lastPage);
        return root;
    }

    private void choose(Entry e, View row) {
        if (e.page == NONE) { launch(e.link); return; }
        showPage(e.title, e.page);
    }

    private void showPage(String title, int which) {
        for (View r : menuRows) {
            Entry e = (Entry) r.getTag();
            boolean on = e.page == which || (which == DEVELOPER && e.page == ADDITIONAL);
            if (on) {
                GradientDrawable bg = new GradientDrawable();
                bg.setColor(SELECTED);
                bg.setCornerRadius(dp(this, 12));
                r.setBackground(bg);
            } else pressable(this, r);
        }
        if (live != null) handler.removeCallbacks(live);
        live = null;
        lastPage = which;
        lastTitle = title;
        pageTitle.setText(title);
        page.removeAllViews();
        switch (which) {
            case DISPLAY: display(); break;
            case SOUND: sound(); break;
            case BLUETOOTH: bluetooth(); break;
            case BATTERY: battery(); break;
            case DEVICE: device(); break;
            case APPS: apps(); break;
            case ADDITIONAL: additional(); break;
            case DEVELOPER: developer(); break;
            default: break;
        }
        if (live != null) handler.post(live);
    }

    /** Runs [update] now and every second while this page shows. */
    private void every(Runnable update) { live = new Repeat(handler, update); }

    /** A named class, not an anonymous one: the d8 in build-tools 34 crashes on anonymous and inner classes. */
    static final class Repeat implements Runnable {
        private final Handler h; private final Runnable update;
        Repeat(Handler h, Runnable update) { this.h = h; this.update = update; }
        @Override public void run() { update.run(); h.postDelayed(this, 1000); }
    }

    // ------------------------------------------------------------------ native pages

    private void display() {
        DevicePolicyManager dpm = (DevicePolicyManager) getSystemService(DEVICE_POLICY_SERVICE);
        header(this, page, "Brightness");
        int min = 15, max = 2047;
        int now = Settings.System.getInt(getContentResolver(), Settings.System.SCREEN_BRIGHTNESS, 1024);
        page.addView(slider(this, 0xFFFFB300, "☀", "Brightness level", max - min, Math.max(0, now - min),
                p -> systemSetting(dpm, Settings.System.SCREEN_BRIGHTNESS, String.valueOf(p + min))));
        page.addView(switchRow(this, 0xFFFF9500, "A", "Automatic brightness", summary(this, "Adjusts to the light around the panel"),
                Settings.System.getInt(getContentResolver(), Settings.System.SCREEN_BRIGHTNESS_MODE, 0) == 1,
                (b, on) -> systemSetting(dpm, Settings.System.SCREEN_BRIGHTNESS_MODE, on ? "1" : "0")));
        header(this, page, "Screen");
        int timeout = Settings.System.getInt(getContentResolver(), Settings.System.SCREEN_OFF_TIMEOUT, 60000);
        page.addView(row(this, 0xFF5856D6, "◷", "Sleep", summary(this, "Unused while charging: the panel stays on"), null));
        page.addView(chips(new String[]{"30 s", "1 min", "2 min", "5 min", "10 min", "30 min"},
                new int[]{30_000, 60_000, 120_000, 300_000, 600_000, 1_800_000}, timeout,
                v -> systemSetting(dpm, Settings.System.SCREEN_OFF_TIMEOUT, String.valueOf(v))));
        page.addView(switchRow(this, 0xFF5E5E5E, "◐", "Black camera band", summary(this, CameraBand.status), CameraBand.wanted(this), (b, on) -> {
            CameraBand.setWanted(this, on);
            CameraBand band = BridgeService.cameraBand;
            if (band != null) band.refresh();
        }));
        page.addView(switchRow(this, 0xFF34C759, "R", "Auto-rotate screen", summary(this, "MIUI Settings turns upright with the phone; the panel stays landscape"),
                Settings.System.getInt(getContentResolver(), Settings.System.ACCELEROMETER_ROTATION, 0) == 1,
                (b, on) -> systemSetting(dpm, Settings.System.ACCELEROMETER_ROTATION, on ? "1" : "0")));
        // MIUI's own Display pages, opened directly
        header(this, page, "Navigation");
        page.addView(linkRow(this, BLUE, "N", "Full screen display", "System navigation: buttons or full screen gestures",
                v -> launch(sub("FullScreenDisplaySettings"))));
        header(this, page, "Colour and text");
        page.addView(linkRow(this, 0xFF5856D6, "☾", "Dark theme", null, v -> launch(sub("display.DarkUISettings"))));
        page.addView(linkRow(this, 0xFFFF9500, "◉", "Reading mode", null, v -> launch(sub("display.PaperModeFragment"))));
        page.addView(linkRow(this, 0xFFFF2D55, "◐", "Colour scheme", null, v -> launch(sub("display.ScreenEffectFragment"))));
        page.addView(linkRow(this, 0xFF8E8E93, "A", "Text size", null,
                v -> launch(comp("com.android.settings", "com.android.settings.Settings$PageLayoutActivity"))));
        header(this, page, "System");
        page.addView(linkRow(this, 0xFF5AC8FA, "▤", "Control center & Notification shade", null, v -> launch(sub("NotchStatusBarSettings"))));
        page.addView(linkRow(this, 0xFF8E8E93, "…", "All display settings", "MIUI's Display page", v -> launch(action(Settings.ACTION_DISPLAY_SETTINGS))));
    }

    private void sound() {
        AudioManager am = (AudioManager) getSystemService(AUDIO_SERVICE);
        header(this, page, "Volume");
        int[][] streams = {{AudioManager.STREAM_MUSIC, 0xFF34C759}, {AudioManager.STREAM_RING, 0xFFFF9500},
                {AudioManager.STREAM_NOTIFICATION, 0xFFFF3B30}, {AudioManager.STREAM_ALARM, 0xFF5856D6}, {AudioManager.STREAM_SYSTEM, 0xFF8E8E93}};
        String[] names = {"Media", "Ringtone", "Notifications", "Alarms", "System"};
        String[] glyphs = {"♪", "♫", "!", "⏰", "⚙"};
        for (int i = 0; i < streams.length; i++) {
            int stream = streams[i][0];
            page.addView(slider(this, streams[i][1], glyphs[i], names[i], am.getStreamMaxVolume(stream), am.getStreamVolume(stream),
                    p -> { try { am.setStreamVolume(stream, p, 0); } catch (Exception ignored) { } }));
        }
        header(this, page, "Do not disturb");
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (nm.isNotificationPolicyAccessGranted()) {
            page.addView(switchRow(this, 0xFF5856D6, "☾", "Do not disturb", summary(this, "Silences notifications on the panel"),
                    nm.getCurrentInterruptionFilter() != NotificationManager.INTERRUPTION_FILTER_ALL,
                    (b, on) -> nm.setInterruptionFilter(on ? NotificationManager.INTERRUPTION_FILTER_PRIORITY : NotificationManager.INTERRUPTION_FILTER_ALL)));
        }
        page.addView(linkRow(this, 0xFF5856D6, "☾", "Do not disturb schedule", "In MIUI's settings",
                v -> launch(action("android.settings.ZEN_MODE_SETTINGS"))));
        header(this, page, "More");
        page.addView(linkRow(this, 0xFF8E8E93, "…", "Ringtones, vibration, system sounds", "In MIUI's Sound settings",
                v -> launch(action(Settings.ACTION_SOUND_SETTINGS))));
    }

    private void bluetooth() {
        BluetoothAdapter bt = BluetoothAdapter.getDefaultAdapter();
        header(this, page, "Bluetooth");
        TextView state = summary(this, "");
        page.addView(switchRow(this, BLUE, "B", "Bluetooth", summary(this, "The PC link runs over Bluetooth"), bt != null && bt.isEnabled(), (b, on) -> {
            if (bt == null) return;
            if (on) { bt.enable(); return; }
            new AlertDialog.Builder(this).setTitle("Turn Bluetooth off?")
                    .setMessage("The panel loses its link to the PC until Bluetooth is back on.")
                    .setPositiveButton("Turn off", (d, w) -> bt.disable())
                    .setNegativeButton("Cancel", (d, w) -> b.setChecked(true)).show();
        }));
        page.addView(row(this, 0xFF5AC8FA, "⇄", "PC link", state, null));
        header(this, page, "Paired devices");
        LinearLayout paired = column(this);
        page.addView(paired);
        page.addView(linkRow(this, 0xFF5AC8FA, "+", "Pair new device", "In MIUI's Bluetooth settings",
                v -> launch(action(Settings.ACTION_BLUETOOTH_SETTINGS))));
        every(() -> {
            state.setText(BridgeService.status + "  ·  " + BridgeService.openStreams + " open streams");
            if (paired.getChildCount() == 0 && bt != null) {
                for (BluetoothDevice d : bt.getBondedDevices()) {
                    String name = d.getName() == null ? d.getAddress() : d.getName();
                    boolean pc = d.getAddress().equalsIgnoreCase(BridgeService.pcAddress(this));
                    paired.addView(row(this, pc ? BLUE : 0xFF3A3A3A, pc ? "⌂" : "B", name, summary(this, d.getAddress() + (pc ? "  ·  this panel's PC" : "")), null));
                }
            }
        });
    }

    private void battery() {
        header(this, page, "Battery");
        TextView level = text(this, "", 44, TEXT, true);
        TextView state = summary(this, "");
        LinearLayout big = column(this);
        big.setPadding(dp(this, 4), dp(this, 6), 0, dp(this, 10));
        big.addView(level);
        big.addView(state);
        page.addView(big);
        TextView temp = summary(this, ""), volt = summary(this, ""), health = summary(this, "");
        page.addView(row(this, 0xFFFF9500, "♨", "Temperature", temp, null));
        page.addView(row(this, 0xFF5AC8FA, "V", "Voltage", volt, null));
        page.addView(row(this, 0xFF34C759, "♥", "Health", health, null));
        header(this, page, "More");
        Intent power = action("miui.intent.action.POWER_MANAGER");
        page.addView(linkRow(this, 0xFF34C759, "⚡", "Battery saver and performance", "In MIUI's Battery & performance",
                v -> launch(getPackageManager().resolveActivity(power, 0) != null ? power : action(Intent.ACTION_POWER_USAGE_SUMMARY))));
        every(() -> {
            Intent b = registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
            if (b == null) return;
            int pct = b.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) * 100 / Math.max(1, b.getIntExtra(BatteryManager.EXTRA_SCALE, 100));
            int st = b.getIntExtra(BatteryManager.EXTRA_STATUS, 0);
            int plug = b.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0);
            level.setText(pct + "%");
            state.setText((st == BatteryManager.BATTERY_STATUS_FULL ? "Full" : st == BatteryManager.BATTERY_STATUS_CHARGING ? "Charging" : "On battery")
                    + (plug == BatteryManager.BATTERY_PLUGGED_USB ? " over USB" : plug == BatteryManager.BATTERY_PLUGGED_AC ? " from a charger" : "")
                    + "  ·  " + b.getStringExtra(BatteryManager.EXTRA_TECHNOLOGY));
            temp.setText(b.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) / 10f + " °C");
            volt.setText(b.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0) / 1000f + " V");
            int h = b.getIntExtra(BatteryManager.EXTRA_HEALTH, 0);
            health.setText(h == BatteryManager.BATTERY_HEALTH_GOOD ? "Good" : h == BatteryManager.BATTERY_HEALTH_OVERHEAT ? "Overheating"
                    : h == BatteryManager.BATTERY_HEALTH_COLD ? "Cold" : "Check");
        });
    }

    private void device() {
        ActivityManager.MemoryInfo mem = new ActivityManager.MemoryInfo();
        ((ActivityManager) getSystemService(ACTIVITY_SERVICE)).getMemoryInfo(mem);
        StatFs fs = new StatFs(Environment.getDataDirectory().getPath());
        long total = fs.getTotalBytes(), free = fs.getAvailableBytes();
        header(this, page, "Device");
        page.addView(row(this, BLUE, "i", Build.MANUFACTURER + " " + Build.MODEL, summary(this, "Redmi 9C · " + Build.DEVICE), null));
        page.addView(row(this, 0xFFFF6900, "M", "MIUI version", summary(this, prop("ro.miui.ui.version.name") + " · " + Build.VERSION.INCREMENTAL), null));
        page.addView(row(this, 0xFF34C759, "A", "Android version", summary(this, Build.VERSION.RELEASE + " · security patch " + Build.VERSION.SECURITY_PATCH), null));
        page.addView(row(this, 0xFF5856D6, "⚙", "Processor", summary(this, prop("ro.board.platform").toUpperCase() + " · " + Runtime.getRuntime().availableProcessors() + " cores"), null));
        page.addView(row(this, 0xFFFF9500, "R", "Memory", summary(this, Formatter.formatShortFileSize(this, mem.totalMem) + " RAM · "
                + Formatter.formatShortFileSize(this, mem.availMem) + " free"), null));
        page.addView(row(this, 0xFF5AC8FA, "S", "Storage", summary(this, Formatter.formatShortFileSize(this, total - free) + " used of "
                + Formatter.formatShortFileSize(this, total)), null));
        page.addView(row(this, 0xFF8E8E93, "K", "Kernel", summary(this, String.valueOf(System.getProperty("os.version"))), null));
        TextView up = summary(this, "");
        page.addView(row(this, 0xFF8E8E93, "◷", "Up time", up, null));
        header(this, page, "Panel");
        page.addView(linkRow(this, 0xFF2DD4BF, "P", "Panel settings " + version(getPackageName()), "PhoneBox " + version(Lockdown.PHONEBOX)
                + " · " + (Lockdown.isOwner(this) ? "device owner" : "not device owner"),
                v -> startActivity(new Intent(this, MainActivity.class))));
        header(this, page, "More");
        page.addView(linkRow(this, 0xFF8E8E93, "…", "All specs", "In MIUI's My device", v -> launch(action(Settings.ACTION_DEVICE_INFO_SETTINGS))));
        page.addView(linkRow(this, 0xFF5AC8FA, "S", "Storage", "In MIUI's storage settings", v -> launch(action(Settings.ACTION_INTERNAL_STORAGE_SETTINGS))));
        every(() -> {
            long s = SystemClock.elapsedRealtime() / 1000;
            up.setText(s / 86400 + " d " + (s / 3600) % 24 + " h " + (s / 60) % 60 + " min");
        });
    }

    private void apps() {
        header(this, page, "Installed apps");
        page.addView(linkRow(this, BLUE, "⚙", "Manage apps", "Permissions, storage, defaults · in MIUI's Apps",
                v -> launch(action("android.settings.MANAGE_APPLICATIONS_SETTINGS"))));
        LinearLayout list = column(this);
        TextView loading = summary(this, "Loading…");
        list.addView(loading);
        page.addView(list);
        PackageManager pm = getPackageManager();
        Context c = this;
        new Thread(() -> {
            List<ApplicationInfo> all = pm.getInstalledApplications(0);
            List<Object[]> rows = new ArrayList<>();
            for (ApplicationInfo ai : all) {
                if (pm.getLaunchIntentForPackage(ai.packageName) == null) continue; // the apps people see, as MIUI lists by default
                rows.add(new Object[]{String.valueOf(pm.getApplicationLabel(ai)), ai.packageName, pm.getApplicationIcon(ai),
                        (ai.flags & ApplicationInfo.FLAG_SYSTEM) != 0});
            }
            Collections.sort(rows, (a, b) -> ((String) a[0]).compareToIgnoreCase((String) b[0]));
            handler.post(() -> {
                if (page.indexOfChild(list) < 0) return; // another page by now
                list.removeAllViews();
                header(c, list, rows.size() + " apps");
                for (Object[] r : rows) {
                    String pkg = (String) r[1];
                    LinearLayout row = row(c, 0, "", (String) r[0], summary(c, pkg + ((Boolean) r[3] ? "  ·  system" : "")), chevron(c));
                    ImageView icon = new ImageView(c);
                    icon.setImageDrawable((Drawable) r[2]);
                    row.addView(icon, 0, new LinearLayout.LayoutParams(dp(c, 34), dp(c, 34)));
                    ((LinearLayout) row.getChildAt(1)).setPadding(dp(c, 18), 0, dp(c, 12), 0);
                    pressable(c, row);
                    row.setOnClickListener(v -> launch(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + pkg))));
                    list.addView(row);
                }
            });
        }, "apps").start();
    }

    private void additional() {
        header(this, page, "Date & time");
        TextView now = summary(this, "");
        page.addView(linkRow(this, 0xFF8E7CF0, "◷", "Date & time", null, v -> launch(action(Settings.ACTION_DATE_SETTINGS))));
        LinearLayout dt = (LinearLayout) ((LinearLayout) page.getChildAt(page.getChildCount() - 1)).getChildAt(1);
        dt.addView(now);
        // every entry of MIUI's own Additional settings, in its order (res/xml/other_personal_settings.xml)
        header(this, page, "Language and region");
        page.addView(linkRow(this, BLUE, "A", "Languages & input", null, v -> launch(sub("language.MiuiLanguageAndInputSettings"))));
        page.addView(linkRow(this, 0xFF34C759, "G", "Region", null, v -> launch(sub("locale.MiuiLocaleSettings"))));
        header(this, page, "Screen and gestures");
        page.addView(linkRow(this, BLUE, "N", "Full screen display", "System navigation: buttons or full screen gestures",
                v -> launch(sub("FullScreenDisplaySettings"))));
        linkIf("Ignore accidental touch on the edges", 0xFF5856D6, "i", null,
                comp("com.android.settings", "com.android.settings.Settings$EdgeSettingsActivity"));
        page.addView(linkRow(this, 0xFFFF9500, "☝", "Gesture shortcuts", null, v -> launch(sub("GestureShortcutSettingsFragment"))));
        page.addView(linkRow(this, 0xFFFF9500, "K", "Button shortcuts", null, v -> launch(sub("KeySettings"))));
        page.addView(linkRow(this, 0xFF34C759, "●", "Notification light", null, v -> launch(sub("LedSettings"))));
        linkIf("Quick ball", 0xFF5AC8FA, "◎", null, action("miui.intent.action.TOUCH_ASSISTANT_SETTINGS").setPackage("com.miui.touchassistant"));
        page.addView(linkRow(this, 0xFF8E8E93, "1", "One-handed mode", null, v -> launch(sub("display.HandyModeFragment"))));
        header(this, page, "Other");
        linkIf("Clear speaker", 0xFF34C759, "♪", null, action("android.settings.SPEAKER_SETTINGS"));
        page.addView(linkRow(this, 0xFF34C759, "♿", "Accessibility", null,
                v -> launch(comp("com.android.settings", "com.android.settings.accessibility.MiuiAccessibilitySettingsActivity"))));
        page.addView(linkRow(this, 0xFFFF2D55, "V", "Beautify for video calls", null, v -> launch(sub("personal.BeautyCameraSettings"))));
        linkIf("Enterprise mode", 0xFF8E8E93, "▣", null, action("miui.intent.action.ENTERPRISE_ACTIVATION").setPackage("com.miui.securitycore"));
        page.addView(linkRow(this, 0xFFFF9500, "{}", "Developer options", "USB debugging, stay awake, animations",
                v -> showPage("Developer options", DEVELOPER)));
        page.addView(linkRow(this, 0xFF5AC8FA, "O", "OTG", null, v -> launch(sub("OtgSettings"))));
        every(() -> {
            Date d = new Date();
            String last = getSharedPreferences(BridgeService.PREFS, MODE_PRIVATE).getString(Lockdown.PREF_LAST_SYNC, "not yet");
            now.setText(DateFormat.getTimeFormat(this).format(d) + "  ·  " + DateFormat.getLongDateFormat(this).format(d)
                    + "\n" + TimeZone.getDefault().getID() + "  ·  set from the PC " + last);
        });
    }

    private void developer() {
        DevicePolicyManager dpm = (DevicePolicyManager) getSystemService(DEVICE_POLICY_SERVICE);
        header(this, page, "Debugging");
        page.addView(switchRow(this, 0xFF34C759, "⌁", "USB debugging", summary(this, "Lets the PC update the panel over USB"),
                Settings.Global.getInt(getContentResolver(), Settings.Global.ADB_ENABLED, 0) == 1,
                (b, on) -> globalSetting(dpm, Settings.Global.ADB_ENABLED, on ? "1" : "0")));
        page.addView(switchRow(this, 0xFFFFB300, "☀", "Stay awake while charging", summary(this, "The screen never sleeps on the cable"),
                Settings.Global.getInt(getContentResolver(), Settings.Global.STAY_ON_WHILE_PLUGGED_IN, 0) != 0,
                (b, on) -> globalSetting(dpm, Settings.Global.STAY_ON_WHILE_PLUGGED_IN, on ? "7" : "0")));
        header(this, page, "Animation speed");
        float scale = Settings.Global.getFloat(getContentResolver(), Settings.Global.ANIMATOR_DURATION_SCALE, 1f);
        page.addView(row(this, 0xFF5856D6, "▶", "Window, transition and animator scale", summary(this, "Shorter is snappier"), null));
        page.addView(chips(new String[]{"Off", "0.5×", "1×", "1.5×", "2×"}, new int[]{0, 50, 100, 150, 200}, Math.round(scale * 100), v -> {
            String s = String.valueOf(v / 100f);
            for (String key : new String[]{Settings.Global.WINDOW_ANIMATION_SCALE, Settings.Global.TRANSITION_ANIMATION_SCALE, Settings.Global.ANIMATOR_DURATION_SCALE}) {
                try { Settings.Global.putString(getContentResolver(), key, s); } catch (Exception e) { toast("Needs WRITE_SECURE_SETTINGS"); }
            }
        }));
        header(this, page, "More");
        page.addView(linkRow(this, 0xFF8E8E93, "…", "All developer options", "In MIUI's settings",
                v -> launch(action(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS))));
    }

    // ------------------------------------------------------------------ helpers

    /** A row of choice chips (MIUI blue when chosen); [values][i] goes to [pick]. */
    private View chips(String[] labels, int[] values, int current, java.util.function.IntConsumer pick) {
        LinearLayout row = new LinearLayout(this);
        TextView[] chips = new TextView[labels.length];
        int[] chosen = {current};
        for (int i = 0; i < labels.length; i++) {
            int v = values[i];
            TextView chip = text(this, labels[i], 14, TEXT, false);
            chip.setGravity(Gravity.CENTER);
            chip.setMinWidth(dp(this, 60));
            chip.setPadding(dp(this, 14), dp(this, 8), dp(this, 14), dp(this, 8));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.setMargins(0, 0, dp(this, 8), 0);
            row.addView(chip, lp);
            chips[i] = chip;
            chip.setOnClickListener(x -> { chosen[0] = v; pick.accept(v); paintChips(chips, values, chosen[0]); });
        }
        paintChips(chips, values, current);
        HorizontalScrollView scroll = new HorizontalScrollView(this);
        scroll.setHorizontalScrollBarEnabled(false);
        scroll.setPadding(dp(this, 56), 0, 0, dp(this, 10));
        scroll.setClipToPadding(false);
        scroll.addView(row);
        return scroll;
    }

    private void paintChips(TextView[] chips, int[] values, int current) {
        for (int i = 0; i < chips.length; i++) {
            boolean on = values[i] == current;
            GradientDrawable bg = new GradientDrawable();
            bg.setCornerRadius(dp(this, 18));
            if (on) bg.setColor(BLUE); else bg.setStroke(dp(this, 1), TRACK_OFF);
            chips[i].setBackground(bg);
            chips[i].setTextColor(on ? 0xFFFFFFFF : TEXT);
        }
    }

    /** Opens MIUI's page; if MIUI refuses it, MIUI Settings itself. */
    private void launch(Intent i) {
        if (i == null) return;
        try { startActivity(new Intent(i).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); }
        catch (Exception e) {
            try { startActivity(miuiSettings().addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); toast("Opened MIUI Settings"); } catch (Exception ignored) { }
        }
    }

    private void systemSetting(DevicePolicyManager dpm, String key, String value) {
        try { dpm.setSystemSetting(Lockdown.admin(this), key, value); }
        catch (Exception e) { try { Settings.System.putString(getContentResolver(), key, value); } catch (Exception f) { toast("Can't change " + key); } }
    }

    private void globalSetting(DevicePolicyManager dpm, String key, String value) {
        try { dpm.setGlobalSetting(Lockdown.admin(this), key, value); }
        catch (Exception e) { try { Settings.Global.putString(getContentResolver(), key, value); } catch (Exception f) { toast("Can't change " + key); } }
    }

    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_SHORT).show(); }

    private String version(String pkg) {
        try { PackageInfo p = getPackageManager().getPackageInfo(pkg, 0); return p.versionName; } catch (Exception e) { return "?"; }
    }

    private static String prop(String key) {
        try {
            Class<?> sp = Class.forName("android.os.SystemProperties");
            return String.valueOf(sp.getMethod("get", String.class, String.class).invoke(null, key, "?"));
        } catch (Exception e) { return "?"; }
    }
}
