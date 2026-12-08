// The Phone page's "Laptop" side (dev\phone-page-tile.html, a PhoneBox Custom HTML widget): the PC's Start menu apps
// with their own icons, the ones chosen to show, and the commands PhoneBox's shortcuts run on a tap:
//   PhoneBoxBtBridge.exe --open N    opens laptop app N (its index in the pushed list)
//   PhoneBoxBtBridge.exe --pick N    shows or hides laptop app N on the phone (the phone's Choose mode)
//   PhoneBoxBtBridge.exe --move N    N = F*1000+T: the shown app at place F moves to place T (the phone's Arrange mode)
//   PhoneBoxBtBridge.exe --phone-app N  opens phone app N (0 Panel settings, the only one) through the running bridge's link
//   PhoneBoxBtBridge.exe --icons L   the phone's Choose mode shows letter L (1 A .. 26 Z, 27 others; 0 done): the
//                                    icons of that letter's apps are pushed as "laptop_icons_pick" (and "_pick2")
//                                    for 3 minutes; the phone asks for every letter in turn while choosing
//   PhoneBoxBtBridge.exe --notif N   the Notifications page: 0 clears all, N removes notification N (NotifHistory.cs)
//   PhoneBoxBtBridge.exe --choose    a window on the PC to choose the apps (Start menu: "Panel laptop apps")
// PhoneBox passes N as the last argument (a shortcut whose value has a range). The running bridge keeps the list in
// laptop-apps.json, the chosen apps (their AppIDs) in laptop-chosen.json, both next to the exe, and pushes
// "laptop_apps" to the agent: {"apps":[name...],"shown":[index...],"chunks":K}, and the icons of the shown apps only
// (PNG data URLs) in "laptop_icons_0".."laptop_icons_K-1" as {"idx":[index...],"i":[icon...]}: the agent takes at most
// 64 KB a pushed value, and pushed values of some 500 KB in all stopped every pushed value reaching the phone (cover,
// battery), so the icons are kept to the shown apps and IconBudget in all; the phone draws a letter for the others.
// Commands from other
// processes reach it on the named pipe \\.\pipe\PhoneBoxBtBridge ("reload", "phone N"); only this user may write it.
using System;
using System.Collections.Generic;
using System.Diagnostics;
using System.Drawing;
using System.Drawing.Imaging;
using System.IO;
using System.IO.Pipes;
using System.Linq;
using System.Net;
using System.Runtime.InteropServices;
using System.Text;
using System.Text.RegularExpressions;
using System.Threading;
using System.Windows.Forms;

namespace PanelBridge
{
    sealed class LaptopApp
    {
        public string Name, Id; // Id: the AppUserModelID (shell:AppsFolder\Id), or a full path
    }

    static class LaptopApps
    {
        const string PipeName = "PhoneBoxBtBridge";
        const int IconPx = 48, ChunkChars = 60000, IconBudget = 150000;
        static readonly AutoResetEvent Reload = new AutoResetEvent(false);
        static volatile int _pickLetter; // the letter the phone's Choose mode shows (LetterCode), 0 none
        static DateTime _pickUntil;
        // Start menu entries that are not apps to open: documents, links, tools of other apps, duplicate variants
        static readonly HashSet<string> Skip = new HashSet<string>(StringComparer.OrdinalIgnoreCase) {
            "Git FAQs (Frequently Asked Questions)", "What is new in the latest version", "User Guide",
            "Install Additional Tools for Node.js", "Keutamaan Bahasa Office", "Log Telemetri untuk Office",
            "Power Automate Troubleshooter", "VLC media player - reset preferences and cache files", "VLC media player skinned",
            "Skype for Business Recording Manager", "Windows PowerShell (x86)", "Windows PowerShell ISE 5.1 (x86)",
            "ODBC Data Sources (32-bit)", "AMD Bug Report Tool", "Spreadsheet Compare", "PhoneBox" };
        static readonly Regex SkipWords = new Regex("uninstall|readme|release notes|license|documentation|website|on the web|changelog", RegexOptions.IgnoreCase);

        static string Dir { get { return AppDomain.CurrentDomain.BaseDirectory; } }
        static string ListPath { get { return Path.Combine(Dir, "laptop-apps.json"); } }
        static string ChosenPath { get { return Path.Combine(Dir, "laptop-chosen.json"); } }

