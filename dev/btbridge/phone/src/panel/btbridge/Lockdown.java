package panel.btbridge;

import android.app.ActivityManager;
import android.app.ActivityOptions;
import android.app.admin.DevicePolicyManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.os.UserManager;
import android.provider.Settings;
import android.util.Log;

/**
 * Kiosk lockdown, active only while this app is the device owner: PhoneBox (plus this app) is the only thing that
 * can run, locked in lock task mode, as the permanent home app, with no status bar and no keyguard.
 * Undo from a PC: adb shell am start -n panel.btbridge/.MainActivity --es lockdown off
 * (add --ez remove_owner true to also give up device ownership), or, as this app is testOnly:
 * adb shell dpm remove-active-admin panel.btbridge/.AdminReceiver
 */
final class Lockdown {
    static final String PHONEBOX = "net.oxog.phonebox.deskpanel";
    static final ComponentName PHONEBOX_MAIN = new ComponentName(PHONEBOX, PHONEBOX + ".MainActivity");
    static final ComponentName PHONEBOX_HOME = new ComponentName(PHONEBOX, PHONEBOX + ".HomeAlias");
    static final String PREF_LOCKDOWN = "lockdown";
    static final String PREF_LAST_SYNC = "last_time_sync";
    private static final String PREF_MAINT_UNTIL = "maintenance_until";
    /** Besides PhoneBox and this app, always allowed inside the lockdown: permission dialogs. */
    private static final String[] ALWAYS_ALLOWED = {"com.google.android.permissioncontroller"};
    /**
     * Allowed only during a maintenance window (Panel settings > Advanced or Pair new device, or "maintenance on" from a
     * PC): full Android Settings and the MIUI parts it hands over to. Security also shows the "Install via USB" prompt,
     * so adb app updates while locked need a maintenance window.
     */
    private static final String[] MAINTENANCE_ALLOWED = {"com.android.settings", "com.miui.securitycenter", "com.xiaomi.misettings"};
    private static final String[] RESTRICTIONS = {
            UserManager.DISALLOW_SAFE_BOOT, UserManager.DISALLOW_ADD_USER,
            // phone, SIM & SMS
            UserManager.DISALLOW_CONFIG_MOBILE_NETWORKS, UserManager.DISALLOW_OUTGOING_CALLS, UserManager.DISALLOW_SMS,
            UserManager.DISALLOW_DATA_ROAMING, UserManager.DISALLOW_CONFIG_CELL_BROADCASTS,
            // accounts: no sign-in anywhere
            UserManager.DISALLOW_MODIFY_ACCOUNTS,
            // location
            UserManager.DISALLOW_CONFIG_LOCATION, UserManager.DISALLOW_SHARE_LOCATION,
            // hotspot, tethering & VPN
            UserManager.DISALLOW_CONFIG_TETHERING, UserManager.DISALLOW_CONFIG_VPN,
            // wallpaper
            UserManager.DISALLOW_SET_WALLPAPER,
            // installs from unknown sources (adb installs are not affected)
            UserManager.DISALLOW_INSTALL_UNKNOWN_SOURCES, UserManager.DISALLOW_INSTALL_UNKNOWN_SOURCES_GLOBALLY};
    private static final String POLICY_CONTROL = "policy_control";
    private static final String NAV_HIDDEN = "immersive.navigation=*:immersive.preconfirms=*";
    private static final String NAV_SHOWN = "immersive.preconfirms=*";
    /** Account types that can't be added or removed, on top of DISALLOW_MODIFY_ACCOUNTS. */
    private static final String[] ACCOUNT_TYPES = {"com.google", "com.xiaomi"};

    private Lockdown() { }

    static ComponentName admin(Context c) { return new ComponentName(c, AdminReceiver.class); }

    static boolean isOwner(Context c) {
        DevicePolicyManager dpm = (DevicePolicyManager) c.getSystemService(Context.DEVICE_POLICY_SERVICE);
        return dpm.isDeviceOwnerApp(c.getPackageName());
    }

    /** Lockdown is wanted unless it was switched off with the "lockdown off" command. */
    static boolean wanted(Context c) {
        return prefs(c).getBoolean(PREF_LOCKDOWN, true);
    }

    static void setWanted(Context c, boolean on) { prefs(c).edit().putBoolean(PREF_LOCKDOWN, on).apply(); }

    private static SharedPreferences prefs(Context c) { return c.getSharedPreferences(BridgeService.PREFS, Context.MODE_PRIVATE); }

