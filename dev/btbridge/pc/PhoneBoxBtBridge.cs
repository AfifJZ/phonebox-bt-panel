// PhoneBox BT Bridge, PC side: an RFCOMM server (Winsock AF_BTH + SDP record) that carries the phone's TCP streams
// to the PhoneBox agent at 127.0.0.1:8766. See ..\PROTOCOL.md. C# 5 (.NET Framework 4 csc), no extra packages.
// Arguments: --phone AA:BB:CC:DD:EE:FF (only this paired device may connect)  --agent-port 8766
using System;
using System.Collections.Concurrent;
using System.Collections.Generic;
using System.IO;
using System.Linq;
using System.Net;
using System.Net.Sockets;
using System.Runtime.InteropServices;
using System.Text;
using System.Threading;

namespace PanelBridge
{
    /// <summary>SOCKADDR_BTH: family (2), btAddr (8), serviceClassId (16), port (4) = 30 bytes, packed.</summary>
    sealed class BthEndPoint : EndPoint
    {
        public const int AF_BTH = 32;
        public ulong Address;
        public Guid Service;
        public int Port;

        public override AddressFamily AddressFamily { get { return (AddressFamily)AF_BTH; } }

        public override SocketAddress Serialize()
        {
            var sa = new SocketAddress((AddressFamily)AF_BTH, 30);
            byte[] a = BitConverter.GetBytes(Address);
            for (int i = 0; i < 8; i++) sa[2 + i] = a[i];
            byte[] g = Service.ToByteArray();
            for (int i = 0; i < 16; i++) sa[10 + i] = g[i];
            byte[] p = BitConverter.GetBytes(Port);
            for (int i = 0; i < 4; i++) sa[26 + i] = p[i];
            return sa;
        }

        public override EndPoint Create(SocketAddress sa)
        {
            var e = new BthEndPoint();
            byte[] a = new byte[8]; for (int i = 0; i < 8; i++) a[i] = sa[2 + i];
            byte[] g = new byte[16]; for (int i = 0; i < 16; i++) g[i] = sa[10 + i];
            byte[] p = new byte[4]; for (int i = 0; i < 4; i++) p[i] = sa[26 + i];
            e.Address = BitConverter.ToUInt64(a, 0);
            e.Service = new Guid(g);
            e.Port = BitConverter.ToInt32(p, 0);
            return e;
        }

        public static string Format(ulong a)
        {
            var sb = new StringBuilder();
            for (int i = 5; i >= 0; i--) { sb.Append(((a >> (8 * i)) & 0xFF).ToString("X2")); if (i > 0) sb.Append(':'); }
            return sb.ToString();
        }

        public static ulong Parse(string s) { return Convert.ToUInt64(s.Replace(":", ""), 16); }
    }

    /// <summary>Registers the RFCOMM service in the local SDP database (WSASetService, NS_BTH).</summary>
    static class Sdp
    {
        [StructLayout(LayoutKind.Sequential)]
        struct SOCKET_ADDRESS { public IntPtr lpSockaddr; public int iSockaddrLength; }

        [StructLayout(LayoutKind.Sequential)]
        struct CSADDR_INFO { public SOCKET_ADDRESS LocalAddr; public SOCKET_ADDRESS RemoteAddr; public int iSocketType; public int iProtocol; }

        [StructLayout(LayoutKind.Sequential, CharSet = CharSet.Unicode)]
        struct WSAQUERYSET
        {
            public int dwSize;
            public string lpszServiceInstanceName;
            public IntPtr lpServiceClassId;
            public IntPtr lpVersion;
            public IntPtr lpszComment;
            public int dwNameSpace;
            public IntPtr lpNSProviderId;
            public IntPtr lpszContext;
            public int dwNumberOfProtocols;
            public IntPtr lpafpProtocols;
            public IntPtr lpszQueryString;
            public int dwNumberOfCsAddrs;
            public IntPtr lpcsaBuffer;
            public int dwOutputFlags;
            public IntPtr lpBlob;
        }