        // ------------------------------------------------------------------ commands from PhoneBox's shortcuts

        /// <summary>Handles --open / --pick / --phone-app / --choose; false for any other command line.</summary>
        public static bool Command(string[] args)
        {
            if (args.Length == 0) return false;
            string cmd = args[0];
            if (cmd == "--choose") { Choose(); return true; }
            if (cmd != "--open" && cmd != "--pick" && cmd != "--move" && cmd != "--phone-app" && cmd != "--icons" && cmd != "--notif") return false;
            int n;
            if (args.Length < 2 || !int.TryParse(args[args.Length - 1], out n) || n < 0) { Log.Write(cmd + ": no number"); return true; }
            try
            {
                if (cmd == "--phone-app") { if (n == 0) Send("phone 0"); return true; }
                if (cmd == "--icons") { if (n <= 27) Send("icons " + n); return true; }
                if (cmd == "--notif") { if (n <= 999999) Send("notif " + n); return true; }
                if (cmd == "--move") { Move(n / 1000, n % 1000); return true; }
                var apps = ReadList();
                if (n >= apps.Count) { Log.Write(cmd + " " + n + ": no such app"); return true; }
                var app = apps[n];
                if (cmd == "--open") { Open(app); Log.Write("laptop app opened from the phone: " + app.Name); return true; }
                var chosen = ReadChosen();
                if (!chosen.Remove(app.Id)) chosen.Add(app.Id);
                WriteChosen(chosen);
                Log.Write("laptop app " + (chosen.Contains(app.Id) ? "shown" : "hidden") + " from the phone: " + app.Name);
                Send("reload");
            }
            catch (Exception e) { Log.Write(cmd + ": " + e.Message); }
            return true;
        }

        /// <summary>
        /// The shown app at place [from] (of the order the phone shows, laptop-chosen.json's) moves to place [to]; the
        /// apps from there on move one place on. Places past the end are ignored.
        /// </summary>
        static void Move(int from, int to)
        {
            var apps = ReadList();
            var ids = new HashSet<string>(apps.Select(a => a.Id));
            var chosen = ReadChosen().Where(ids.Contains).Distinct().ToList(); // the shown ones, as the phone counts them
            if (from >= chosen.Count || to >= chosen.Count || from == to) { Log.Write("--move " + from + " " + to + ": no such place"); return; }
            string id = chosen[from];
            chosen.RemoveAt(from);
            chosen.Insert(to, id);
            WriteChosen(chosen);
            Log.Write("laptop app moved from the phone: " + apps.First(a => a.Id == id).Name + " to place " + (to + 1));
            Send("reload");
        }

        static void Open(LaptopApp app)
        {
            var info = Regex.IsMatch(app.Id, @"^[A-Za-z]:\\")
                ? new ProcessStartInfo(app.Id) { UseShellExecute = true, WorkingDirectory = Path.GetDirectoryName(app.Id) }
                : new ProcessStartInfo("shell:AppsFolder\\" + app.Id) { UseShellExecute = true };
            Process.Start(info);
        }

        /// <summary>A command for the running bridge, on its pipe; nothing when it is not running.</summary>
        static void Send(string line)
        {
            try
            {
                using (var pipe = new NamedPipeClientStream(".", PipeName, PipeDirection.Out))
                {
                    pipe.Connect(2000);
                    byte[] b = Encoding.UTF8.GetBytes(line + "\n");
                    pipe.Write(b, 0, b.Length);
                }
            }
            catch (Exception e) { Log.Write("bridge not reached (" + line + "): " + e.Message); }
        }

        // ------------------------------------------------------------------ the running bridge

        /// <summary>Starts the list keeper and the pipe server (the running bridge only).</summary>
        public static void Start(Func<Link> link)
        {
            var keeper = new Thread(Keep); keeper.IsBackground = true; keeper.SetApartmentState(ApartmentState.STA); keeper.Start();
            var server = new Thread(() => Serve(link)); server.IsBackground = true; server.Start();
        }

