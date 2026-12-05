package panel.btbridge;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothSocket;
import android.content.Context;
import android.provider.Settings;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.IBinder;
import android.util.Log;

import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Listens on 127.0.0.1:8766 and carries every accepted TCP connection over one RFCOMM link to the PC bridge
 * (see PROTOCOL.md). Runs as a foreground service, started at boot, and keeps reconnecting the link.
 */
public class BridgeService extends Service {
    static final String TAG = "BtBridge";
    static final UUID SERVICE_UUID = UUID.fromString("7d1f3b2a-5c6e-4f80-9a1b-2c3d4e5f6a70");
    static final String PREFS = "bridge";
    static final String PREF_PC = "pc";
    /** The PC's Bluetooth address; can be changed with: am start -n panel.btbridge/.MainActivity --es pc AA:BB:.. */
    static final String DEFAULT_PC = "F4:4E:B4:B4:24:58";
    static final int LOCAL_PORT = 8766;

    static final int HELLO = 1, OPEN = 2, DATA = 3, CLOSE = 4, PING = 5, PONG = 6, TIME = 7, IDLE = 8, NOTE = 9, APPROVALS = 10, DECIDE = 11, PANEL = 12, OPEN_APP = 13, CARD_SOON = 14, OPEN_WEB = 15;
    static final byte[] HELLO_PAYLOAD = {'P', 'B', 'B', 'T', '1'};
    static final int MAX_PAYLOAD = 8192;
    static final long PING_EVERY_MS = 4000, DEAD_AFTER_MS = 12000;

    /** What the activity shows. */
    static volatile String status = "starting";
    static volatile int openStreams = 0;

    private volatile boolean running;
    private ServerSocket server, webServer;
    private volatile Link link;
    /** The link of the running service, for senders outside it (the approval card). */
    private static volatile Link current;
    private final Object linkChanged = new Object();

    @Override public IBinder onBind(Intent intent) { return null; }

    @Override public void onCreate() {
        super.onCreate();
        startForeground(1, notification("Starting"));
        running = true;
        new Thread(() -> linkLoop(), "bt-link").start();
        new Thread(() -> acceptLoop(false), "tcp-accept").start();
        new Thread(() -> acceptLoop(true), "web-accept").start(); // the weather's way out (WebTunnel)
        new Thread(() -> lockdownLoop(), "lockdown").start();
        cameraBand = new CameraBand(this);
        cameraBand.start();
        IdleClock.start(this);
        IdleClock.onLinkDown(this); // no link yet: the clock shows if none comes within 20 s
        enableControlCenter(this);
        WebTunnel.applyProxy(this);
    }

    /** The black band over the camera strip (see CameraBand); re-checked by the lockdown loop every 5 s. */
    static volatile CameraBand cameraBand;

    /**
     * While this app is the device owner and lockdown is wanted: applies the policies once (from boot, before the PC
     * link is up); every 5 s the camera band follows the screen.
     */
    private void lockdownLoop() {
        boolean applied = false;
        while (running) {
            if (Lockdown.isOwner(this) && Lockdown.wanted(this)) {
                if (!applied) { lockdownStatus = Lockdown.apply(this); applied = true; }
            } else {
                applied = false;
                lockdownStatus = Lockdown.isOwner(this) ? "lockdown off" : "not device owner";
            }
            CameraBand band = cameraBand;
            if (band != null) band.refresh();
            sleep(5000);
        }
    }

    static volatile String lockdownStatus = "";

    @Override public int onStartCommand(Intent intent, int flags, int startId) { return START_STICKY; }

    @Override public void onDestroy() {
        running = false;
        try { if (server != null) server.close(); } catch (IOException ignored) { }
        try { if (webServer != null) webServer.close(); } catch (IOException ignored) { }
        Link l = link;
        if (l != null) l.close("service stopped");
        if (cameraBand != null) cameraBand.stop();
        super.onDestroy();
    }

    // ------------------------------------------------------------------ notification / status

