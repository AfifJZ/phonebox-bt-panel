package panel.btbridge;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Build;
import android.provider.Settings;

/**
 * Hides the navigation bar in every app (a swipe up from the bottom edge shows it for a moment), through the global
 * setting policy_control. Android 10 and older only: Android 11 removed that setting, so there it does nothing (no cost);
 * newer phones hide the bar with their own gesture navigation instead. Needs WRITE_SECURE_SETTINGS, granted once over
 * adb (pm grant panel.btbridge android.permission.WRITE_SECURE_SETTINGS). Re-applied at every start, as some phones
 * reset it at boot. Off by default, except in device-owner mode, where it was always on.
 */
final class NavBar {
    static final String PREF = "nav_hidden";
    private static final String KEY = "policy_control";
    private static final String HIDDEN = "immersive.navigation=*:immersive.preconfirms=*";
    private static final String SHOWN = "immersive.preconfirms=*";

    private NavBar() { }

    static boolean supported() { return Build.VERSION.SDK_INT <= Build.VERSION_CODES.Q; }

    static boolean permitted(Context c) {
        return c.checkSelfPermission(android.Manifest.permission.WRITE_SECURE_SETTINGS) == PackageManager.PERMISSION_GRANTED;
    }

    static boolean wanted(Context c) { return prefs(c).getBoolean(PREF, Lockdown.isOwner(c)); }

    static void setWanted(Context c, boolean on) {
        prefs(c).edit().putBoolean(PREF, on).apply();
        apply(c, on);
    }

    /**
     * At start: hides the bar again when that is wanted (the setting is left alone otherwise, so a phone that never
     * turned this on keeps its own). False when it can't (Android 11+, or the permission is missing).
     */
    static boolean apply(Context c) { return wanted(c) && apply(c, true); }

    private static boolean apply(Context c, boolean hidden) {
        if (!supported() || !permitted(c)) return false;
        try { Settings.Global.putString(c.getContentResolver(), KEY, hidden ? HIDDEN : SHOWN); return true; }
        catch (Exception e) { return false; }
    }

    private static SharedPreferences prefs(Context c) { return c.getSharedPreferences(BridgeService.PREFS, Context.MODE_PRIVATE); }
}