        static void Serve(Func<Link> link)
        {
            while (true)
            {
                try
                {
                    using (var pipe = new NamedPipeServerStream(PipeName, PipeDirection.In, 1))
                    {
                        pipe.WaitForConnection();
                        string line;
                        using (var reader = new StreamReader(pipe, Encoding.UTF8)) line = (reader.ReadLine() ?? "").Trim();
                        int letter;
                        if (line == "reload") Reload.Set();
                        else if (line.StartsWith("icons ") && int.TryParse(line.Substring(6), out letter) && letter >= 0 && letter <= 27)
                        {
                            _pickLetter = letter; _pickUntil = DateTime.UtcNow.AddMinutes(3);
                            Reload.Set();
                        }
                        else if (line.StartsWith("notif ") && int.TryParse(line.Substring(6), out letter) && letter >= 0 && letter <= 999999)
                            NotifHistory.Command(letter);
                        else if (line == "phone 0")
                        {
                            var l = link();
                            string app = "settings";
                            if (l != null && !l.Closed && l.SendOpenApp("{\"app\":\"" + app + "\"}")) Log.Write("phone app opened from the phone page: " + app);
                            else Log.Write("phone app " + app + ": no link");
                        }
                    }
                }
                catch (Exception e) { Log.Write("pipe: " + e.Message); Thread.Sleep(1000); }
            }
        }

        /// <summary>
        /// Every 10 minutes, and at once after a pick: reads the Start menu apps (new ones get their icon), keeps the list
        /// in laptop-apps.json and pushes "laptop_apps" when it or the chosen apps changed, with the shown apps' icons
        /// (at most IconBudget characters in all); only what changed is pushed again.
        /// </summary>
        static void Keep()
        {
            var icons = new Dictionary<string, string>();
            var pushed = new Dictionary<string, string>(); // key -> what was pushed under it
            string lastError = null;
            var json = new System.Web.Script.Serialization.JavaScriptSerializer { MaxJsonLength = 32 * 1024 * 1024 };
            while (true)
            {
                try
                {
                    var apps = StartApps();
                    foreach (var a in apps) if (!icons.ContainsKey(a.Id)) icons[a.Id] = Icon(a.Id, IconPx);
                    File.WriteAllText(ListPath, json.Serialize(apps.Select(a => new Dictionary<string, object> { { "n", a.Name }, { "id", a.Id } }).ToList()), Encoding.UTF8);
                    if (!File.Exists(ChosenPath)) WriteChosen(apps.Where(a => a.Name == "Brave").Select(a => a.Id).ToList());
                    var chosen = new HashSet<string>(ReadChosen());

                    // the shown apps' icons, in chunks of at most ChunkChars, IconBudget in all
                    var values = new Dictionary<string, string>();
                    // in the chosen list's order (the phone's Arrange mode sets it)
                    var where = new Dictionary<string, int>();
                    for (int i = apps.Count - 1; i >= 0; i--) where[apps[i].Id] = i; // the first, should an id come twice
                    var shownIdx = ReadChosen().Where(where.ContainsKey).Select(id => where[id]).Distinct().ToList();
                    int k = 0, total = 0;
                    var idx = new List<int>(); var part = new List<string>(); int size = 0;
                    Action flush = () =>
                    {
                        if (idx.Count == 0) return;
                        values["laptop_icons_" + k++] = json.Serialize(new Dictionary<string, object> { { "idx", idx.ToList() }, { "i", part.ToList() } });
                        idx.Clear(); part.Clear(); size = 0;
                    };
                    foreach (int i in shownIdx)
                    {
                        string icon = icons[apps[i].Id];
                        if (string.IsNullOrEmpty(icon) || icon.Length + 30 > ChunkChars) continue;
                        if (total + icon.Length > IconBudget) break; // the rest get a letter on the phone
                        if (size + icon.Length + 8 > ChunkChars) flush();
                        idx.Add(i); part.Add(icon); size += icon.Length + 8; total += icon.Length;
                    }
                    flush();
                    // Choose mode on the phone: the icons of the letter it asks for, for a while (two values of under 60 KB)
                    int pick = _pickLetter;
                    if (pick > 0 && DateTime.UtcNow < _pickUntil)
                    {
                        var pIdx = new[] { new List<int>(), new List<int>() }; var pIcons = new[] { new List<string>(), new List<string>() };
                        int half = 0, pSize = 0;
                        for (int i = 0; i < apps.Count && half < 2; i++)
                        {
                            if (LetterCode(apps[i].Name) != pick) continue;
                            string icon = icons[apps[i].Id];
                            if (string.IsNullOrEmpty(icon)) continue;
                            if (pSize + icon.Length + 8 > ChunkChars) { if (++half > 1) break; pSize = 0; }
                            pIdx[half].Add(i); pIcons[half].Add(icon); pSize += icon.Length + 8;
                        }
                        values["laptop_icons_pick"] = json.Serialize(new Dictionary<string, object> { { "letter", pick }, { "idx", pIdx[0] }, { "i", pIcons[0] } });
                        if (pIdx[1].Count > 0) values["laptop_icons_pick2"] = json.Serialize(new Dictionary<string, object> { { "letter", pick }, { "idx", pIdx[1] }, { "i", pIcons[1] } });
                    }
                    values["laptop_apps"] = json.Serialize(new Dictionary<string, object> {
                        { "apps", apps.Select(a => a.Name).ToList() },
                        { "shown", shownIdx },
                        { "chunks", k } });

                    int sent = 0;
                    using (var web = new WebClient())
                    {
                        web.Encoding = Encoding.UTF8;
                        // icons first, so the list never points at icons not there yet; the list last
                        foreach (var key in values.Keys.OrderBy(x => x == "laptop_apps" ? 1 : 0).ThenBy(x => x, StringComparer.Ordinal).ToList())
                        {
                            string old;
                            if (pushed.TryGetValue(key, out old) && old == values[key]) continue;
                            web.Headers[HttpRequestHeader.ContentType] = "application/json";
                            web.UploadString("http://127.0.0.1:8765/api/push/" + key, "POST", values[key]);
                            pushed[key] = values[key];
                            sent += values[key].Length;
                        }
                        foreach (var key in pushed.Keys.Where(x => !values.ContainsKey(x)).ToList())
                        {
                            try { web.UploadString("http://127.0.0.1:8765/api/push/" + key, "DELETE", ""); } catch (WebException) { }
                            pushed.Remove(key);
                        }
                    }
                    if (sent > 0) Log.Write("laptop apps pushed: " + apps.Count + " apps, " + chosen.Count + " shown, " + k + " icon parts, " + sent / 1024 + " KB sent");
                    lastError = null;
                }
                catch (Exception e) { if (e.Message != lastError) { Log.Write("laptop apps: " + e.Message); lastError = e.Message; } }
                int wait = lastError == null ? 10 * 60 * 1000 : 30 * 1000;
                if (_pickLetter > 0) wait = Math.Max(1000, Math.Min(wait, (int)(_pickUntil - DateTime.UtcNow).TotalMilliseconds + 500));
                Reload.WaitOne(wait);
                if (_pickLetter > 0 && DateTime.UtcNow >= _pickUntil) _pickLetter = 0; // Choose mode left open: its icons go
            }
        }

