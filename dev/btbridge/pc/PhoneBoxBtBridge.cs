// PhoneBox BT Bridge, PC side: an RFCOMM server (Winsock AF_BTH + SDP record) that carries the phone's TCP streams
// to the PhoneBox agent at 127.0.0.1:8766. See ..\PROTOCOL.md. C# 5 (.NET Framework 4 csc), no extra packages.
// Arguments: --phone AA:BB:CC:DD:EE:FF (only this paired device may connect)  --agent-port 8766
// Or one command for the running bridge (LaptopApps.cs): --open N | --pick N | --phone-app N | --choose
// Build: csc /nologo /target:winexe /platform:x64 /optimize+ /r:System.Web.Extensions.dll /r:System.Drawing.dll
//        /r:System.Windows.Forms.dll /r:Microsoft.CSharp.dll /r:System.Core.dll /r:System.Runtime.dll
//        /r:%WINDIR%\System32\WinMetadata\Windows.UI.winmd /r:%WINDIR%\System32\WinMetadata\Windows.Foundation.winmd
//        /r:%WINDIR%\System32\WinMetadata\Windows.ApplicationModel.winmd
//        /out:out\PhoneBoxBtBridge.exe PhoneBoxBtBridge.cs LaptopApps.cs Notifications.cs NotifHistory.cs Deck.cs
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
        const int HELLO = 1, OPEN = 2, DATA = 3, CLOSE = 4, PING = 5, PONG = 6, TIME = 7, IDLE = 8, NOTE = 9, APPROVALS = 10, DECIDE = 11, PANEL = 12, OPEN_APP = 13, CARD_SOON = 14, OPEN_WEB = 15, MAX_PAYLOAD = 8192;
        static readonly byte[] HelloPayload = Encoding.ASCII.GetBytes("PBBT1");

        readonly Socket _bt;
        readonly NetworkStream _stream;
        readonly int _agentPort;
        readonly string _who;
        readonly ConcurrentDictionary<int, Socket> _streams = new ConcurrentDictionary<int, Socket>();
        /// <summary>
        /// The hosts the phone may reach through OPEN_WEB: its weather (Open-Meteo). The phone has no internet, and
        /// PhoneBox's own fallback through the agent is allowed over USB only. The phone checks the same list.
        /// </summary>
        static readonly HashSet<string> WebHosts = new HashSet<string>(StringComparer.OrdinalIgnoreCase) { "api.open-meteo.com", "air-quality-api.open-meteo.com" };
        /// <summary>OPEN_WEB streams still connecting: what the phone sends meanwhile (its TLS hello) waits here.</summary>
        readonly ConcurrentDictionary<int, List<byte[]>> _connecting = new ConcurrentDictionary<int, List<byte[]>>();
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
                        case OPEN_WEB: OpenWeb(stream, Encoding.ASCII.GetString(buf, 0, len)); break;
                        case DATA:
                            {
                                Socket s;
                                List<byte[]> waiting;
                                if (_streams.TryGetValue(stream, out s)) { }
                                else if (_connecting.TryGetValue(stream, out waiting))
                                {
                                    lock (waiting)
                                    {
                                        if (!_streams.TryGetValue(stream, out s)) { var copy = new byte[len]; Buffer.BlockCopy(buf, 0, copy, 0, len); waiting.Add(copy); break; }
                                    }
                                }
                                else { Send(CLOSE, stream, null, 0); break; }
                                try { s.Send(buf, 0, len, SocketFlags.None); }
                                catch (Exception) { Drop(stream, true); }
                                break;
                            }
                        case CLOSE: { List<byte[]> gone; _connecting.TryRemove(stream, out gone); Drop(stream, false); break; }
                        case PING: Send(PONG, 0, null, 0); break;
                        case DECIDE:
                            {
                                // the phone's approval card answered a request: posted to the agent off this read loop
                                string text = Encoding.UTF8.GetString(buf, 0, len);
                                ThreadPool.QueueUserWorkItem(_ => Program.Decide(text));
                                break;
                            }
                        case PANEL:
                            {
                                // the phone's Control center switched PhoneBox's page rotation ("Auto swipe")
                                string text = Encoding.UTF8.GetString(buf, 0, len);
                                ThreadPool.QueueUserWorkItem(_ => Program.SetPanel(text));
                                break;
                            }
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

        /// <summary>
        /// An OPEN_WEB stream: the phone's HTTPS proxy (its weather) wants "host:443". Only WebHosts on port 443; the TLS
        /// inside stays between PhoneBox and that host. Connected off the read loop, so a slow connect stalls no other stream.
        /// </summary>
        void OpenWeb(int id, string target)
        {
            int colon = target.LastIndexOf(':');
            string host = colon > 0 ? target.Substring(0, colon) : "";
            if (!WebHosts.Contains(host) || target.Substring(colon + 1) != "443") { Log.Write("web stream refused: " + target); Send(CLOSE, id, null, 0); return; }
            var waiting = new List<byte[]>();
            _connecting[id] = waiting;
            ThreadPool.QueueUserWorkItem(_ =>
            {
                Socket tcp = null;
                try
                {
                    tcp = new Socket(SocketType.Stream, ProtocolType.Tcp); // dual mode: IPv4 or IPv6, whichever the name gives
                    tcp.NoDelay = true;
                    tcp.Connect(host, 443);
                    lock (waiting)
                    {
                        if (Closed || !_connecting.ContainsKey(id)) { tcp.Close(); return; } // the phone gave up meanwhile
                        foreach (var b in waiting) tcp.Send(b);
                        _streams[id] = tcp;
                        List<byte[]> done;
                        _connecting.TryRemove(id, out done);
                    }
                    var t = new Thread(() => Pump(id, tcp)); t.IsBackground = true; t.Start();
                }
                catch (Exception e)
                {
                    Log.Write("web stream to " + host + ": " + e.Message);
                    if (tcp != null) { try { tcp.Close(); } catch { } }
                    List<byte[]> gone;
                    if (_connecting.TryRemove(id, out gone)) { try { Send(CLOSE, id, null, 0); } catch { } }
                }
            });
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

        /// <summary>PhoneBox's pending permission / question cards for the phone's approval card, as UTF-8 JSON.</summary>
        public bool SendApprovals(string json)
        {
            if (Closed) return false;
            byte[] p = Encoding.UTF8.GetBytes(json);
            try { Send(APPROVALS, 0, p, p.Length); return true; } catch (Exception e) { Close("write: " + e.Message); return false; }
        }

        /// <summary>A phone app to open, from the Phone page: UTF-8 JSON {"app": "settings" | "security"}.</summary>
        public bool SendOpenApp(string json)
        {
            if (Closed) return false;
            byte[] p = Encoding.UTF8.GetBytes(json);
            try { Send(OPEN_APP, 0, p, p.Length); return true; } catch (Exception e) { Close("write: " + e.Message); return false; }
        }

        /// <summary>A permission / question card is on its way: the phone covers the screen at once (no payload).</summary>
        public void SendCardSoon()
        {
            if (Closed) return;
            try { Send(CARD_SOON, 0, null, 0); } catch (Exception e) { Close("write: " + e.Message); }
        }

        /// <summary>PhoneBox settings the phone's Control center shows, as UTF-8 JSON {"rotate": bool}.</summary>
        public bool SendPanel(string json)
        {
            if (Closed) return false;
            byte[] p = Encoding.UTF8.GetBytes(json);
            try { Send(PANEL, 0, p, p.Length); return true; } catch (Exception e) { Close("write: " + e.Message); return false; }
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

        [STAThread]
        static void Main(string[] args)
        {
            string dir = AppDomain.CurrentDomain.BaseDirectory;
            Log.Init(dir);
            if (LaptopApps.Command(args)) return; // a tap on the Phone page, or the chooser window: not the bridge itself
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
                WebRequest.DefaultWebProxy = null; // every request goes to the agent on 127.0.0.1: no proxy lookup on the way
                Log.Write("start; phone=" + (phone.HasValue ? BthEndPoint.Format(phone.Value) : "any paired") + " agent port=" + agentPort);
                var pusher = new Thread(PushPhoneBattery); pusher.IsBackground = true; pusher.Start();
                var idler = new Thread(ReportIdle); idler.IsBackground = true; idler.Start();
                var watcher = new Thread(WatchPanel); watcher.IsBackground = true; watcher.Start();
                var events = new Thread(WatchAgentEvents); events.IsBackground = true; events.Start();
                var cover = new Thread(PushMediaArt); cover.IsBackground = true; cover.Start();
                LaptopApps.Start(() => _current);
                ThreadPool.QueueUserWorkItem(_ => NotifHistory.Push());
                Notifications.Start(() => _current);
                Deck.Start(); // the Deck page's keys (Deck.cs)
                string lastError = null;
                while (true)
                {
                    try { Serve(phone, agentPort); lastError = null; Thread.Sleep(1000); continue; } // listen again (see Serve)
                    catch (Exception e)
                    {
                        // while the laptop's Bluetooth is off this fails every 5 s: logged once, not each time
                        if (e.Message != lastError) Log.Write("server: " + e.Message + "; retry every 5 s");
                        lastError = e.Message;
                        _listenedAgain = false; // the next listener that works is logged
                    }
                    Thread.Sleep(5000);
                }
            }
        }

        /// <summary>
        /// Every 2 s: when the PC's media cover changes (GET /api/media, artId), its image (GET /api/art) goes to the pushed
        /// value "media_art" as {"id": artId, "src": JPEG data URL of at most 400 px}, which the Home "Now playing" Custom
        /// HTML tile (dev\media-tile.html) shows: its sandbox can't load the agent's own image address. Local port only.
        /// </summary>
        static void PushMediaArt()
        {
            var artId = new System.Text.RegularExpressions.Regex("\"artId\"\\s*:\\s*(\\d+)");
            string last = null, lastError = null;
            while (true)
            {
                try
                {
                    using (var web = new WebClient())
                    {
                        var m = artId.Match(web.DownloadString("http://127.0.0.1:8765/api/media"));
                        string id = m.Success ? m.Groups[1].Value : "0";
                        if (id != last && id != "0")
                        {
                            byte[] image = web.DownloadData("http://127.0.0.1:8765/api/art?id=" + id);
                            string src = "data:image/jpeg;base64," + Convert.ToBase64String(Shrink(image, 400, 40000));
                            web.Headers[HttpRequestHeader.ContentType] = "application/json";
                            web.UploadString("http://127.0.0.1:8765/api/push/media_art", "POST", "{\"id\":" + id + ",\"src\":\"" + src + "\"}");
                            Log.Write("media cover pushed: art " + id + ", " + src.Length / 1024 + " KB");
                        }
                        last = id;
                    }
                    lastError = null;
                }
                catch (Exception e) { if (e.Message != lastError) { Log.Write("media cover: " + e.Message); lastError = e.Message; } }
                Thread.Sleep(2000);
            }
        }

        /// <summary>An image as a JPEG no larger than [max] px a side and, lowering the quality, [maxBytes] if it can.</summary>
        static byte[] Shrink(byte[] image, int max, int maxBytes)
        {
            using (var input = new MemoryStream(image))
            using (var src = System.Drawing.Image.FromStream(input))
            {
                double scale = Math.Min(1.0, (double)max / Math.Max(src.Width, src.Height));
                int w = Math.Max(1, (int)Math.Round(src.Width * scale)), h = Math.Max(1, (int)Math.Round(src.Height * scale));
                using (var bmp = new System.Drawing.Bitmap(w, h))
                {
                    using (var g = System.Drawing.Graphics.FromImage(bmp))
                    {
                        g.InterpolationMode = System.Drawing.Drawing2D.InterpolationMode.HighQualityBicubic;
                        g.DrawImage(src, 0, 0, w, h);
                    }
                    var jpeg = System.Drawing.Imaging.ImageCodecInfo.GetImageEncoders().First(c => c.FormatID == System.Drawing.Imaging.ImageFormat.Jpeg.Guid);
                    byte[] best = null;
                    for (long q = 85; q >= 40; q -= 15)
                    {
                        using (var output = new MemoryStream())
                        {
                            var p = new System.Drawing.Imaging.EncoderParameters(1);
                            p.Param[0] = new System.Drawing.Imaging.EncoderParameter(System.Drawing.Imaging.Encoder.Quality, q);
                            bmp.Save(output, jpeg, p);
                            best = output.ToArray();
                            if (best.Length <= maxBytes) break;
                        }
                    }
                    return best;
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

        /// <summary>The ids of the requests last sent to the phone: a DECIDE frame may only answer one of these.</summary>
        static volatile HashSet<string> _pendingIds = new HashSet<string>();
        static readonly AutoResetEvent _pollNow = new AutoResetEvent(false);
        static readonly System.Text.RegularExpressions.Regex SafeId = new System.Text.RegularExpressions.Regex("^[A-Za-z0-9_-]{1,64}$");

        /// <summary>
        /// Every 2 s (and at once after a decision), from the agent's local port:
        /// (1) PhoneBox's pending permission / question cards (GET /api/approvals) go to the phone as an APPROVALS frame
        /// whenever they change, so the phone draws them in the agent's colour; {"agent":false} when PhoneBox does not
        /// answer, so the phone shows that the PC side is gone. While a card waits, and for 60 s after, the idle time
        /// sent is 0, so the idle clock does not cover it.
        /// (2) Agent notes left by the hook script dev\claude-hooks\phone-notify.ps1 as pushed values "phone_note_*" go
        /// to the phone (NOTE frames), oldest first, and are removed once sent. With the link down they wait (their TTL
        /// is 10 minutes).
        /// </summary>
        static void WatchPanel()
        {
            var json = new System.Web.Script.Serialization.JavaScriptSerializer { MaxJsonLength = 4 * 1024 * 1024 };
            Link told = null, toldPanel = null; string toldState = null; string lastError = null;
            while (true)
            {
                bool card = false;
                try
                {
                    using (var web = new WebClient())
                    {
                        web.Encoding = Encoding.UTF8;
                        string state, payload;
                        string answer = null;
                        try { answer = web.DownloadString("http://127.0.0.1:8765/api/approvals"); } catch (WebException) { }
                        if (answer == null)
                        {
                            _pendingIds = new HashSet<string>();
                            state = "agent down"; payload = "{\"agent\":false}";
                        }
                        else
                        {
                            var all = json.Deserialize<Dictionary<string, object>>(answer);
                            object found;
                            var list = all != null && all.TryGetValue("items", out found) ? found as System.Collections.IList : null;
                            var items = new List<Dictionary<string, object>>();
                            if (list != null) foreach (var o in list) { var item = o as Dictionary<string, object>; if (item != null) items.Add(item); }
                            var ids = new HashSet<string>();
                            foreach (var item in items)
                            {
                                object v;
                                if (item.TryGetValue("id", out v) && v is string) ids.Add((string)v);
                                // one frame holds 64 KB: a very long command is cut for the phone (PhoneBox's own card has it whole)
                                if (item.TryGetValue("detail", out v) && v is string && ((string)v).Length > 4000) item["detail"] = ((string)v).Substring(0, 3999) + "…";
                            }
                            _pendingIds = ids;
                            card = items.Count > 0;
                            state = json.Serialize(items);
                            object now;
                            string agentNow = all.TryGetValue("now", out now) && now != null ? Convert.ToString(now, System.Globalization.CultureInfo.InvariantCulture) : "0";
                            payload = "{\"agent\":true,\"now\":" + agentNow + ",\"items\":" + state + "}";
                            if (Encoding.UTF8.GetByteCount(payload) > 60000) payload = "{\"agent\":true,\"now\":" + agentNow + ",\"items\":" + json.Serialize(items.Take(2).ToList()) + "}";
                        }
                        var link = _current;
                        if (link != null && !link.Closed)
                        {
                            if ((link != told || state != toldState) && link.SendApprovals(payload)) { told = link; toldState = state; }
                            if (answer == null) throw new WebException("PhoneBox agent not answering on 127.0.0.1:8765");
                            if (link != toldPanel || _panelChanged)
                            {
                                _panelChanged = false;
                                var settings = json.Deserialize<Dictionary<string, object>>(web.DownloadString("http://127.0.0.1:8765/api/settings"));
                                if (link.SendPanel("{\"rotate\":" + (Rotation(settings) ? "true" : "false") + "}")) toldPanel = link;
                            }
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
                                    AgentNoteToHistory(item["data"] as Dictionary<string, object>);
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
                _pollNow.WaitOne(2000);
            }
        }

        /// <summary>
        /// The agent's live stream on its local port, read only for its events: a new or answered permission / question
        /// card wakes WatchPanel at once, and a new one first sends CARD_SOON, so the phone covers the screen before
        /// PhoneBox draws its own card (green Allow), which it does after this same event and one more request over
        /// Bluetooth. With WatchPanel's 2 s poll alone, PhoneBox's card showed for a moment before the phone's own.
        /// </summary>
        static void WatchAgentEvents()
        {
            string lastError = null;
            while (true)
            {
                try
                {
                    var req = (HttpWebRequest)WebRequest.Create("http://127.0.0.1:8765/api/stream");
                    req.Timeout = 10000;
                    req.ReadWriteTimeout = 15000; // the agent sends a state every second
                    using (var resp = req.GetResponse())
                    using (var r = new StreamReader(resp.GetResponseStream(), Encoding.UTF8))
                    {
                        lastError = null;
                        string line, ev = null;
                        while ((line = r.ReadLine()) != null)
                        {
                            if (line.Length == 0) ev = null;
                            else if (line.StartsWith("event:", StringComparison.Ordinal)) ev = line.Substring(6).Trim();
                            else if (ev == "event" && line.StartsWith("data:", StringComparison.Ordinal) && line.Contains("\"kind\":\"approval"))
                            {
                                var link = _current;
                                if (line.Contains("\"kind\":\"approval\"") && link != null) link.SendCardSoon(); // a new one, not approval-done
                                _pollNow.Set();
                            }
                        }
                    }
                }
                catch (Exception e) { if (e.Message != lastError) { Log.Write("agent events: " + e.Message); lastError = e.Message; } }
                Thread.Sleep(5000);
            }
        }

        /// <summary>
        /// A DECIDE frame from the phone's approval card: {"id","decision","value"}. Only for a request that is waiting
        /// (sent in the last APPROVALS frame), only PhoneBox's own answers (allow, deny, always, skip, answer); posted
        /// to the agent's local port, where the agent checks it against the card as it does for PhoneBox's phone app.
        /// </summary>
        internal static void Decide(string text)
        {
            try
            {
                var d = new System.Web.Script.Serialization.JavaScriptSerializer().Deserialize<Dictionary<string, object>>(text);
                object o;
                string id = d != null && d.TryGetValue("id", out o) ? o as string : null;
                string decision = d != null && d.TryGetValue("decision", out o) ? o as string : null;
                string value = d != null && d.TryGetValue("value", out o) ? o as string : null;
                if (id == null || !SafeId.IsMatch(id) || !_pendingIds.Contains(id)) { Log.Write("decision refused: no such waiting request"); return; }
                if (decision != "allow" && decision != "deny" && decision != "always" && decision != "skip" && decision != "answer")
                { Log.Write("decision refused: unknown answer"); return; }
                if (decision == "answer" && (string.IsNullOrEmpty(value) || value.Length > 4000)) { Log.Write("decision refused: bad answer value"); return; }
                string query = decision == "answer" ? "decision=answer&value=" + Uri.EscapeDataString(value) : "decision=" + decision;
                using (var web = new WebClient())
                    web.UploadString("http://127.0.0.1:8765/api/approvals/" + Uri.EscapeDataString(id) + "?" + query, "POST", "");
                Log.Write("decision from the phone: " + id + " " + decision); // never the answer's text
            }
            catch (WebException e) { Log.Write("decision not taken by the agent: " + e.Message); }
            catch (Exception e) { Log.Write("decision: " + e.Message); }
            finally { _pollNow.Set(); }
        }

        static volatile bool _panelChanged;

        /// <summary>An AI agent's note that went to the phone, into the Notifications page's list (not a {clear} one).</summary>
        static void AgentNoteToHistory(Dictionary<string, object> d)
        {
            try
            {
                object o;
                string text = d != null && d.TryGetValue("text", out o) ? o as string : null;
                if (string.IsNullOrWhiteSpace(text)) return;
                string src = d.TryGetValue("source", out o) && o is string ? ((string)o).ToLowerInvariant() : "claude";
                string session = d.TryGetValue("session", out o) && o is string ? (string)o : "";
                bool codex = src.Contains("codex");
                string app = codex ? "Codex" : "Claude Code";
                // the agent's own desktop app for the icon, when it is installed (Claude, ChatGPT)
                string aumid = LaptopApps.FindId(codex ? "ChatGPT" : "Claude") ?? "";
                string icon = null;
                if (aumid.Length > 0) using (var bmp = LaptopApps.IconBitmap(aumid, 48)) if (bmp != null) icon = LaptopApps.DataUrl(bmp);
                NotifHistory.Add(codex ? "codex" : "claude", app, aumid, (session.Length > 0 ? session + "\n" : "") + text,
                    DateTimeOffset.UtcNow.ToUnixTimeMilliseconds(), icon);
            }
            catch (Exception e) { Log.Write("notification list: " + e.Message); }
        }

        /// <summary>PhoneBox's page rotation (settings display.rotationEnabled): its pages in turn, every display.rotationSec.</summary>
        static bool Rotation(Dictionary<string, object> settings)
        {
            object d, r;
            var display = settings != null && settings.TryGetValue("display", out d) ? d as Dictionary<string, object> : null;
            return display != null && display.TryGetValue("rotationEnabled", out r) && r is bool && (bool)r;
        }

        /// <summary>
        /// A PANEL frame from the phone's Control center: {"rotate": bool} turns PhoneBox's page rotation ("Auto swipe")
        /// on or off. Only that one setting: the agent's settings are read fresh, changed there, and written back on its
        /// local port; the new state goes back to the phone on the next poll.
        /// </summary>
        internal static void SetPanel(string text)
        {
            try
            {
                var json = new System.Web.Script.Serialization.JavaScriptSerializer { MaxJsonLength = 16 * 1024 * 1024 };
                var d = json.Deserialize<Dictionary<string, object>>(text);
                object o;
                if (d == null || !d.TryGetValue("rotate", out o) || !(o is bool)) { Log.Write("panel setting refused: not {\"rotate\": bool}"); return; }
                using (var web = new WebClient())
                {
                    web.Encoding = Encoding.UTF8;
                    var settings = json.Deserialize<Dictionary<string, object>>(web.DownloadString("http://127.0.0.1:8765/api/settings"));
                    object disp;
                    var display = settings != null && settings.TryGetValue("display", out disp) ? disp as Dictionary<string, object> : null;
                    if (display == null) { Log.Write("panel setting: no display settings"); return; }
                    if (Rotation(settings) != (bool)o)
                    {
                        display["rotationEnabled"] = (bool)o;
                        web.Headers[HttpRequestHeader.ContentType] = "application/json";
                        web.UploadString("http://127.0.0.1:8765/api/settings", "PUT", json.Serialize(settings));
                    }
                }
                Log.Write("auto swipe from the phone: " + ((bool)o ? "on" : "off"));
            }
            catch (WebException e) { Log.Write("auto swipe not taken by the agent: " + e.Message); }
            catch (Exception e) { Log.Write("auto swipe: " + e.Message); }
            finally { _panelChanged = true; _pollNow.Set(); }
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

        /// <summary>
        /// With no link for this long the listener and its SDP record are made again. Turning the laptop's Bluetooth off
        /// and on (or the adapter resetting) drops the SDP record without a word to the listener, which then waits for
        /// ever while the phone's service lookup finds nothing. Making it again is cheap; the phone retries every 15 s at most.
        /// </summary>
        const int ListenAgainMs = 20000;
        /// <summary>Whether the last listener was made again for a missing link: its "listening" line is not logged again.</summary>
        static bool _listenedAgain;

        /// <summary>
        /// Listens for the phone and runs each link. Returns (to be called again) after ListenAgainMs without a link;
        /// throws when the radio can't be used (Bluetooth off).
        /// </summary>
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
                if (!_listenedAgain || err != 0)
                    Log.Write("listening on RFCOMM channel " + local.Port + "; SDP register " + (err == 0 ? "ok" : "error " + err));
                if (err != 0) { _listenedAgain = false; throw new Exception("SDP registration failed (" + err + ")"); }
                try
                {
                    int linkSeen = Environment.TickCount;
                    while (true)
                    {
                        if (!server.Poll(1000000, SelectMode.SelectRead)) // nobody connecting this second
                        {
                            var current = _current;
                            if (current != null && !current.Closed) linkSeen = Environment.TickCount;
                            else if (unchecked(Environment.TickCount - linkSeen) > ListenAgainMs)
                            {
                                if (!_listenedAgain) Log.Write("no link for " + ListenAgainMs / 1000 + " s: listening again every " + ListenAgainMs / 1000 + " s until the phone comes (a Bluetooth off/on loses the SDP record)");
                                _listenedAgain = true;
                                return;
                            }
                            continue;
                        }
                        Socket bt = server.Accept();
                        _listenedAgain = false;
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