        [DllImport("ws2_32.dll", CharSet = CharSet.Unicode, SetLastError = true)]
        static extern int WSASetServiceW(ref WSAQUERYSET q, int essOperation, int dwControlFlags);

        const int NS_BTH = 16, RNRSERVICE_REGISTER = 0, RNRSERVICE_DELETE = 2, SOCK_STREAM = 1, BTHPROTO_RFCOMM = 3;

        /// <summary>Registers (or with delete=true removes) the service record; returns 0 or a WSA error code.</summary>
        public static int Set(Guid service, BthEndPoint local, string name, bool delete)
        {
            SocketAddress sa = local.Serialize();
            IntPtr addr = Marshal.AllocHGlobal(sa.Size);
            IntPtr guid = Marshal.AllocHGlobal(16);
            IntPtr cs = Marshal.AllocHGlobal(Marshal.SizeOf(typeof(CSADDR_INFO)));
            try
            {
                for (int i = 0; i < sa.Size; i++) Marshal.WriteByte(addr, i, sa[i]);
                Marshal.Copy(service.ToByteArray(), 0, guid, 16);
                var info = new CSADDR_INFO();
                info.LocalAddr.lpSockaddr = addr;
                info.LocalAddr.iSockaddrLength = sa.Size;
                info.RemoteAddr.lpSockaddr = addr;
                info.RemoteAddr.iSockaddrLength = sa.Size;
                info.iSocketType = SOCK_STREAM;
                info.iProtocol = BTHPROTO_RFCOMM;
                Marshal.StructureToPtr(info, cs, false);
                var q = new WSAQUERYSET();
                q.dwSize = Marshal.SizeOf(typeof(WSAQUERYSET));
                q.lpszServiceInstanceName = name;
                q.lpServiceClassId = guid;
                q.dwNameSpace = NS_BTH;
                q.dwNumberOfCsAddrs = 1;
                q.lpcsaBuffer = cs;
                int r = WSASetServiceW(ref q, delete ? RNRSERVICE_DELETE : RNRSERVICE_REGISTER, 0);
                return r == 0 ? 0 : Marshal.GetLastWin32Error();
            }
            finally
            {
                Marshal.FreeHGlobal(addr); Marshal.FreeHGlobal(guid); Marshal.FreeHGlobal(cs);
            }
        }
    }

    static class Log
    {
        static readonly object Gate = new object();
        static string _path;
        public static void Init(string dir) { _path = Path.Combine(dir, "PhoneBoxBtBridge.log"); }
        public static void Write(string text)
        {
            lock (Gate)
            {
                try
                {
                    if (File.Exists(_path) && new FileInfo(_path).Length > 1024 * 1024)
                    {
                        string old = _path + ".old";
                        if (File.Exists(old)) File.Delete(old);
                        File.Move(_path, old);
                    }
                    File.AppendAllText(_path, DateTime.Now.ToString("yyyy-MM-dd HH:mm:ss") + " " + text + Environment.NewLine);
                }
                catch { }
            }
        }
    }

    /// <summary>One RFCOMM link from the phone and the TCP streams it carries.</summary>
    sealed class Link
    {
        const int HELLO = 1, OPEN = 2, DATA = 3, CLOSE = 4, PING = 5, PONG = 6, TIME = 7, IDLE = 8, NOTE = 9, CARD = 10, MAX_PAYLOAD = 8192;
        static readonly byte[] HelloPayload = Encoding.ASCII.GetBytes("PBBT1");

        readonly Socket _bt;
        readonly NetworkStream _stream;
        readonly int _agentPort;
        readonly string _who;
        readonly ConcurrentDictionary<int, Socket> _streams = new ConcurrentDictionary<int, Socket>();
        readonly object _writeLock = new object();
        int _lastHeard = Environment.TickCount;
        int _closed;

        public Link(Socket bt, int agentPort, string who)
        {
            _bt = bt; _agentPort = agentPort; _who = who;
            _stream = new NetworkStream(bt, true);
        }