    /** Applies every policy; safe to call again. Returns a short summary for the status line. */
    static String apply(Context c) {
        if (!isOwner(c)) return "not device owner";
        DevicePolicyManager dpm = (DevicePolicyManager) c.getSystemService(Context.DEVICE_POLICY_SERVICE);
        ComponentName a = admin(c);
        StringBuilder problems = new StringBuilder();
        try { dpm.setLockTaskPackages(a, allowlist(c)); } catch (Exception e) { problems.append(" lockTaskPackages:").append(e.getMessage()); }
        try { dpm.setLockTaskFeatures(a, DevicePolicyManager.LOCK_TASK_FEATURE_GLOBAL_ACTIONS); } catch (Exception e) { problems.append(" lockTaskFeatures:").append(e.getMessage()); }
        try {
            IntentFilter home = new IntentFilter(Intent.ACTION_MAIN);
            home.addCategory(Intent.CATEGORY_HOME);
            home.addCategory(Intent.CATEGORY_DEFAULT);
            dpm.addPersistentPreferredActivity(a, home, PHONEBOX_HOME);
        } catch (Exception e) { problems.append(" home:").append(e.getMessage()); }
        try { dpm.setKeyguardDisabled(a, true); } catch (Exception e) { problems.append(" keyguard:").append(e.getMessage()); }
        try { dpm.setStatusBarDisabled(a, true); } catch (Exception e) { problems.append(" statusBar:").append(e.getMessage()); }
        for (String r : RESTRICTIONS) {
            try { dpm.addUserRestriction(a, r); } catch (Exception e) { problems.append(" ").append(r).append(":").append(e.getMessage()); }
        }
        for (String t : ACCOUNT_TYPES) {
            try { dpm.setAccountManagementDisabled(a, t, true); } catch (Exception e) { problems.append(" account ").append(t).append(":").append(e.getMessage()); }
        }
        try { dpm.setGlobalSetting(a, Settings.Global.STAY_ON_WHILE_PLUGGED_IN, "7"); } catch (Exception e) { problems.append(" stayOn:").append(e.getMessage()); }
        // hidden navigation bar in every app (a swipe from the bottom edge shows it for a moment)
        try { Settings.Global.putString(c.getContentResolver(), POLICY_CONTROL, NAV_HIDDEN); }
        catch (Exception e) { problems.append(" navBar(needs WRITE_SECURE_SETTINGS):").append(e.getMessage()); }
        String result = problems.length() == 0 ? "lockdown applied" : "lockdown applied with problems:" + problems;
        Log.i(BridgeService.TAG, result);
        return result;
    }

    /** Removes every policy this app set (lock task ends because PhoneBox leaves the allowlist). */
    static String release(Context c, boolean removeOwner) {
        if (!isOwner(c)) return "not device owner";
        DevicePolicyManager dpm = (DevicePolicyManager) c.getSystemService(Context.DEVICE_POLICY_SERVICE);
        ComponentName a = admin(c);
        try { dpm.setLockTaskPackages(a, new String[0]); } catch (Exception ignored) { }
        try { dpm.clearPackagePersistentPreferredActivities(a, PHONEBOX); } catch (Exception ignored) { }
        try { dpm.setKeyguardDisabled(a, false); } catch (Exception ignored) { }
        try { dpm.setStatusBarDisabled(a, false); } catch (Exception ignored) { }
        for (String r : RESTRICTIONS) { try { dpm.clearUserRestriction(a, r); } catch (Exception ignored) { } }
        for (String t : ACCOUNT_TYPES) { try { dpm.setAccountManagementDisabled(a, t, false); } catch (Exception ignored) { } }
        try { Settings.Global.putString(c.getContentResolver(), POLICY_CONTROL, NAV_SHOWN); } catch (Exception ignored) { }
        if (removeOwner) {
            try { dpm.clearDeviceOwnerApp(c.getPackageName()); } catch (Exception e) { return "released, but device owner not removed: " + e.getMessage(); }
            return "released and device owner removed";
        }
        return "released (still device owner)";
    }

    // ------------------------------------------------------------------ maintenance window

    private static String[] allowlist(Context c) {
        boolean maint = maintenanceLeftMs(c) > 0;
        String[] extra = maint ? MAINTENANCE_ALLOWED : new String[0];
        String[] all = new String[2 + ALWAYS_ALLOWED.length + extra.length];
        all[0] = PHONEBOX;
        all[1] = c.getPackageName();
        System.arraycopy(ALWAYS_ALLOWED, 0, all, 2, ALWAYS_ALLOWED.length);
        System.arraycopy(extra, 0, all, 2 + ALWAYS_ALLOWED.length, extra.length);
        return all;
    }

