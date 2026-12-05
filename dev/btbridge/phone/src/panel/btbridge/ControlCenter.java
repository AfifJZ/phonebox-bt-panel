package panel.btbridge;

import android.accessibilityservice.AccessibilityService;
import android.app.UiModeManager;
import android.app.admin.DevicePolicyManager;
import android.bluetooth.BluetoothAdapter;
import android.content.Context;
import android.content.Intent;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.PorterDuff;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraManager;
import android.media.AudioManager;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.provider.Settings;
import android.util.Log;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.util.function.DoubleConsumer;

/**
 * The panel's Control center, a copy of MIUI 12's (colours and sizes read from MiuiSystemUI.apk's qs_control_* resources,
 * dark theme) with what MIUI 12.0 won't allow there: no Wi-Fi or Mobile data tiles, and a volume slider like the
 * brightness one. A swipe down on the right half of the top edge opens it (MIUI's own pull-down keeps the left half for
 * notifications); a tap beside it or a swipe up closes it. Right: Bluetooth and Flashlight, brightness with Auto, volume
 * with Mute. Left: Lock orientation, Mute, Reading mode, Dark mode, Lock, Screenshot, Battery saver, Settings (the
 * panel's own landscape Settings), Auto swipe (PhoneBox's page rotation, set on the PC through the bridge), USB
 * debugging. A small gear at the top right opens the official MIUI Settings.
 * An accessibility service only to draw above the status bar and catch the swipe; it reads nothing on screen.
 */
public class ControlCenter extends AccessibilityService {
    static final String COMPONENT = "panel.btbridge/panel.btbridge.ControlCenter";
    // MIUI 12 Control center, dark theme (night values of qs_control_*)
    private static final int ON = 0xFF0073DD, OFF = 0x1FFFFFFF, UNAVAILABLE = 0x0FFFFFFF, LABEL = 0xE6FFFFFF, SUB = 0x99FFFFFF,
            SLIDER_BG = 0x1FFFFFFF, SLIDER_FILL = 0x99FFFFFF, SLIDER_ICON_LOW = 0xB2000000, SCRIM = 0xFF6E6E6E; // the grey of MIUI's own notification shade on this phone (read from a screenshot)
    private final Handler main = new Handler(Looper.getMainLooper());
    private WindowManager wm;
    private View strip;
    private FrameLayout panel;
    private long openedAt;
    private Runnable refresher;
    private boolean torchOn;
    private String torchId;
    private long confirmBtOffUntil;
    /** PhoneBox's page rotation as the PC last reported it (PANEL frame): 1 on, 0 off, -1 not known yet. */
    static volatile int autoSwipe = -1;
    private static volatile ControlCenter running;

    @Override protected void onServiceConnected() {
        running = this;
        wm = (WindowManager) getSystemService(WINDOW_SERVICE);
        try {
            CameraManager cm = (CameraManager) getSystemService(CAMERA_SERVICE);
            for (String id : cm.getCameraIdList()) {
                Boolean flash = cm.getCameraCharacteristics(id).get(CameraCharacteristics.FLASH_INFO_AVAILABLE);
                if (Boolean.TRUE.equals(flash)) { torchId = id; break; }
            }
            cm.registerTorchCallback(new TorchWatch(this), main);
        } catch (Exception e) { Log.w(BridgeService.TAG, "torch: " + e.getMessage()); }
        addStrip();
    }