        public bool Closed { get { return _closed != 0; } }

        public void Run()
        {
            try
            {
                Send(HELLO, 0, HelloPayload, HelloPayload.Length);
                int type, stream, len; byte[] buf = new byte[65536];
                ReadFrame(buf, out type, out stream, out len);
                if (type != HELLO || Encoding.ASCII.GetString(buf, 0, len) != "PBBT1") { Close("not a PBBT1 bridge"); return; }
                Log.Write("link up: " + _who);
                SendTime();
                var pinger = new Thread(PingLoop); pinger.IsBackground = true; pinger.Start();
                while (!Closed)
                {
                    ReadFrame(buf, out type, out stream, out len);
                    Interlocked.Exchange(ref _lastHeard, Environment.TickCount);
                    switch (type)
                    {
                        case OPEN: Open(stream); break;
                        case DATA:
                            {
                                Socket s;
                                if (!_streams.TryGetValue(stream, out s)) { Send(CLOSE, stream, null, 0); break; }
                                try { s.Send(buf, 0, len, SocketFlags.None); }
                                catch (Exception) { Drop(stream, true); }
                                break;
                            }
                        case CLOSE: Drop(stream, false); break;
                        case PING: Send(PONG, 0, null, 0); break;
                        default: break;
                    }
                }
            }
            catch (Exception e) { Close("read: " + e.Message); }
        }

        void Open(int id)
        {
            var tcp = new Socket(AddressFamily.InterNetwork, SocketType.Stream, ProtocolType.Tcp);
            try
            {
                tcp.NoDelay = true;
                tcp.Connect(new IPEndPoint(IPAddress.Loopback, _agentPort));
            }
            catch (Exception e)
            {
                Log.Write("stream " + id + ": agent not reachable on " + _agentPort + ": " + e.Message);
                try { tcp.Close(); } catch { }
                Send(CLOSE, id, null, 0);
                return;
            }
            _streams[id] = tcp;
            var t = new Thread(() => Pump(id, tcp)); t.IsBackground = true; t.Start();
        }

        void Pump(int id, Socket tcp)
        {
            byte[] buf = new byte[MAX_PAYLOAD];
            try
            {
                int n;
                while ((n = tcp.Receive(buf)) > 0) Send(DATA, id, buf, n);
            }
            catch (Exception) { }
            Drop(id, true);
        }

        void Drop(int id, bool tellPhone)
        {
            Socket s;
            if (_streams.TryRemove(id, out s))
            {
                try { s.Close(); } catch { }
                if (tellPhone) { try { Send(CLOSE, id, null, 0); } catch { } }
            }
        }

        /// <summary>How long the PC has had no keyboard or mouse input, in seconds (4 bytes, big-endian).</summary>
        public void SendIdle(int seconds)
        {
            if (Closed) return;
            byte[] p = { (byte)(seconds >> 24), (byte)(seconds >> 16), (byte)(seconds >> 8), (byte)seconds };
            try { Send(IDLE, 0, p, p.Length); } catch (Exception e) { Close("write: " + e.Message); }
        }

        /// <summary>An AI coding agent's note for the phone's note card, as UTF-8 JSON. False when the link failed.</summary>
        public bool SendNote(string json)
        {
            if (Closed) return false;
            byte[] p = Encoding.UTF8.GetBytes(json);
            if (p.Length > 60000) { Log.Write("note too large for one frame (" + p.Length + " bytes), dropped"); return true; }
            try { Send(NOTE, 0, p, p.Length); return true; } catch (Exception e) { Close("write: " + e.Message); return false; }
        }

        /// <summary>Whether a PhoneBox permission card is waiting (1 byte), so the phone's note card steps aside.</summary>
        public bool SendCard(bool waiting)
        {
            if (Closed) return false;
            byte[] p = { (byte)(waiting ? 1 : 0) };
            try { Send(CARD, 0, p, 1); return true; } catch (Exception e) { Close("write: " + e.Message); return false; }
        }