        // ------------------------------------------------------------------ the list, the chosen apps, the icons

        /// <summary>The Start menu's apps (as Get-StartApps lists them), sorted by name, without the skipped entries.</summary>
        static List<LaptopApp> StartApps()
        {
            var found = new List<LaptopApp>();
            Type t = Type.GetTypeFromProgID("Shell.Application");
            object shell = Activator.CreateInstance(t);
            try
            {
                dynamic folder = ((dynamic)shell).NameSpace("shell:::{4234d49b-0245-4df3-b780-3893943456e1}");
                foreach (dynamic item in folder.Items())
                {
                    string name = ((string)item.Name ?? "").Trim(), id = ((string)item.Path ?? "").Trim();
                    if (name.Length == 0 || id.Length == 0 || Skip.Contains(name) || SkipWords.IsMatch(name) || id.StartsWith("http", StringComparison.OrdinalIgnoreCase)) continue;
                    found.Add(new LaptopApp { Name = name, Id = id });
                }
            }
            finally { Marshal.FinalReleaseComObject(shell); }
            // the same name twice (an app and a browser's web app of it): the web one says so
            var counts = found.GroupBy(a => a.Name).ToDictionary(g => g.Key, g => g.Count());
            foreach (var a in found) if (counts[a.Name] > 1 && a.Id.Contains("._crx_")) a.Name += " (web)";
            return found.OrderBy(a => a.Name, StringComparer.CurrentCultureIgnoreCase).ThenBy(a => a.Id, StringComparer.Ordinal).ToList();
        }

        /// <summary>An app's letter for the phone's Choose mode: 1 A .. 26 Z, 27 anything else.</summary>
        public static int LetterCode(string name)
        {
            char c = name.Length > 0 ? char.ToUpperInvariant(name[0]) : '#';
            return c >= 'A' && c <= 'Z' ? c - 'A' + 1 : 27;
        }

