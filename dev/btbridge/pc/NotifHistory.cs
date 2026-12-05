// The panel's Notifications page (dev\notifs-page-tile.html): the notifications that reached the phone, newest first,
// like the desktop's notification centre but without snooze or mute: Windows notifications (Notifications.cs) and the
// AI agents' notes (Claude Code, Codex: the hooks' phone_note_* values). Kept in notif-history.json next to the exe
// (50 at most), pushed as "notif_list" {"items":[{id,src,app,text,at,ic,open}]} and the apps' icons as "notif_icons"
// {key: PNG data URL}, each under 60 KB (the agent's limit; much more in all once stopped every pushed value).
// PhoneBox shortcut notif-clear N (PhoneBoxBtBridge.exe --notif N): 0 clears all, N removes notification N.
using System;
using System.Collections.Generic;
using System.IO;
using System.Linq;
using System.Net;
using System.Text;

namespace PanelBridge
{
    static class NotifHistory
    {
        const int Max = 50, ValueChars = 58000;
        static readonly object Gate = new object();
        static readonly System.Web.Script.Serialization.JavaScriptSerializer Json = new System.Web.Script.Serialization.JavaScriptSerializer { MaxJsonLength = 8 * 1024 * 1024 };
        static List<Dictionary<string, object>> _items;   // newest first: id, src, app, aumid, text, at, ic
        static Dictionary<string, string> _icons;          // icon key -> data URL
        static int _nextId = 1;
        static string Path_ { get { return Path.Combine(AppDomain.CurrentDomain.BaseDirectory, "notif-history.json"); } }

        static void Load()
        {
            if (_items != null) return;
            _items = new List<Dictionary<string, object>>(); _icons = new Dictionary<string, string>();
            try
            {
                var d = Json.Deserialize<Dictionary<string, object>>(File.ReadAllText(Path_, Encoding.UTF8));
                foreach (var o in (System.Collections.IList)d["items"]) _items.Add((Dictionary<string, object>)o);
                foreach (var kv in (Dictionary<string, object>)d["icons"]) _icons[kv.Key] = (string)kv.Value;
                _nextId = Convert.ToInt32(d["next"]);
            }
            catch (Exception) { }
        }

        /// <summary>A notification that reached the phone (any thread). Its text stays out of the log.</summary>
        public static void Add(string src, string app, string aumid, string text, long at, string icon)
        {
            lock (Gate)
            {
                Load();
                string key = (aumid ?? "").Length > 0 ? aumid : app;
                if (icon != null) _icons[key] = icon;
                if (_nextId > 999999) _nextId = 1;
                _items.Insert(0, new Dictionary<string, object> {
                    { "id", _nextId++ }, { "src", src }, { "app", app }, { "aumid", aumid ?? "" },
                    { "text", text.Length > 600 ? text.Substring(0, 599) + "…" : text }, { "at", at }, { "ic", key } });
                if (_items.Count > Max) _items.RemoveRange(Max, _items.Count - Max);
                SaveAndPush();
            }
        }

        /// <summary>From the page: 0 clears all, N removes notification N.</summary>
        public static void Command(int n)
        {
            lock (Gate)
            {
                Load();
                if (n == 0) _items.Clear(); else _items.RemoveAll(i => Convert.ToInt32(i["id"]) == n);
                Log.Write(n == 0 ? "notifications cleared from the panel" : "notification " + n + " dismissed on the panel");
                SaveAndPush();
            }
        }

        /// <summary>Pushes the list again (bridge start).</summary>
        public static void Push() { lock (Gate) { Load(); SaveAndPush(); } }

        static void SaveAndPush()
        {
            // icons only of apps still listed
            var used = new HashSet<string>(_items.Select(i => (string)i["ic"]));
            foreach (var k in _icons.Keys.Where(k => !used.Contains(k)).ToList()) _icons.Remove(k);
            try
            {
                string tmp = Path_ + ".tmp";
                File.WriteAllText(tmp, Json.Serialize(new Dictionary<string, object> { { "items", _items }, { "icons", _icons }, { "next", _nextId } }), Encoding.UTF8);
                if (File.Exists(Path_)) File.Replace(tmp, Path_, null); else File.Move(tmp, Path_);
            }
            catch (Exception e) { Log.Write("notification list: " + e.Message); }

            // the list, newest first, as much as fits in one value; each Windows one says which laptop app opens it
            var list = new List<Dictionary<string, object>>();
            int size = 40;
            foreach (var i in _items)
            {
                var row = new Dictionary<string, object> {
                    { "id", i["id"] }, { "src", i["src"] }, { "app", i["app"] }, { "text", i["text"] }, { "at", i["at"] }, { "ic", i["ic"] },
                    { "open", LaptopApps.IndexOf((string)i["aumid"]) } };
                int len = Json.Serialize(row).Length + 1;
                if (size + len > ValueChars) break;
                list.Add(row); size += len;
            }
            var icons = new Dictionary<string, string>();
            size = 10;
            foreach (var key in list.Select(r => (string)r["ic"]).Distinct())
            {
                string icon;
                if (!_icons.TryGetValue(key, out icon) || size + icon.Length + key.Length + 8 > ValueChars) continue;
                icons[key] = icon; size += icon.Length + key.Length + 8;
            }
            try
            {
                using (var web = new WebClient())
                {
                    web.Encoding = Encoding.UTF8;
                    web.Headers[HttpRequestHeader.ContentType] = "application/json";
                    web.UploadString("http://127.0.0.1:8765/api/push/notif_icons", "POST", Json.Serialize(icons));
                    web.Headers[HttpRequestHeader.ContentType] = "application/json";
                    web.UploadString("http://127.0.0.1:8765/api/push/notif_list", "POST", Json.Serialize(new Dictionary<string, object> { { "items", list } }));
                }
            }
            catch (Exception e) { Log.Write("notification list push: " + e.Message); }
        }
    }
}