    private static void updateAllowlist(Context c) {
        if (!isOwner(c) || !wanted(c)) return;
        DevicePolicyManager dpm = (DevicePolicyManager) c.getSystemService(Context.DEVICE_POLICY_SERVICE);
        try { dpm.setLockTaskPackages(admin(c), allowlist(c)); } catch (Exception e) { Log.w(BridgeService.TAG, "allowlist: " + e.getMessage()); }
    }

    static void startMaintenance(Context c, int minutes) {
        prefs(c).edit().putLong(PREF_MAINT_UNTIL, System.currentTimeMillis() + minutes * 60_000L).apply();
        updateAllowlist(c);
        Log.i(BridgeService.TAG, "maintenance window open for " + minutes + " min");
    }

    /** Ends the window: full Settings and Security leave the allowlist (an open Settings screen closes). */
    static void endMaintenance(Context c) {
        if (prefs(c).getLong(PREF_MAINT_UNTIL, 0) == 0) return;
        prefs(c).edit().remove(PREF_MAINT_UNTIL).apply();
        updateAllowlist(c);
        Log.i(BridgeService.TAG, "maintenance window closed");
    }

    static long maintenanceLeftMs(Context c) {
        long until = prefs(c).getLong(PREF_MAINT_UNTIL, 0);
        return until == 0 ? 0 : Math.max(0, until - System.currentTimeMillis());
    }

    /** Called by the enforcer: closes a window whose time is up. */
    static void checkMaintenance(Context c) {
        long until = prefs(c).getLong(PREF_MAINT_UNTIL, 0);
        if (until != 0 && System.currentTimeMillis() >= until) endMaintenance(c);
    }

    // ------------------------------------------------------------------ time from the PC

    /**
     * Sets the phone's clock from the PC's ([pcMs], UTC) when it is more than 2 s off, and its time zone when the PC's
     * UTC offset ([offsetMin]) differs from the phone's (whole hours only, as an Etc/GMT zone). Device owner only.
     */
    static void syncTime(Context c, long pcMs, int offsetMin) {
        if (!isOwner(c)) return;
        DevicePolicyManager dpm = (DevicePolicyManager) c.getSystemService(Context.DEVICE_POLICY_SERVICE);
        ComponentName a = admin(c);
        try {
            dpm.setGlobalSetting(a, Settings.Global.AUTO_TIME, "0");
            dpm.setGlobalSetting(a, Settings.Global.AUTO_TIME_ZONE, "0");
            String note;
            if (java.util.TimeZone.getDefault().getOffset(pcMs) / 60000 != offsetMin && offsetMin % 60 == 0) {
                int h = offsetMin / 60;
                dpm.setTimeZone(a, h == 0 ? "Etc/GMT" : "Etc/GMT" + (h > 0 ? "-" : "+") + Math.abs(h));
            }
            long diff = System.currentTimeMillis() - pcMs;
            if (Math.abs(diff) > 2000) { dpm.setTime(a, pcMs); note = "corrected by " + diff / 1000 + " s"; }
            else note = "in step";
            String when = android.text.format.DateFormat.format("d MMM HH:mm", pcMs).toString();
            prefs(c).edit().putString(PREF_LAST_SYNC, when + " (" + note + ")").apply();
            Log.i(BridgeService.TAG, "time from PC: " + note);
        } catch (Exception e) { Log.w(BridgeService.TAG, "time sync: " + e.getMessage()); }
    }

    static boolean locked(Context c) {
        ActivityManager am = (ActivityManager) c.getSystemService(Context.ACTIVITY_SERVICE);
        return am.getLockTaskModeState() != ActivityManager.LOCK_TASK_MODE_NONE;
    }

    /**
     * Starts the PhoneBox panel in lock task mode (a device owner may start activities from the background). The
     * lock option only applies to a task the launch creates, so the panel's existing task is cleared first.
     */
    static void launchLockedPanel(Context c) {
        Intent i = new Intent(Intent.ACTION_MAIN).setComponent(PHONEBOX_MAIN)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        ActivityOptions o = ActivityOptions.makeBasic();
        o.setLockTaskEnabled(true);
        try { c.startActivity(i, o.toBundle()); }
        catch (Exception e) { Log.w(BridgeService.TAG, "could not start the panel locked: " + e.getMessage()); }
    }
}