        static List<LaptopApp> _cached; static DateTime _cachedAt;
        static List<LaptopApp> Cached()
        {
            try
            {
                var t = File.GetLastWriteTimeUtc(ListPath);
                if (_cached == null || t != _cachedAt) { _cached = ReadList(); _cachedAt = t; }
            }
            catch (Exception) { if (_cached == null) _cached = new List<LaptopApp>(); }
            return _cached;
        }

        /// <summary>A Windows app's index in the pushed list (what laptop-open takes), or -1.</summary>
        public static int IndexOf(string aumid)
        {
            if (string.IsNullOrEmpty(aumid)) return -1;
            var list = Cached();
            return list.FindIndex(a => string.Equals(a.Id, aumid, StringComparison.OrdinalIgnoreCase));
        }

        /// <summary>The AppID of the Start menu app with this name, or null.</summary>
        public static string FindId(string name)
        {
            var a = Cached().FirstOrDefault(x => string.Equals(x.Name, name, StringComparison.OrdinalIgnoreCase));
            return a == null ? null : a.Id;
        }

        static List<LaptopApp> ReadList()
        {
            var json = new System.Web.Script.Serialization.JavaScriptSerializer { MaxJsonLength = 32 * 1024 * 1024 };
            var list = json.Deserialize<List<Dictionary<string, object>>>(File.ReadAllText(ListPath, Encoding.UTF8));
            return list.Select(d => new LaptopApp { Name = (string)d["n"], Id = (string)d["id"] }).ToList();
        }

        static List<string> ReadChosen()
        {
            try { return new System.Web.Script.Serialization.JavaScriptSerializer().Deserialize<List<string>>(File.ReadAllText(ChosenPath, Encoding.UTF8)) ?? new List<string>(); }
            catch (Exception) { return new List<string>(); }
        }

        static void WriteChosen(List<string> chosen)
        {
            string tmp = ChosenPath + ".tmp";
            File.WriteAllText(tmp, new System.Web.Script.Serialization.JavaScriptSerializer().Serialize(chosen), Encoding.UTF8);
            if (File.Exists(ChosenPath)) File.Replace(tmp, ChosenPath, null); else File.Move(tmp, ChosenPath);
        }

        [ComImport, Guid("bcc18b79-ba16-442f-80c4-8a59c30c463b"), InterfaceType(ComInterfaceType.InterfaceIsIUnknown)]
        interface IShellItemImageFactory { [PreserveSig] int GetImage(SIZE size, int flags, out IntPtr bitmap); }
        [StructLayout(LayoutKind.Sequential)] struct SIZE { public int cx, cy; }
        [StructLayout(LayoutKind.Sequential)] struct BITMAP { public int bmType, bmWidth, bmHeight, bmWidthBytes; public ushort bmPlanes, bmBitsPixel; public IntPtr bmBits; }
        [DllImport("shell32.dll", CharSet = CharSet.Unicode, PreserveSig = false)]
        static extern void SHCreateItemFromParsingName(string path, IntPtr bindContext, [MarshalAs(UnmanagedType.LPStruct)] Guid riid, out IShellItemImageFactory item);
        [DllImport("gdi32.dll")] static extern int GetObject(IntPtr h, int size, ref BITMAP bm);
        [DllImport("gdi32.dll")] static extern bool DeleteObject(IntPtr h);

        /// <summary>An app's own icon from the Windows shell, as a PNG data URL ([px] square), or null.</summary>
        static string Icon(string id, int px)
        {
            using (var bmp = IconBitmap(id, px))
            {
                return bmp == null ? null : DataUrl(bmp);
            }
        }

        public static string DataUrl(Bitmap bmp)
        {
            using (var ms = new MemoryStream()) { bmp.Save(ms, ImageFormat.Png); return "data:image/png;base64," + Convert.ToBase64String(ms.ToArray()); }
        }