        /// <summary>The PC's clock for the phone: 8 bytes UTC Unix ms, then 2 bytes signed UTC offset in minutes.</summary>
        void SendTime()
        {
            long ms = DateTimeOffset.UtcNow.ToUnixTimeMilliseconds();
            short offset = (short)TimeZoneInfo.Local.GetUtcOffset(DateTime.UtcNow).TotalMinutes;
            byte[] p = new byte[10];
            for (int i = 0; i < 8; i++) p[i] = (byte)(ms >> (8 * (7 - i)));
            p[8] = (byte)(offset >> 8); p[9] = (byte)offset;
            Send(TIME, 0, p, p.Length);
        }

        void PingLoop()
        {
            int ticks = 0;
            while (!Closed)
            {
                Thread.Sleep(4000);
                if (++ticks % 5400 == 0) { try { SendTime(); } catch { } } // every 6 hours
                if (Closed) return;
                if (unchecked(Environment.TickCount - Thread.VolatileRead(ref _lastHeard)) > 12000) { Close("no answer for 12 s"); return; }
                try { Send(PING, 0, null, 0); } catch (Exception e) { Close("write: " + e.Message); return; }
            }
        }

        void Send(int type, int stream, byte[] buf, int len)
        {
            lock (_writeLock)
            {
                byte[] f = new byte[7 + len];
                f[0] = (byte)type;
                f[1] = (byte)(stream >> 24); f[2] = (byte)(stream >> 16); f[3] = (byte)(stream >> 8); f[4] = (byte)stream;
                f[5] = (byte)(len >> 8); f[6] = (byte)len;
                if (len > 0) Buffer.BlockCopy(buf, 0, f, 7, len);
                _stream.Write(f, 0, f.Length);
            }
        }

        void ReadFrame(byte[] buf, out int type, out int stream, out int len)
        {
            ReadFully(buf, 0, 7);
            type = buf[0];
            stream = (buf[1] << 24) | (buf[2] << 16) | (buf[3] << 8) | buf[4];
            len = (buf[5] << 8) | buf[6];
            ReadFully(buf, 0, len);
        }

        void ReadFully(byte[] buf, int off, int count)
        {
            while (count > 0)
            {
                int n = _stream.Read(buf, off, count);
                if (n <= 0) throw new IOException("link closed by phone");
                off += n; count -= n;
            }
        }

        public void Close(string reason)
        {
            if (Interlocked.Exchange(ref _closed, 1) != 0) return;
            Log.Write("link down (" + _who + "): " + reason);
            try { _stream.Close(); } catch { }
            foreach (var id in _streams.Keys) Drop(id, false);
        }
    }

    static class Program
    {
        static readonly Guid ServiceId = new Guid("7d1f3b2a-5c6e-4f80-9a1b-2c3d4e5f6a70");
        static Link _current;

        static void Main(string[] args)
        {
            string dir = AppDomain.CurrentDomain.BaseDirectory;
            Log.Init(dir);
            bool created;
            using (var single = new Mutex(true, "Local\\PhoneBoxBtBridge", out created))
            {
                if (!created) { Log.Write("already running, exiting"); return; }
                ulong? phone = null; int agentPort = 8766;
                for (int i = 0; i + 1 < args.Length; i += 2)
                {
                    if (args[i] == "--phone") phone = BthEndPoint.Parse(args[i + 1]);
                    else if (args[i] == "--agent-port") agentPort = int.Parse(args[i + 1]);
                }
                Log.Write("start; phone=" + (phone.HasValue ? BthEndPoint.Format(phone.Value) : "any paired") + " agent port=" + agentPort);
                var pusher = new Thread(PushPhoneBattery); pusher.IsBackground = true; pusher.Start();
                var idler = new Thread(ReportIdle); idler.IsBackground = true; idler.Start();
                var watcher = new Thread(WatchPanel); watcher.IsBackground = true; watcher.Start();
                while (true)
                {
                    try { Serve(phone, agentPort); }
                    catch (Exception e) { Log.Write("server: " + e.Message + "; retry in 5 s"); }
                    Thread.Sleep(5000);
                }
            }
        }

