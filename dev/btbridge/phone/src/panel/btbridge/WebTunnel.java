package panel.btbridge;

import android.app.admin.DevicePolicyManager;
import android.content.Context;
import android.net.ProxyInfo;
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
 * The phone has no internet (no SIM, no Wi-Fi), so PhoneBox's weather (Open-Meteo, fetched by the phone itself) said
 * "Weather unavailable": its fallback through the agent is allowed over USB only. This is a small HTTPS proxy on
 * 127.0.0.1:8899, set as the phone's system proxy (device owner; localhost excluded, so PhoneBox's own link to the
 * bridge stays direct). It takes only "CONNECT <host>:443" for the hosts below and carries each one over the Bluetooth
 * link (OPEN_WEB frame) to the PC bridge, which connects to that host (and checks the same list). TLS stays end to end
 * between PhoneBox and the host; anything else is refused here.
 */
final class WebTunnel {
    static final int PORT = 8899;
    /** The weather's hosts: forecast and air quality. The PC bridge has the same list. */
    static final Set<String> HOSTS = new HashSet<>(Arrays.asList("api.open-meteo.com", "air-quality-api.open-meteo.com"));

    private WebTunnel() { }

    /** Makes 127.0.0.1:8899 the phone's proxy for every app, localhost excepted (device owner only). */
    static void applyProxy(Context c) {
        try {
            if (!Lockdown.isOwner(c)) return;
            DevicePolicyManager dpm = (DevicePolicyManager) c.getSystemService(Context.DEVICE_POLICY_SERVICE);
            dpm.setRecommendedGlobalProxy(Lockdown.admin(c),
                    ProxyInfo.buildDirectProxy("127.0.0.1", PORT, Arrays.asList("localhost", "127.0.0.1")));
        } catch (Exception e) { Log.w(BridgeService.TAG, "web proxy: " + e.getMessage()); }
    }

    /**
     * Reads the proxy request from a client of 127.0.0.1:8899: "host:443" for an allowed CONNECT, else null (the client
     * has been answered and should be closed).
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
        reply(client, "403 Forbidden");
        return null;
    }

    static void reply(Socket client, String status) throws IOException {
        OutputStream out = client.getOutputStream();
        out.write(("HTTP/1.1 " + status + "\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
        out.flush();
    }
}