    /**
     * Another app coming to the front (Home, a notification's app, MIUI's own screens) closes the panel. Which app is in
     * front also goes to the idle clock, which starts PhoneBox's panel afresh in an outage only while PhoneBox is in front.
     */
    @Override public void onAccessibilityEvent(AccessibilityEvent event) {
        if (event.getEventType() != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return;
        CharSequence pkg = event.getPackageName();
        if (pkg == null) return;
        IdleClock.onFrontApp(this, pkg.toString());
        if (panel != null && !getPackageName().contentEquals(pkg) && SystemClock.elapsedRealtime() - openedAt > 800) close(false);
    }

    @Override public void onInterrupt() { }

    @Override public void onConfigurationChanged(Configuration c) {
        super.onConfigurationChanged(c);
        removeStrip();
        addStrip();
        if (panel != null) close(false);
    }

    @Override public void onDestroy() { running = null; removeStrip(); if (panel != null) close(false); super.onDestroy(); }

    /** A PANEL frame from the PC bridge (any thread): {"rotate": bool}, PhoneBox's page rotation. */
    static void onPanel(String json) {
        try { autoSwipe = new org.json.JSONObject(json).optBoolean("rotate", false) ? 1 : 0; }
        catch (Exception e) { Log.w(BridgeService.TAG, "panel frame: " + e.getMessage()); return; }
        ControlCenter cc = running;
        if (cc != null) cc.main.post(cc::refresh);
    }

    /**
     * The panel's background: takes a mostly upward drag from any child (a slider asks it not to, so its drags stay
     * its own) and closes on it; a tap on itself (beside the tiles) closes too. Notes the last touch for the 30 s close.
     */
    static final class Scrim extends FrameLayout {
        private final Runnable close;
        private final int slop, swipe;
        private float downX, downY;
        long lastTouch = SystemClock.elapsedRealtime();
        Scrim(Context c, Runnable close) {
            super(c);
            this.close = close;
            slop = dp(c, 8); swipe = dp(c, 36);
        }
        @Override public boolean dispatchTouchEvent(MotionEvent e) { lastTouch = SystemClock.elapsedRealtime(); return super.dispatchTouchEvent(e); }
        @Override public boolean onInterceptTouchEvent(MotionEvent e) {
            if (e.getActionMasked() == MotionEvent.ACTION_DOWN) { downX = e.getRawX(); downY = e.getRawY(); return false; }
            if (e.getActionMasked() == MotionEvent.ACTION_MOVE) {
                float dy = downY - e.getRawY(), dx = Math.abs(e.getRawX() - downX);
                return dy > slop * 2 && dy > dx * 1.5f;
            }
            return false;
        }
        @Override public boolean onTouchEvent(MotionEvent e) {
            if (e.getActionMasked() == MotionEvent.ACTION_DOWN) { downX = e.getRawX(); downY = e.getRawY(); }
            else if (e.getActionMasked() == MotionEvent.ACTION_UP) {
                float dy = downY - e.getRawY(), moved = Math.abs(dy) + Math.abs(e.getRawX() - downX);
                if (dy > swipe || moved < slop) close.run();
            }
            return true;
        }
    }

    /** The torch's state, from the camera service (a named class: d8 in build-tools 34 crashes on anonymous ones). */
    static final class TorchWatch extends CameraManager.TorchCallback {
        private final ControlCenter cc;
        TorchWatch(ControlCenter cc) { this.cc = cc; }
        @Override public void onTorchModeChanged(String id, boolean enabled) { if (id.equals(cc.torchId)) { cc.torchOn = enabled; cc.refreshSoon(); } }
    }

    // ------------------------------------------------------------------ the swipe strip

    private void addStrip() {
        if (strip != null) return;
        int w = getResources().getDisplayMetrics().widthPixels;
        View s = new View(this);
        float[] downY = {0};
        s.setOnTouchListener((v, e) -> {
            if (e.getActionMasked() == MotionEvent.ACTION_DOWN) downY[0] = e.getRawY();
            else if (e.getActionMasked() == MotionEvent.ACTION_MOVE && panel == null && e.getRawY() - downY[0] > dp(28)) open();
            return true;
        });
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(w / 2, dp(16),
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                        | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.TOP | Gravity.END;
        lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
        lp.setTitle("ControlCenterStrip");
        try { wm.addView(s, lp); strip = s; } catch (Exception e) { Log.w(BridgeService.TAG, "control center strip: " + e.getMessage()); }
    }

    private void removeStrip() {
        if (strip == null) return;
        try { wm.removeView(strip); } catch (Exception ignored) { }
        strip = null;
    }

    // ------------------------------------------------------------------ the panel

    private TileView btTile, torchTile;
    private SmallTile rotation, mute, reading, dark, saver, swipe, usb;
    private Slider brightness, volume;
    private SmallButton auto, speaker;

    private void open() {
        // a swipe up anywhere closes it (over the tiles too; a slider keeps its own drags), as does a tap beside them
        Scrim root = new Scrim(this, () -> close(true));
        root.setBackgroundColor(SCRIM);
        root.setForceDarkAllowed(false);
        openedAt = SystemClock.elapsedRealtime();

        // the sheet: a header with MIUI's gear at the right (official MIUI Settings), the tiles under it
        LinearLayout sheet = new LinearLayout(this);
        sheet.setOrientation(LinearLayout.VERTICAL);
        sheet.setClickable(true);
        sheet.setPadding(dp(64), dp(24), dp(64), dp(16)); // the header starts under the status bar
        FrameLayout header = new FrameLayout(this);
        ImageView gear = new ImageView(this);
        gear.setImageDrawable(icon(this, "cc_settings"));
        gear.setColorFilter(LABEL, PorterDuff.Mode.SRC_IN);
        gear.setPadding(dp(8), dp(8), dp(8), dp(8));
        gear.setContentDescription("MIUI Settings");
        gear.setOnTouchListener((v, e) -> {
            if (e.getActionMasked() == MotionEvent.ACTION_DOWN) v.setAlpha(0.5f);
            else if (e.getActionMasked() == MotionEvent.ACTION_UP || e.getActionMasked() == MotionEvent.ACTION_CANCEL) v.setAlpha(1f);
            return false;
        });
        gear.setOnClickListener(v -> openSettings(new Intent(Settings.ACTION_SETTINGS)));
        header.addView(gear, new FrameLayout.LayoutParams(dp(40), dp(40), Gravity.END | Gravity.CENTER_VERTICAL));
        LinearLayout.LayoutParams hl = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(40));
        hl.bottomMargin = dp(6);
        sheet.addView(header, hl);

        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.HORIZONTAL);

        // left: the small tiles, four to a row
        LinearLayout grid = new LinearLayout(this);
        grid.setOrientation(LinearLayout.VERTICAL);
        rotation = new SmallTile(this, "cc_rotation_lock", "Lock orientation", v -> toggleRotation());
        mute = new SmallTile(this, "cc_bell", "Mute", v -> toggleMute());
        reading = new SmallTile(this, "cc_eye", "Reading mode", v -> toggleReading());
        dark = new SmallTile(this, "cc_dark", "Dark mode", v -> toggleDark());
        SmallTile lock = new SmallTile(this, "cc_lock", "Lock", v -> { close(false); lockScreen(); });
        SmallTile shot = new SmallTile(this, "cc_screenshot", "Screenshot", v -> { close(false); main.postDelayed(() -> performGlobalAction(GLOBAL_ACTION_TAKE_SCREENSHOT), 450); });
        saver = new SmallTile(this, "cc_battery", "Battery saver", v -> toggleSaver());
        SmallTile settings = new SmallTile(this, "cc_settings", "Settings", v -> { close(false); startActivity(new Intent(this, SettingsActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); });
        swipe = new SmallTile(this, "cc_swipe", "Auto swipe", v -> toggleAutoSwipe());
        usb = new SmallTile(this, "cc_usb", "USB debugging", v -> toggleUsbDebugging());
        SmallTile[][] rows = {{rotation, mute, reading, dark}, {lock, shot, saver, settings}, {swipe, usb}};
        for (SmallTile[] r : rows) {
            LinearLayout row = new LinearLayout(this);
            for (SmallTile t : r) row.addView(t, new LinearLayout.LayoutParams(dp(82), LinearLayout.LayoutParams.WRAP_CONTENT));
            LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            rl.bottomMargin = dp(10);
            grid.addView(row, rl);
        }
        content.addView(grid, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));

        // right: big tiles, brightness, volume
        LinearLayout right = new LinearLayout(this);
        right.setOrientation(LinearLayout.VERTICAL);
        LinearLayout big = new LinearLayout(this);
        btTile = new TileView(this, "cc_bluetooth", "Bluetooth", v -> toggleBluetooth());
        torchTile = new TileView(this, "cc_flashlight", "Flashlight", v -> toggleTorch());
        big.addView(btTile, new LinearLayout.LayoutParams(0, dp(82), 1));
        View gap = new View(this);
        big.addView(gap, new LinearLayout.LayoutParams(dp(14), 1));
        big.addView(torchTile, new LinearLayout.LayoutParams(0, dp(82), 1));
        right.addView(big);
        auto = new SmallButton(this, null, "A", v -> toggleAutoBrightness());
        brightness = new Slider(this, "cc_sun", p -> setBrightness(p));
        right.addView(sliderRow(auto, brightness));
        speaker = new SmallButton(this, "cc_volume", null, v -> toggleMediaMute());
        volume = new Slider(this, "cc_volume", p -> setVolume(p));
        right.addView(sliderRow(speaker, volume));
        content.addView(right, new LinearLayout.LayoutParams(dp(336), LinearLayout.LayoutParams.WRAP_CONTENT));

        sheet.addView(content);
        root.addView(sheet, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.TOP));

        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT);
        lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
        lp.setTitle("ControlCenter");
        try { wm.addView(root, lp); panel = root; } catch (Exception e) { Log.w(BridgeService.TAG, "control center: " + e.getMessage()); return; }
        sheet.setTranslationY(-dp(60));
        sheet.setAlpha(0f);
        root.setAlpha(0f);
        root.animate().alpha(1f).setDuration(180).start();
        sheet.animate().translationY(0).alpha(1f).setDuration(260).start();
        refresh();
        refresher = this::refreshLoop;
        main.postDelayed(refresher, 1000);
    }

    private LinearLayout sliderRow(SmallButton button, Slider slider) {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.addView(button, new LinearLayout.LayoutParams(dp(58), dp(58)));
        View gap = new View(this);
        row.addView(gap, new LinearLayout.LayoutParams(dp(14), 1));
        row.addView(slider, new LinearLayout.LayoutParams(0, dp(58), 1));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(14);
        row.setLayoutParams(lp);
        return row;
    }

    private void close(boolean animate) {
        FrameLayout p = panel;
        panel = null;
        if (refresher != null) { main.removeCallbacks(refresher); refresher = null; }
        if (p == null) return;
        if (!animate) { try { wm.removeView(p); } catch (Exception ignored) { } return; }
        p.animate().alpha(0f).setDuration(160).withEndAction(() -> { try { wm.removeView(p); } catch (Exception ignored) { } }).start();
    }

    private void refreshLoop() {
        if (panel == null) return;
        // left open and untouched for 30 s: closed, so the panel's pages are never stuck behind it
        if (SystemClock.elapsedRealtime() - ((Scrim) panel).lastTouch > 30_000) { close(true); return; }
        refresh();
        main.postDelayed(refresher, 1000);
    }

    private void refreshSoon() { main.postDelayed(this::refresh, 250); }

    /** Reads every state again: Bluetooth, torch, brightness, volume, ringer, rotation, reading mode, dark mode, saver. */
    private void refresh() {
        if (panel == null) return;
        BluetoothAdapter bt = BluetoothAdapter.getDefaultAdapter();
        boolean btOn = bt != null && bt.isEnabled();
        btTile.set(btOn, System.currentTimeMillis() < confirmBtOffUntil ? "Tap again: off" : btOn ? (BridgeService.status.startsWith("Connected") ? "PC connected" : "On") : "Off");
        torchTile.set(torchOn, torchOn ? "On" : "Off");
        if (!brightness.dragging) brightness.setValue((Settings.System.getInt(getContentResolver(), Settings.System.SCREEN_BRIGHTNESS, 512) - 15) / 2032.0);
        auto.setOn(Settings.System.getInt(getContentResolver(), Settings.System.SCREEN_BRIGHTNESS_MODE, 0) == 1);
        AudioManager am = (AudioManager) getSystemService(AUDIO_SERVICE);
        int max = Math.max(1, am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)), vol = am.getStreamVolume(AudioManager.STREAM_MUSIC);
        if (!volume.dragging) volume.setValue(vol / (double) max);
        speaker.setOn(vol > 0);
        speaker.setIcon(vol > 0 ? "cc_volume" : "cc_volume_off");
        volume.setIcon(vol > 0 ? "cc_volume" : "cc_volume_off");
        mute.setOn(am.getRingerMode() != AudioManager.RINGER_MODE_NORMAL);
        rotation.setOn(Settings.System.getInt(getContentResolver(), Settings.System.ACCELEROMETER_ROTATION, 0) == 0);
        reading.setOn(Settings.System.getInt(getContentResolver(), "screen_paper_mode_enabled", 0) == 1);
        dark.setOn(((UiModeManager) getSystemService(UI_MODE_SERVICE)).getNightMode() == UiModeManager.MODE_NIGHT_YES);
        saver.setOn(((PowerManager) getSystemService(POWER_SERVICE)).isPowerSaveMode());
        swipe.setOn(autoSwipe == 1);
        usb.setOn(Settings.Global.getInt(getContentResolver(), Settings.Global.ADB_ENABLED, 0) == 1);
    }

    // ------------------------------------------------------------------ actions

    private void toggleBluetooth() {
        BluetoothAdapter bt = BluetoothAdapter.getDefaultAdapter();
        if (bt == null) return;
        if (!bt.isEnabled()) { bt.enable(); refreshSoon(); return; }
        // turning it off ends the PC link: a second tap within 3 s confirms
        if (System.currentTimeMillis() < confirmBtOffUntil) { confirmBtOffUntil = 0; bt.disable(); }
        else confirmBtOffUntil = System.currentTimeMillis() + 3000;
        refresh();
    }

    private void toggleTorch() {
        if (torchId == null) return;
        try { ((CameraManager) getSystemService(CAMERA_SERVICE)).setTorchMode(torchId, !torchOn); } catch (Exception e) { Log.w(BridgeService.TAG, "torch: " + e.getMessage()); }
    }

    private void setBrightness(double p) {
        systemSetting(Settings.System.SCREEN_BRIGHTNESS_MODE, "0");
        systemSetting(Settings.System.SCREEN_BRIGHTNESS, String.valueOf(15 + (int) Math.round(p * 2032)));
        auto.setOn(false);
    }

    private void toggleAutoBrightness() {
        boolean on = Settings.System.getInt(getContentResolver(), Settings.System.SCREEN_BRIGHTNESS_MODE, 0) == 1;
        systemSetting(Settings.System.SCREEN_BRIGHTNESS_MODE, on ? "0" : "1");
        refreshSoon();
    }

    private void setVolume(double p) {
        AudioManager am = (AudioManager) getSystemService(AUDIO_SERVICE);
        int max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
        try { am.setStreamVolume(AudioManager.STREAM_MUSIC, (int) Math.round(p * max), 0); } catch (Exception ignored) { }
        refreshSoon();
    }

    private void toggleMediaMute() {
        AudioManager am = (AudioManager) getSystemService(AUDIO_SERVICE);
        try { am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_TOGGLE_MUTE, 0); } catch (Exception ignored) { }
        refreshSoon();
    }

    private void toggleMute() {
        AudioManager am = (AudioManager) getSystemService(AUDIO_SERVICE);
        try { am.setRingerMode(am.getRingerMode() == AudioManager.RINGER_MODE_NORMAL ? AudioManager.RINGER_MODE_SILENT : AudioManager.RINGER_MODE_NORMAL); }
        catch (Exception e) { openSettings(new Intent("android.settings.ZEN_MODE_SETTINGS")); }
        refreshSoon();
    }

    private void toggleRotation() {
        boolean auto = Settings.System.getInt(getContentResolver(), Settings.System.ACCELEROMETER_ROTATION, 0) == 1;
        if (!putSystem(Settings.System.ACCELEROMETER_ROTATION, auto ? "0" : "1")) openSettings(new Intent(Settings.ACTION_DISPLAY_SETTINGS));
        refreshSoon();
    }

    private void toggleReading() {
        boolean on = Settings.System.getInt(getContentResolver(), "screen_paper_mode_enabled", 0) == 1;
        try {
            startActivity(new Intent(on ? "miui.intent.action.PAPER_MODE_OFF" : "miui.intent.action.PAPER_MODE_ON")
                    .setPackage("com.android.settings").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (Exception e) { if (!putSystem("screen_paper_mode_enabled", on ? "0" : "1")) openSettings(new Intent(Settings.ACTION_DISPLAY_SETTINGS)); }
        refreshSoon();
    }

    private void toggleDark() {
        UiModeManager ui = (UiModeManager) getSystemService(UI_MODE_SERVICE);
        try { ui.setNightMode(ui.getNightMode() == UiModeManager.MODE_NIGHT_YES ? UiModeManager.MODE_NIGHT_NO : UiModeManager.MODE_NIGHT_YES); }
        catch (Exception e) {
            close(false);
            openSettings(new Intent(Intent.ACTION_MAIN).setClassName("com.android.settings", "com.android.settings.SubSettings")
                    .putExtra(":settings:show_fragment", "com.android.settings.display.DarkUISettings"));
        }
        refreshSoon();
    }

    private void toggleSaver() {
        boolean on = ((PowerManager) getSystemService(POWER_SERVICE)).isPowerSaveMode();
        try { Settings.Global.putInt(getContentResolver(), "low_power", on ? 0 : 1); } catch (Exception ignored) { }
        main.postDelayed(() -> {
            if (((PowerManager) getSystemService(POWER_SERVICE)).isPowerSaveMode() == on) { close(false); openSettings(new Intent(Intent.ACTION_POWER_USAGE_SUMMARY)); }
            else refresh();
        }, 600);
    }

    /** PhoneBox's page rotation through all its pages: the PC bridge changes the agent's setting and reports back. */
    private void toggleAutoSwipe() {
        boolean on = autoSwipe != 1;
        String json = "{\"rotate\":" + on + "}";
        if (!BridgeService.sendToPc(BridgeService.PANEL, json.getBytes(java.nio.charset.StandardCharsets.UTF_8))) {
            Toast.makeText(this, "PC not connected", Toast.LENGTH_SHORT).show();
            return;
        }
        autoSwipe = on ? 1 : 0; // shown at once; the PC's report follows
        refresh();
    }

    /** USB debugging on or off (device owner); MIUI sometimes turns it off by itself, which this brings back. */
    private void toggleUsbDebugging() {
        boolean on = Settings.Global.getInt(getContentResolver(), Settings.Global.ADB_ENABLED, 0) == 1;
        try { ((DevicePolicyManager) getSystemService(DEVICE_POLICY_SERVICE)).setGlobalSetting(Lockdown.admin(this), Settings.Global.ADB_ENABLED, on ? "0" : "1"); }
        catch (Exception e) { openSettings(new Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)); return; }
        refreshSoon();
    }

    private void lockScreen() {
        try { ((DevicePolicyManager) getSystemService(DEVICE_POLICY_SERVICE)).lockNow(); }
        catch (Exception e) { performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN); }
    }

    private void openSettings(Intent i) {
        close(false);
        try { startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); } catch (Exception ignored) { }
    }

    /** A system setting through the device owner when allowed, else directly (needs "modify system settings"). */
    private void systemSetting(String key, String value) {
        try { ((DevicePolicyManager) getSystemService(DEVICE_POLICY_SERVICE)).setSystemSetting(Lockdown.admin(this), key, value); }
        catch (Exception e) { putSystem(key, value); }
    }

    private boolean putSystem(String key, String value) {
        try { return Settings.System.putString(getContentResolver(), key, value); } catch (Exception e) { return false; }
    }

    private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    static Drawable icon(Context c, String name) {
        int id = c.getResources().getIdentifier(name, "drawable", c.getPackageName());
        return id == 0 ? null : c.getDrawable(id).mutate();
    }

    static int dp(Context c, float v) { return Math.round(v * c.getResources().getDisplayMetrics().density); }

    // ------------------------------------------------------------------ MIUI-style pieces

    /** A round tile with its label under it (qs_control_tile_icon_bg_size 64.7 dp, label 13.1 sp). */
    static final class SmallTile extends LinearLayout {
        private final FrameLayout circle;
        private final ImageView img;
        SmallTile(Context c, String iconName, String label, View.OnClickListener click) {
            super(c);
            setOrientation(VERTICAL);
            setGravity(Gravity.CENTER_HORIZONTAL);
            circle = new FrameLayout(c);
            img = new ImageView(c);
            img.setImageDrawable(icon(c, iconName));
            img.setColorFilter(0xFFFFFFFF, PorterDuff.Mode.SRC_IN);
            circle.addView(img, new FrameLayout.LayoutParams(dp(c, 28), dp(c, 28), Gravity.CENTER));
            addView(circle, new LayoutParams(dp(c, 58), dp(c, 58)));
            TextView t = new TextView(c);
            t.setText(label);
            t.setTextSize(12.5f);
            t.setTextColor(LABEL);
            t.setSingleLine(true);
            t.setEllipsize(android.text.TextUtils.TruncateAt.END);
            t.setGravity(Gravity.CENTER);
            t.setPadding(dp(c, 2), dp(c, 6), dp(c, 2), 0);
            addView(t, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
            setOn(false);
            circle.setOnClickListener(click);
        }
        void setOn(boolean on) {
            GradientDrawable bg = new GradientDrawable();
            bg.setShape(GradientDrawable.OVAL);
            bg.setColor(on ? ON : OFF);
            circle.setBackground(bg);
        }
    }

    /** A round button beside a slider (the "A" for automatic brightness, the speaker for mute). */
    static final class SmallButton extends FrameLayout {
        private final ImageView img;
        private final TextView letter;
        SmallButton(Context c, String iconName, String text, View.OnClickListener click) {
            super(c);
            img = new ImageView(c);
            img.setColorFilter(0xFFFFFFFF, PorterDuff.Mode.SRC_IN);
            if (iconName != null) img.setImageDrawable(icon(c, iconName));
            addView(img, new LayoutParams(dp(c, 26), dp(c, 26), Gravity.CENTER));
            letter = new TextView(c);
            letter.setTextSize(24);
            letter.setTextColor(0xFFFFFFFF);
            letter.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
            if (text != null) letter.setText(text);
            addView(letter, new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER));
            setOnClickListener(click);
            setOn(false);
        }
        void setIcon(String name) { img.setImageDrawable(icon(getContext(), name)); }
        void setOn(boolean on) {
            GradientDrawable bg = new GradientDrawable();
            bg.setShape(GradientDrawable.OVAL);
            bg.setColor(on ? ON : OFF);
            setBackground(bg);
        }
    }

    /** A big tile: icon, title and state, blue when on (qs_control_big_tile_*: 17.45 dp corners, 16.7 / 13.1 sp text). */
    static final class TileView extends LinearLayout {
        private final TextView state;
        TileView(Context c, String iconName, String title, View.OnClickListener click) {
            super(c);
            setOrientation(HORIZONTAL);
            setGravity(Gravity.CENTER_VERTICAL);
            setPadding(dp(c, 16), 0, dp(c, 10), 0);
            ImageView img = new ImageView(c);
            img.setImageDrawable(icon(c, iconName));
            img.setColorFilter(0xFFFFFFFF, PorterDuff.Mode.SRC_IN);
            addView(img, new LayoutParams(dp(c, 26), dp(c, 26)));
            LinearLayout words = new LinearLayout(c);
            words.setOrientation(VERTICAL);
            words.setPadding(dp(c, 12), 0, 0, 0);
            TextView t = new TextView(c);
            t.setText(title);
            t.setTextSize(16.7f);
            t.setTextColor(LABEL);
            t.setSingleLine(true);
            t.setEllipsize(android.text.TextUtils.TruncateAt.END);
            state = new TextView(c);
            state.setTextSize(13f);
            state.setTextColor(SUB);
            state.setSingleLine(true);
            state.setEllipsize(android.text.TextUtils.TruncateAt.END);
            words.addView(t);
            words.addView(state);
            addView(words, new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1));
            setOnClickListener(click);
            set(false, "Off");
        }
        void set(boolean on, String text) {
            state.setText(text);
            GradientDrawable bg = new GradientDrawable();
            bg.setCornerRadius(dp(getContext(), 17.45f));
            bg.setColor(on ? ON : OFF);
            setBackground(bg);
        }
    }

    /** MIUI's slider: a rounded bar filled from the left, its icon dark where the fill covers it. */
    static final class Slider extends View {
        private final DoubleConsumer change;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private Drawable icon;
        private double value;
        boolean dragging;
        Slider(Context c, String iconName, DoubleConsumer change) {
            super(c);
            this.change = change;
            icon = icon(c, iconName);
        }
        void setIcon(String name) { icon = icon(getContext(), name); invalidate(); }
        void setValue(double v) { value = Math.max(0, Math.min(1, v)); invalidate(); }
        @Override public boolean onTouchEvent(MotionEvent e) {
            int a = e.getActionMasked();
            if (a == MotionEvent.ACTION_DOWN) { dragging = true; getParent().requestDisallowInterceptTouchEvent(true); }
            if (a == MotionEvent.ACTION_DOWN || a == MotionEvent.ACTION_MOVE) { setValue(e.getX() / getWidth()); change.accept(value); }
            if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) { dragging = false; change.accept(value); }
            return true;
        }
        @Override protected void onDraw(Canvas canvas) {
            float w = getWidth(), h = getHeight(), r = dp(getContext(), 17.45f);
            paint.setColor(SLIDER_BG);
            canvas.drawRoundRect(new RectF(0, 0, w, h), r, r, paint);
            float fill = (float) (w * value);
            if (fill > 0) {
                canvas.save();
                canvas.clipRect(0, 0, fill, h);
                paint.setColor(SLIDER_FILL);
                canvas.drawRoundRect(new RectF(0, 0, w, h), r, r, paint);
                canvas.restore();
            }
            if (icon != null) {
                int s = dp(getContext(), 24), left = dp(getContext(), 18), top = (int) (h - s) / 2;
                icon.setBounds(left, top, left + s, top + s);
                icon.setColorFilter(fill > left + s / 2f ? SLIDER_ICON_LOW : Color.WHITE, PorterDuff.Mode.SRC_IN);
                icon.draw(canvas);
            }
        }
    }
}