        public static Bitmap IconBitmap(string id, int px)
        {
            IntPtr h = IntPtr.Zero;
            try
            {
                IShellItemImageFactory item;
                SHCreateItemFromParsingName("shell:AppsFolder\\" + id, IntPtr.Zero, typeof(IShellItemImageFactory).GUID, out item);
                const int ICONONLY = 0x4;
                if (item.GetImage(new SIZE { cx = px, cy = px }, ICONONLY, out h) != 0 || h == IntPtr.Zero) return null;
                var bm = new BITMAP();
                GetObject(h, Marshal.SizeOf(typeof(BITMAP)), ref bm);
                if (bm.bmBits == IntPtr.Zero || bm.bmBitsPixel != 32) return null;
                // a 32-bit DIB section with premultiplied alpha, bottom row first
                using (var view = new Bitmap(bm.bmWidth, bm.bmHeight, bm.bmWidthBytes, PixelFormat.Format32bppPArgb, bm.bmBits))
                {
                    var copy = new Bitmap(px, px, PixelFormat.Format32bppArgb);
                    using (var g = Graphics.FromImage(copy))
                    {
                        g.InterpolationMode = System.Drawing.Drawing2D.InterpolationMode.HighQualityBicubic;
                        g.DrawImage(view, 0, 0, px, px);
                    }
                    copy.RotateFlip(RotateFlipType.RotateNoneFlipY);
                    return copy;
                }
            }
            catch (Exception) { return null; }
            finally { if (h != IntPtr.Zero) DeleteObject(h); }
        }

        // ------------------------------------------------------------------ the chooser window on the PC

        static void Choose()
        {
            List<LaptopApp> apps;
            try { apps = ReadList(); }
            catch (Exception) { MessageBox.Show("The bridge has not listed the apps yet: start it, wait a minute, try again.", "Panel laptop apps"); return; }
            var chosen = new HashSet<string>(ReadChosen());
            Application.EnableVisualStyles();
            var form = new Form { Text = "Panel laptop apps: shown on the phone", Width = 760, Height = 620, StartPosition = FormStartPosition.CenterScreen, Font = new Font("Segoe UI", 10f) };
            var top = new Panel { Dock = DockStyle.Top, Height = 44, Padding = new Padding(10, 10, 10, 4) };
            var search = new TextBox { Dock = DockStyle.Fill };
            var count = new Label { Dock = DockStyle.Right, Width = 140, TextAlign = ContentAlignment.MiddleRight };
            top.Controls.Add(search); top.Controls.Add(count);
            var list = new FlowLayoutPanel { Dock = DockStyle.Fill, AutoScroll = true, Padding = new Padding(8) };
            var bottom = new FlowLayoutPanel { Dock = DockStyle.Bottom, Height = 48, FlowDirection = FlowDirection.RightToLeft, Padding = new Padding(8) };
            var save = new Button { Text = "Save", Width = 100, Height = 30 };
            var cancel = new Button { Text = "Cancel", Width = 100, Height = 30 };
            bottom.Controls.Add(save); bottom.Controls.Add(cancel);
            var boxes = new List<CheckBox>();
            Action counted = () => count.Text = boxes.Count(b => b.Checked) + " shown";
            foreach (var a in apps)
            {
                var box = new CheckBox { Text = a.Name, Tag = a.Id, Checked = chosen.Contains(a.Id), Width = 228, Height = 40, AutoEllipsis = true,
                    TextImageRelation = TextImageRelation.ImageBeforeText, ImageAlign = ContentAlignment.MiddleLeft, TextAlign = ContentAlignment.MiddleLeft };
                box.Image = IconBitmap(a.Id, 28);
                box.CheckedChanged += (s, e) => counted();
                boxes.Add(box);
                list.Controls.Add(box);
            }
            counted();
            search.TextChanged += (s, e) =>
            {
                list.SuspendLayout();
                foreach (var b in boxes) b.Visible = b.Text.IndexOf(search.Text, StringComparison.CurrentCultureIgnoreCase) >= 0;
                list.ResumeLayout();
            };
            cancel.Click += (s, e) => form.Close();
            save.Click += (s, e) =>
            {
                // the order arranged on the phone stays; newly ticked apps go last
                var ticked = new HashSet<string>(boxes.Where(b => b.Checked).Select(b => (string)b.Tag));
                var order = ReadChosen().Where(ticked.Contains).ToList();
                order.AddRange(boxes.Where(b => b.Checked).Select(b => (string)b.Tag).Where(id => !order.Contains(id)));
                WriteChosen(order);
                Send("reload");
                form.Close();
            };
            form.Controls.Add(list); form.Controls.Add(top); form.Controls.Add(bottom);
            Application.Run(form);
        }
    }
}