        /// <summary>
        /// Every 20 s: copies the phone's battery from the agent (GET /api/charge, which the phone reports to) into the
        /// pushed value "phone_battery" (POST /api/push/phone_battery, 2-minute TTL), which a Custom HTML widget can read.
        /// Both on the agent's local port.
        /// </summary>
        static void PushPhoneBattery()
        {
            var level = new System.Text.RegularExpressions.Regex("\"phone\"\\s*:\\s*\\{[^}]*?\"level\"\\s*:\\s*(\\d+)");
            var plugged = new System.Text.RegularExpressions.Regex("\"phone\"\\s*:\\s*\\{[^}]*?\"plugged\"\\s*:\\s*(true|false)");
            string last = null;
            while (true)
            {
                try
                {
                    using (var web = new WebClient())
                    {
                        string charge = web.DownloadString("http://127.0.0.1:8765/api/charge");
                        var lm = level.Match(charge);
                        if (lm.Success)
                        {
                            var pm = plugged.Match(charge);
                            string body = "{\"level\":" + lm.Groups[1].Value + ",\"plugged\":" + (pm.Success ? pm.Groups[1].Value : "false") + "}";
                            web.Headers[HttpRequestHeader.ContentType] = "application/json";
                            web.UploadString("http://127.0.0.1:8765/api/push/phone_battery?ttl=120", "POST", body);
                            if (body != last) { Log.Write("phone battery pushed: " + body); last = body; }
                        }
                    }
                }
                catch (Exception e) { if (last != "error") { Log.Write("phone battery push: " + e.Message); last = "error"; } }
                Thread.Sleep(20000);
            }
        }

        [StructLayout(LayoutKind.Sequential)]
        struct LASTINPUTINFO { public uint cbSize; public uint dwTime; }

        [DllImport("user32.dll")]
        static extern bool GetLastInputInfo(ref LASTINPUTINFO info);

        /// <summary>Seconds since the last keyboard or mouse input in this Windows session.</summary>
        static int IdleSeconds()
        {
            var info = new LASTINPUTINFO { cbSize = (uint)Marshal.SizeOf(typeof(LASTINPUTINFO)) };
            if (!GetLastInputInfo(ref info)) return 0;
            uint ms = unchecked((uint)Environment.TickCount - info.dwTime);
            return (int)(ms / 1000);
        }

        /// <summary>Until when (Stopwatch timestamp) the phone is told the PC is in use although nobody touches it.</summary>
        static long _attentionUntil;
        static volatile bool _attention;

