package panel.btbridge;

import android.app.admin.DevicePolicyManager;
import android.content.Context;
import android.content.pm.PackageManager;
import android.net.ProxyInfo;
import android.provider.Settings;
import android.util.Log;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

/**
 * The weather route, for a panel phone without internet (no SIM, no Wi-Fi): PhoneBox fetches its weather (Open-Meteo)
 * on the phone itself, so it said "Weather unavailable"; its fallback through the agent is allowed over USB only. This
 * is a small HTTPS proxy on 127.0.0.1:8899, set as the phone's system proxy. It takes only "CONNECT <host>:443" for the
 * hosts below and carries each one over the Bluetooth link (OPEN_WEB frame) to the PC bridge, which connects to that
 * host (and checks the same list). TLS stays end to end between PhoneBox and the host; anything else is refused here,
 * so while the route is on, other apps on the phone get no web access through Wi-Fi or mobile data either.
 * Two ways to set the proxy: as device owner (localhost excluded), or with WRITE_SECURE_SETTINGS (granted over adb) as
 * the global http_proxy setting, which has no exclusions: there PhoneBox's own link to 127.0.0.1:8766 arrives here as a
 * CONNECT too and is carried as usual (isAgent). On by default only in device-owner mode; a switch in Panel settings.
 */
final class WebTunnel {
    static final int PORT = 8899;
    /** The weather's hosts: forecast and air quality. The PC bridge has the same list. */
    static final Set<String> HOSTS = new HashSet<>(Arrays.asList("api.open-meteo.com", "air-quality-api.open-meteo.com"));

    static final String PREF = "weather_route";
    /** This proxy as the global http_proxy value, and the value that means "no proxy". */
    private static final String SETTING = "127.0.0.1:" + PORT, NO_PROXY = ":0";

    private WebTunnel() { }

    static boolean wanted(Context c) { return prefs(c).getBoolean(PREF, Lockdown.isOwner(c)); }

    static void setWanted(Context c, boolean on) {
        prefs(c).edit().putBoolean(PREF, on).apply();
        applyProxy(c);
    }

    /** Whether this app may set the proxy: device owner, or WRITE_SECURE_SETTINGS granted. */
    static boolean possible(Context c) {
        return Lockdown.isOwner(c) || c.checkSelfPermission(android.Manifest.permission.WRITE_SECURE_SETTINGS) == PackageManager.PERMISSION_GRANTED;
    }

    /** Whether 127.0.0.1:8899 is the phone's proxy now. */
    static boolean active(Context c) {
        try {
            if (SETTING.equals(Settings.Global.getString(c.getContentResolver(), Settings.Global.HTTP_PROXY))) return true;
            ProxyInfo p = ((android.net.ConnectivityManager) c.getSystemService(Context.CONNECTIVITY_SERVICE)).getDefaultProxy();
            return p != null && "127.0.0.1".equals(p.getHost()) && p.getPort() == PORT;
        } catch (Exception e) { return false; }
    }

    /**
     * Sets or clears the proxy to match the switch (at every start and when it is switched). Clears only a proxy that is
     * this one, so a proxy someone else set stays.
     */
    static void applyProxy(Context c) {
        boolean on = wanted(c), owner = Lockdown.isOwner(c);
        // the global http_proxy first: a change to it also resets the device owner's proxy, so that one comes after
        try {
            if (c.checkSelfPermission(android.Manifest.permission.WRITE_SECURE_SETTINGS) == PackageManager.PERMISSION_GRANTED) {
                String now = Settings.Global.getString(c.getContentResolver(), Settings.Global.HTTP_PROXY);
                if (on && !owner && !SETTING.equals(now)) Settings.Global.putString(c.getContentResolver(), Settings.Global.HTTP_PROXY, SETTING);
                else if ((!on || owner) && SETTING.equals(now)) Settings.Global.putString(c.getContentResolver(), Settings.Global.HTTP_PROXY, NO_PROXY);
            }
        } catch (Exception e) { Log.w(BridgeService.TAG, "web proxy (setting): " + e.getMessage()); }
        try {
            if (owner) {
                DevicePolicyManager dpm = (DevicePolicyManager) c.getSystemService(Context.DEVICE_POLICY_SERVICE);
                dpm.setRecommendedGlobalProxy(Lockdown.admin(c),
                        on ? ProxyInfo.buildDirectProxy("127.0.0.1", PORT, Arrays.asList("localhost", "127.0.0.1")) : null);
            }
        } catch (Exception e) { Log.w(BridgeService.TAG, "web proxy (device owner): " + e.getMessage()); }
    }

    /** "127.0.0.1:8766" or "localhost:8766": PhoneBox's link to the agent through this phone's bridge port. */
    static boolean isAgent(String target) {
        return target.equals("127.0.0.1:" + BridgeService.LOCAL_PORT) || target.equals("localhost:" + BridgeService.LOCAL_PORT);
    }

    private static android.content.SharedPreferences prefs(Context c) { return c.getSharedPreferences(BridgeService.PREFS, Context.MODE_PRIVATE); }

    /**
     * Reads the proxy request from a client of 127.0.0.1:8899: "host:443" for an allowed CONNECT (or the agent's port,
     * see isAgent), else null (the client has been answered and should be closed).
     */
    static String readTarget(Socket client) throws IOException {
        client.setSoTimeout(10_000);
        InputStream in = client.getInputStream();
        byte[] head = new byte[4096];
        int n = 0;
        // byte by byte up to the blank line: nothing after it may be read here (the TLS hello follows the 200)
        while (n < head.length) {
            int b = in.read();
            if (b < 0) return null;
            head[n++] = (byte) b;
            if (n >= 4 && head[n - 4] == '\r' && head[n - 3] == '\n' && head[n - 2] == '\r' && head[n - 1] == '\n') break;
        }
        client.setSoTimeout(0);
        String line = new String(head, 0, n, StandardCharsets.US_ASCII).split("\r\n", 2)[0];
        String[] parts = line.split(" ");
        String target = parts.length >= 2 && "CONNECT".equals(parts[0]) ? parts[1].toLowerCase(Locale.ROOT) : "";
        int colon = target.lastIndexOf(':');
        if (colon > 0 && HOSTS.contains(target.substring(0, colon)) && target.endsWith(":443")) return target;
        if (isAgent(target)) return target;
        reply(client, "403 Forbidden");
        return null;
    }

    static void reply(Socket client, String status) throws IOException {
        OutputStream out = client.getOutputStream();
        out.write(("HTTP/1.1 " + status + "\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
        out.flush();
    }
}