    private Notification notification(String text) {
        NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        // the minimum: no status bar icon, folded at the bottom of MIUI's pull-down (1.16 replaced the LOW "bridge" channel)
        nm.deleteNotificationChannel("bridge");
        nm.createNotificationChannel(new NotificationChannel("link", "PC link", NotificationManager.IMPORTANCE_MIN));
        PendingIntent open = PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class), 0);
        return new Notification.Builder(this, "link")
                .setSmallIcon(android.R.drawable.stat_sys_data_bluetooth)
                .setContentTitle("PC link")
                .setContentText(text)
                .setContentIntent(open)
                .setOngoing(true)
                .build();
    }

    private void setStatus(String text) {
        status = text;
        Log.i(TAG, text);
        NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        nm.notify(1, notification(text));
    }

    // ------------------------------------------------------------------ RFCOMM link

    static String pcAddress(Context c) {
        SharedPreferences p = c.getSharedPreferences(PREFS, MODE_PRIVATE);
        return p.getString(PREF_PC, DEFAULT_PC);
    }

    private void linkLoop() {
        long backoff = 2000;
        while (running) {
            BluetoothAdapter adapter = BluetoothAdapter.getDefaultAdapter();
            if (adapter == null || !adapter.isEnabled()) {
                setStatus("Bluetooth is off");
                sleep(3000);
                continue;
            }
            String pc = pcAddress(this);
            BluetoothSocket socket = null;
            try {
                BluetoothDevice device = adapter.getRemoteDevice(pc);
                setStatus("Connecting to " + pc);
                adapter.cancelDiscovery();
                socket = device.createRfcommSocketToServiceRecord(SERVICE_UUID);
                socket.connect();
                Link l = new Link(this, socket);
                l.start();
                synchronized (linkChanged) { link = l; current = l; linkChanged.notifyAll(); }
                IdleClock.onLinkUp(this);
                setStatus("Connected to " + pc);
                backoff = 2000;
                l.awaitClosed();
                synchronized (linkChanged) { if (link == l) link = null; if (current == l) current = null; }
                IdleClock.onLinkDown(this);
                ApprovalCard.onLinkDown();
                setStatus("Link lost: " + l.closeReason);
            } catch (Exception e) {
                if (socket != null) try { socket.close(); } catch (IOException ignored) { }
                setStatus("PC not reachable (" + e.getMessage() + "), retry in " + backoff / 1000 + " s");
                sleep(backoff);
                backoff = Math.min(backoff * 2, 15000);
            }
        }
    }

    /**
     * Turns on the panel's Control center (an accessibility service; this app may write the enabled list with
     * WRITE_SECURE_SETTINGS).
     */
    private static void enableControlCenter(Context c) {
        try {
            String list = Settings.Secure.getString(c.getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
            StringBuilder keep = new StringBuilder();
            boolean has = false;
            if (list != null) for (String s : list.split(":")) {
                if (s.isEmpty()) continue;
                if (s.equals(ControlCenter.COMPONENT)) has = true;
                keep.append(keep.length() > 0 ? ":" : "").append(s);
            }
            if (!has) keep.append(keep.length() > 0 ? ":" : "").append(ControlCenter.COMPONENT);
            if (!keep.toString().equals(list)) Settings.Secure.putString(c.getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, keep.toString());
            if (Settings.Secure.getInt(c.getContentResolver(), Settings.Secure.ACCESSIBILITY_ENABLED, 0) != 1)
                Settings.Secure.putString(c.getContentResolver(), Settings.Secure.ACCESSIBILITY_ENABLED, "1");
        } catch (Exception e) { Log.w(TAG, "control center: " + e.getMessage()); }
    }

    /**
     * Opens one of the Phone page's two phone apps: the panel's Settings (Panel settings) or MIUI's Security. PhoneBox's
     * Custom HTML page can't open phone apps itself, so its tap goes to the PC, whose bridge sends this frame back.
     */
    private static void openApp(Context c, String json) {
        try {
            String app = new org.json.JSONObject(json).optString("app");
            Intent i = "settings".equals(app) ? new Intent(c, MainActivity.class)
                    : "security".equals(app) ? c.getPackageManager().getLaunchIntentForPackage("com.miui.securitycenter") : null;
            if (i == null) { Log.w(TAG, "open app: not allowed: " + app); return; }
            c.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED));
        } catch (Exception e) { Log.w(TAG, "open app: " + e.getMessage()); }
    }

    /** Sends one frame on stream 0 to the PC bridge; false without a link or when the write fails. */
    static boolean sendToPc(int type, byte[] payload) {
        Link l = current;
        if (l == null) return false;
        try { l.send(type, 0, payload, payload.length); return true; } catch (IOException e) { return false; }
    }

    /** The current link, waiting up to [ms] for one to come up. */
    private Link awaitLink(long ms) {
        long end = System.currentTimeMillis() + ms;
        synchronized (linkChanged) {
            while (link == null && running) {
                long left = end - System.currentTimeMillis();
                if (left <= 0) break;
                try { linkChanged.wait(left); } catch (InterruptedException e) { break; }
            }
            return link;
        }
    }

    // ------------------------------------------------------------------ local TCP side

    /** 127.0.0.1:8766 for PhoneBox (to the agent), or with web 127.0.0.1:8899, the weather's proxy (WebTunnel). */
    private void acceptLoop(boolean web) {
        int port = web ? WebTunnel.PORT : LOCAL_PORT;
        while (running) {
            ServerSocket s = null;
            try {
                s = new ServerSocket();
                if (web) webServer = s; else server = s;
                s.setReuseAddress(true);
                s.bind(new java.net.InetSocketAddress(InetAddress.getByName("127.0.0.1"), port), 16);
                while (running) {
                    final Socket client = s.accept();
                    new Thread(() -> { if (web) serveWeb(client); else serve(client); }, web ? "web-client" : "tcp-client").start();
                }
            } catch (IOException e) {
                if (!running) return;
                if (!web) setStatus("Local port " + port + " busy: " + e.getMessage());
                else Log.w(TAG, "web proxy port " + port + ": " + e.getMessage());
                try { if (s != null) s.close(); } catch (IOException ignored) { }
                sleep(3000);
            }
        }
    }

    private void serve(Socket client) {
        Link l = awaitLink(3000);
        if (l == null) { closeQuietly(client); return; }
        try { client.setTcpNoDelay(true); } catch (IOException ignored) { }
        l.carry(client, OPEN, null);
    }

    /** One proxy client: an allowed CONNECT goes to the PC bridge as an OPEN_WEB stream, anything else is refused. */
    private void serveWeb(Socket client) {
        try {
            String target = WebTunnel.readTarget(client);
            if (target == null) { closeQuietly(client); return; }
            Link l = awaitLink(3000);
            if (l == null) { WebTunnel.reply(client, "502 Bad Gateway"); closeQuietly(client); return; }
            client.setTcpNoDelay(true);
            WebTunnel.reply(client, "200 Connection established"); // the TLS hello waits in the socket until carried
            l.carry(client, OPEN_WEB, target.getBytes(java.nio.charset.StandardCharsets.US_ASCII));
        } catch (IOException e) { closeQuietly(client); }
    }

    // ------------------------------------------------------------------ one RFCOMM link and its streams

    // static: javac 21+ writes an unnamed MethodParameters entry for an inner class's outer-instance parameter,
    // which the d8 in build-tools 34 crashes on
    static final class Link {
        final BluetoothSocket socket;
        final DataInputStream in;
        final OutputStream out;
        final ConcurrentHashMap<Integer, Socket> streams = new ConcurrentHashMap<>();
        final AtomicInteger nextId = new AtomicInteger(1);
        volatile boolean closed;
        volatile String closeReason = "";
        volatile long lastHeard = System.currentTimeMillis();
        private final Object writeLock = new Object();
        private final Object closedLock = new Object();

        final Context ctx;

        Link(Context ctx, BluetoothSocket socket) throws IOException {
            this.ctx = ctx.getApplicationContext();
            this.socket = socket;
            this.in = new DataInputStream(socket.getInputStream());
            this.out = socket.getOutputStream();
        }

        void start() throws IOException {
            send(HELLO, 0, HELLO_PAYLOAD, HELLO_PAYLOAD.length);
            int type = in.readUnsignedByte();
            in.readInt();
            int len = in.readUnsignedShort();
            byte[] payload = new byte[len];
            in.readFully(payload);
            if (type != HELLO || !new String(payload, "US-ASCII").equals("PBBT1")) throw new IOException("not a PBBT1 bridge");
            lastHeard = System.currentTimeMillis();
            new Thread(() -> readLoop(), "bt-read").start();
            new Thread(() -> pingLoop(), "bt-ping").start();
        }

        void send(int type, int stream, byte[] buf, int len) throws IOException {
            synchronized (writeLock) {
                byte[] head = new byte[7];
                head[0] = (byte) type;
                head[1] = (byte) (stream >>> 24); head[2] = (byte) (stream >>> 16);
                head[3] = (byte) (stream >>> 8); head[4] = (byte) stream;
                head[5] = (byte) (len >>> 8); head[6] = (byte) len;
                out.write(head);
                if (len > 0) out.write(buf, 0, len);
                out.flush();
            }
        }

        /** One local connection as a stream: OPEN (to the agent) or OPEN_WEB with "host:port" (WebTunnel). */
        void carry(final Socket client, int openType, byte[] openPayload) {
            final int id = nextId.getAndIncrement();
            streams.put(id, client);
            openStreams = streams.size();
            try {
                send(openType, id, openPayload, openPayload == null ? 0 : openPayload.length);
                InputStream cin = client.getInputStream();
                byte[] buf = new byte[MAX_PAYLOAD];
                int n;
                while ((n = cin.read(buf)) > 0) send(DATA, id, buf, n);
            } catch (IOException ignored) {
            } finally {
                if (streams.remove(id) != null) {
                    try { send(CLOSE, id, null, 0); } catch (IOException ignored) { }
                }
                openStreams = streams.size();
                closeQuietly(client);
            }
        }

        private void readLoop() {
            try {
                byte[] buf = new byte[65536];
                while (!closed) {
                    int type = in.readUnsignedByte();
                    int stream = in.readInt();
                    int len = in.readUnsignedShort();
                    in.readFully(buf, 0, len);
                    lastHeard = System.currentTimeMillis();
                    switch (type) {
                        case DATA: {
                            Socket s = streams.get(stream);
                            if (s == null) { send(CLOSE, stream, null, 0); break; }
                            try { s.getOutputStream().write(buf, 0, len); }
                            catch (IOException e) { streams.remove(stream); closeQuietly(s); send(CLOSE, stream, null, 0); }
                            break;
                        }
                        case CLOSE: {
                            Socket s = streams.remove(stream);
                            openStreams = streams.size();
                            if (s != null) closeQuietly(s);
                            break;
                        }
                        case PING: send(PONG, 0, null, 0); break;
                        case IDLE: {
                            // PC keyboard/mouse idle time in seconds, 4 bytes big-endian
                            if (len >= 4) IdleClock.onPcIdle(ctx, ((buf[0] & 0xFF) << 24) | ((buf[1] & 0xFF) << 16) | ((buf[2] & 0xFF) << 8) | (buf[3] & 0xFF));
                            break;
                        }
                        case NOTE: {
                            // an AI coding agent's notification as UTF-8 JSON (PC bridge, from the hook script)
                            NoteCard.onNote(ctx, new String(buf, 0, len, java.nio.charset.StandardCharsets.UTF_8));
                            break;
                        }
                        case APPROVALS: {
                            // PhoneBox's pending permission / question cards as UTF-8 JSON (PC bridge, GET /api/approvals)
                            ApprovalCard.onApprovals(ctx, new String(buf, 0, len, java.nio.charset.StandardCharsets.UTF_8));
                            break;
                        }
                        case PANEL: {
                            // PhoneBox settings the Control center shows, as UTF-8 JSON {"rotate": bool} (PC bridge)
                            ControlCenter.onPanel(new String(buf, 0, len, java.nio.charset.StandardCharsets.UTF_8));
                            break;
                        }
                        case CARD_SOON: {
                            // a permission / question card is on its way (PC bridge, from the agent's event): cover now
                            ApprovalCard.onCardSoon(ctx);
                            break;
                        }
                        case OPEN_APP: {
                            // a tap on PhoneBox's Phone page (PC bridge): {"app": "settings" | "security"}, nothing else
                            openApp(ctx, new String(buf, 0, len, java.nio.charset.StandardCharsets.UTF_8));
                            break;
                        }
                        case TIME: {
                            // PC clock: 8 bytes UTC ms, then 2 bytes signed UTC offset in minutes (big-endian)
                            if (len < 10) break;
                            long ms = 0;
                            for (int i = 0; i < 8; i++) ms = (ms << 8) | (buf[i] & 0xFF);
                            int offset = (short) (((buf[8] & 0xFF) << 8) | (buf[9] & 0xFF));
                            final long pcMs = ms; final int pcOffset = offset;
                            new Thread(() -> Lockdown.syncTime(ctx, pcMs, pcOffset), "time-sync").start();
                            break;
                        }
                        default: break; // PONG, HELLO: only lastHeard matters
                    }
                }
            } catch (IOException e) {
                close("read: " + e.getMessage());
            }
        }

        private void pingLoop() {
            while (!closed) {
                sleep(PING_EVERY_MS);
                if (closed) return;
                if (System.currentTimeMillis() - lastHeard > DEAD_AFTER_MS) { close("no answer for 12 s"); return; }
                try { send(PING, 0, null, 0); } catch (IOException e) { close("write: " + e.getMessage()); return; }
            }
        }

        void close(String reason) {
            synchronized (closedLock) {
                if (closed) return;
                closed = true;
                closeReason = reason;
                closedLock.notifyAll();
            }
            try { socket.close(); } catch (IOException ignored) { }
            for (Socket s : streams.values()) closeQuietly(s);
            streams.clear();
            openStreams = 0;
        }

        void awaitClosed() {
            synchronized (closedLock) {
                while (!closed) try { closedLock.wait(); } catch (InterruptedException e) { return; }
            }
        }
    }

    static void closeQuietly(Socket s) { try { s.close(); } catch (IOException ignored) { } }

    static void sleep(long ms) { try { Thread.sleep(ms); } catch (InterruptedException ignored) { } }
}