        /// <summary>
        /// Every 2 s, from the agent's local port:
        /// (1) Is a PhoneBox permission card waiting (GET /api/approvals has items)? The phone is told (CARD frame) so an
        /// agent's note card steps aside, and while the card waits, and for 60 s after, the idle time sent is 0, so the
        /// idle clock does not cover it.
        /// (2) Agent notes left by the hook script dev\claude-hooks\phone-notify.ps1 as pushed values "phone_note_*" go
        /// to the phone (NOTE frames), oldest first, and are removed once sent. With the link down they wait (their TTL
        /// is 10 minutes).
        /// </summary>
        static void WatchPanel()
        {
            var noItems = new System.Text.RegularExpressions.Regex("\"items\"\\s*:\\s*\\[\\s*\\]");
            var json = new System.Web.Script.Serialization.JavaScriptSerializer { MaxJsonLength = 4 * 1024 * 1024 };
            Link told = null; bool toldCard = false; string lastError = null;
            while (true)
            {
                bool card = false;
                try
                {
                    using (var web = new WebClient())
                    {
                        web.Encoding = Encoding.UTF8;
                        card = !noItems.IsMatch(web.DownloadString("http://127.0.0.1:8765/api/approvals"));
                        var link = _current;
                        if (link != null && !link.Closed)
                        {
                            if ((link != told || card != toldCard) && link.SendCard(card)) { told = link; toldCard = card; }
                            var push = json.Deserialize<Dictionary<string, object>>(web.DownloadString("http://127.0.0.1:8765/api/push"));
                            object found;
                            var items = push != null && push.TryGetValue("items", out found) ? found as Dictionary<string, object> : null;
                            if (items != null)
                            {
                                foreach (var key in items.Keys.Where(k => k.StartsWith("phone_note_", StringComparison.Ordinal)).OrderBy(k => k, StringComparer.Ordinal).ToList())
                                {
                                    var item = items[key] as Dictionary<string, object>;
                                    if (item == null || !item.ContainsKey("data")) continue;
                                    if (!link.SendNote(json.Serialize(item["data"]))) break;
                                    Log.Write("note sent to the phone: " + key);
                                    try { web.UploadString("http://127.0.0.1:8765/api/push/" + key, "DELETE", ""); } catch (WebException) { }
                                }
                            }
                        }
                    }
                    lastError = null;
                }
                catch (Exception e) { if (e.Message != lastError) { Log.Write("panel watch: " + e.Message); lastError = e.Message; } }
                if (card) Interlocked.Exchange(ref _attentionUntil, System.Diagnostics.Stopwatch.GetTimestamp() + 60 * System.Diagnostics.Stopwatch.Frequency);
                if (card != _attention) { _attention = card; Log.Write(card ? "a permission card is waiting: panel kept awake" : "no permission card waiting"); }
                Thread.Sleep(2000);
            }
        }

        /// <summary>Every 5 s, and at once when input comes back after an idle spell: the PC's idle time to the phone.</summary>
        static void ReportIdle()
        {
            int last = 0, sinceSend = 0;
            while (true)
            {
                Thread.Sleep(1000);
                bool attention = _attention || Interlocked.Read(ref _attentionUntil) > System.Diagnostics.Stopwatch.GetTimestamp();
                int idle = attention ? 0 : IdleSeconds();
                bool resumed = idle < last && last >= 30;
                last = idle;
                if (++sinceSend < 5 && !resumed) continue;
                sinceSend = 0;
                var link = _current;
                if (link != null && !link.Closed) link.SendIdle(idle);
            }
        }

        static void Serve(ulong? phone, int agentPort)
        {
            using (var server = new Socket((AddressFamily)BthEndPoint.AF_BTH, SocketType.Stream, (ProtocolType)3))
            {
                try { server.SetSocketOption((SocketOptionLevel)3, (SocketOptionName)unchecked((int)0x80000001), true); } // SO_BTH_AUTHENTICATE
                catch (Exception e) { Log.Write("authenticate option not set: " + e.Message); }
                server.Bind(new BthEndPoint { Address = 0, Service = Guid.Empty, Port = -1 }); // BT_PORT_ANY
                server.Listen(2);
                var local = (BthEndPoint)server.LocalEndPoint;
                int err = Sdp.Set(ServiceId, local, "PhoneBox BT Bridge", false);
                Log.Write("listening on RFCOMM channel " + local.Port + "; SDP register " + (err == 0 ? "ok" : "error " + err));
                if (err != 0) throw new Exception("SDP registration failed (" + err + ")");
                try
                {
                    while (true)
                    {
                        Socket bt = server.Accept();
                        var remote = bt.RemoteEndPoint as BthEndPoint;
                        string who = remote != null ? BthEndPoint.Format(remote.Address) : "?";
                        if (phone.HasValue && (remote == null || remote.Address != phone.Value))
                        {
                            Log.Write("refused " + who + " (not the configured phone)");
                            try { bt.Close(); } catch { }
                            continue;
                        }
                        var previous = _current;
                        if (previous != null) previous.Close("replaced by a new link");
                        var link = new Link(bt, agentPort, who);
                        _current = link;
                        var t = new Thread(link.Run); t.IsBackground = true; t.Start();
                    }
                }
                finally { Sdp.Set(ServiceId, local, "PhoneBox BT Bridge", true); }
            }
        }
    }
}
