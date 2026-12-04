package panel.btbridge;

import android.content.Context;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.hardware.display.DisplayManager;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.util.Log;
import android.view.Display;
import android.view.DisplayCutout;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;

/**
 * A solid black band over the display cutout strip (the camera dot's side), from the screen edge to the camera's edge,
 * drawn on top of every app. It reads as bezel and mirrors the phone's chin on the other side. It follows the camera
 * when the screen rotates, and lets every touch through. Needs the overlay permission, granted once over adb:
 * adb shell appops set panel.btbridge SYSTEM_ALERT_WINDOW allow
 */
final class CameraBand implements DisplayManager.DisplayListener {
    static final String PREF = "camera_band";
    private final Context ctx;
    private final WindowManager wm;
    private final DisplayManager dm;
    private final Handler main = new Handler(Looper.getMainLooper());
    private View band;
    private String placed = "";
    static volatile String status = "";

    CameraBand(Context ctx) {
        this.ctx = ctx.getApplicationContext();
        this.wm = (WindowManager) this.ctx.getSystemService(Context.WINDOW_SERVICE);
        this.dm = (DisplayManager) this.ctx.getSystemService(Context.DISPLAY_SERVICE);
    }

    static boolean wanted(Context c) {
        return c.getSharedPreferences(BridgeService.PREFS, Context.MODE_PRIVATE).getBoolean(PREF, true);
    }

    static void setWanted(Context c, boolean on) {
        c.getSharedPreferences(BridgeService.PREFS, Context.MODE_PRIVATE).edit().putBoolean(PREF, on).apply();
    }

    void start() {
        dm.registerDisplayListener(this, main);
        main.post(this::update);
    }

    /** Re-checks from any thread (permission granted, switch flipped, rotation). */
    void refresh() { main.post(this::update); }

    void stop() {
        dm.unregisterDisplayListener(this);
        main.post(this::remove);
    }

    /** Places, moves or removes the band to match the current rotation, cutout and switch. */
    void update() {
        if (!wanted(ctx)) { remove(); status = "off"; return; }
        if (!Settings.canDrawOverlays(ctx)) { remove(); status = "needs the overlay permission"; return; }
        Display d = dm.getDisplay(Display.DEFAULT_DISPLAY);
        DisplayCutout cut = d == null ? null : d.getCutout();
        if (cut == null) { remove(); status = "no camera cutout in this rotation"; return; }
        int gravity, w, h;
        if (cut.getSafeInsetLeft() > 0) { gravity = Gravity.LEFT | Gravity.TOP; w = cut.getSafeInsetLeft(); h = WindowManager.LayoutParams.MATCH_PARENT; }
        else if (cut.getSafeInsetRight() > 0) { gravity = Gravity.RIGHT | Gravity.TOP; w = cut.getSafeInsetRight(); h = WindowManager.LayoutParams.MATCH_PARENT; }
        else if (cut.getSafeInsetTop() > 0) { gravity = Gravity.LEFT | Gravity.TOP; w = WindowManager.LayoutParams.MATCH_PARENT; h = cut.getSafeInsetTop(); }
        else if (cut.getSafeInsetBottom() > 0) { gravity = Gravity.LEFT | Gravity.BOTTOM; w = WindowManager.LayoutParams.MATCH_PARENT; h = cut.getSafeInsetBottom(); }
        else { remove(); status = "no camera cutout in this rotation"; return; }
        String key = gravity + ":" + w + "x" + h;
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(w, h,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.OPAQUE);
        lp.gravity = gravity;
        lp.x = 0;
        lp.y = 0;
        lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
        lp.setTitle("CameraBand");
        try {
            if (band == null) {
                band = new View(ctx);
                band.setBackgroundColor(Color.BLACK);
                wm.addView(band, lp);
            } else if (!key.equals(placed)) {
                wm.updateViewLayout(band, lp);
            }
            placed = key;
            status = "on (" + (w > 0 ? w + " px" : h + " px") + ")";
        } catch (Exception e) {
            band = null;
            placed = "";
            status = "could not draw: " + e.getMessage();
            Log.w(BridgeService.TAG, "camera band: " + e.getMessage());
        }
    }

    private void remove() {
        if (band != null) {
            try { wm.removeView(band); } catch (Exception ignored) { }
            band = null;
            placed = "";
        }
    }

    @Override public void onDisplayAdded(int id) { }
    @Override public void onDisplayRemoved(int id) { }
    @Override public void onDisplayChanged(int id) { if (id == Display.DEFAULT_DISPLAY) update(); }
}
