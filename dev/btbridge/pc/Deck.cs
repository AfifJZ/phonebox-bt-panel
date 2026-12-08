// The phone's Deck page: PhoneBox's own shortcuts for its Custom HTML tile (dev\deck-tile.html). C# 5 (.NET Framework csc).
using System;
using System.Collections;
using System.Collections.Generic;
using System.Drawing;
using System.IO;
using System.Linq;
using System.Net;
using System.Text;
using System.Threading;

namespace PanelBridge
{
    /// <summary>
    /// Every 5 s reads PhoneBox's shortcuts (made on the laptop in PhoneBox's settings page, Shortcuts) and, when they
    /// changed, pushes them as "deck_keys" {keys: [{id, deck, label, color, icon, pic}]} for the Deck page. A label
    /// "[Stream] Go live" puts the key in the deck "Stream" with the label "Go live"; a label without "[...]" first
    /// puts it in the deck "Shortcuts" (DefaultDeck). The Deck page shows one deck at a time. The panel's own
    /// shortcuts (the players' media keys, the Notifications and Application pages') are left out. pic is the key's
    /// picture (an uploaded one or the program's icon, GET /api/shortcuts/icon on the agent's local port) as a PNG data
    /// URL of at most 96 px: the tile's sandbox can't load the agent's address. All of it stays under 60 KB (pictures
    /// are dropped from the last keys first). The tile runs a key with phonebox.run(id), after two taps.
    /// </summary>
    static class Deck
    {
        const string DefaultDeck = "Shortcuts";

        static readonly HashSet<string> PanelOwn = new HashSet<string>(StringComparer.Ordinal)
        {
            "media-prev", "media-playpause", "media-next", "media-voldown", "media-volup",
            "notif-clear", "laptop-open", "laptop-pick", "laptop-move", "phone-app", "laptop-icons",
        };

        public static void Start()
        {
            var t = new Thread(Loop); t.IsBackground = true; t.Start();
        }

        static void Loop()
        {
            var json = new System.Web.Script.Serialization.JavaScriptSerializer { MaxJsonLength = 16 * 1024 * 1024 };
            string last = null, lastError = null;
            while (true)
            {
                try
                {
                    using (var web = new WebClient())
                    {
                        web.Encoding = Encoding.UTF8;
                        var settings = json.Deserialize<Dictionary<string, object>>(web.DownloadString("http://127.0.0.1:8765/api/settings"));
                        object v;
                        var all = settings != null && settings.TryGetValue("shortcuts", out v) ? v as ArrayList : null;
                        var mine = new List<Dictionary<string, object>>();
                        if (all != null)
                            foreach (var o in all)
                            {
                                var s = o as Dictionary<string, object>;
                                object id;
                                if (s != null && s.TryGetValue("id", out id) && id is string && !PanelOwn.Contains((string)id)) mine.Add(s);
                            }
                        // built afresh each time, pictures included: an uploaded picture changes nothing in the settings
                        string body = Body(json, mine);
                        if (body != last)
                        {
                            web.Headers[HttpRequestHeader.ContentType] = "application/json";
                            web.UploadString("http://127.0.0.1:8765/api/push/deck_keys", "POST", body);
                            last = body;
                            Log.Write("deck keys pushed: " + mine.Count + " keys, " + body.Length / 1024 + " KB");
                        }
                    }
                    lastError = null;
                }
                catch (Exception e) { if (e.Message != lastError) { Log.Write("deck: " + e.Message); lastError = e.Message; } }
                Thread.Sleep(5000);
            }
        }

        /// <summary>The pushed value: the keys with their decks, labels and pictures, under 60 KB.</summary>
        static string Body(System.Web.Script.Serialization.JavaScriptSerializer json, List<Dictionary<string, object>> shortcuts)
        {
            var keys = new List<Dictionary<string, object>>();
            foreach (var s in shortcuts)
            {
                string id = (string)s["id"];
                var key = new Dictionary<string, object>();
                key["id"] = id;
                string deck, label;
                SplitLabel(Text(s, "label"), out deck, out label);
                key["deck"] = deck;
                key["label"] = label;
                key["color"] = Text(s, "color");
                key["icon"] = Text(s, "icon");
                string pic = Picture(id);
                if (pic != null) key["pic"] = pic;
                keys.Add(key);
            }
            string body = json.Serialize(new Dictionary<string, object> { { "keys", keys } });
            for (int i = keys.Count - 1; i >= 0 && Encoding.UTF8.GetByteCount(body) > 60000; i--)
            {
                keys[i].Remove("pic");
                body = json.Serialize(new Dictionary<string, object> { { "keys", keys } });
            }
            return body;
        }

        /// <summary>"[Stream] Go live" -> deck "Stream", label "Go live"; any other label -> deck DefaultDeck, label as it is.</summary>
        static void SplitLabel(string text, out string deck, out string label)
        {
            deck = DefaultDeck; label = text;
            var t = text.TrimStart();
            int close = t.StartsWith("[", StringComparison.Ordinal) ? t.IndexOf(']') : -1;
            if (close < 2) return; // no "[name]" first (or an empty one)
            string name = t.Substring(1, close - 1).Trim();
            if (name.Length == 0 || name.Length > 24) return;
            deck = name;
            label = t.Substring(close + 1).Trim();
        }

        static string Text(Dictionary<string, object> s, string key)
        {
            object v;
            return s.TryGetValue(key, out v) && v is string ? (string)v : "";
        }

        /// <summary>The key's picture (uploaded, or the program's icon) as a PNG data URL of at most 96 px, or null.</summary>
        static string Picture(string id)
        {
            try
            {
                using (var web = new WebClient())
                {
                    byte[] bytes = web.DownloadData("http://127.0.0.1:8765/api/shortcuts/icon?id=" + Uri.EscapeDataString(id));
                    using (var input = new MemoryStream(bytes))
                    using (var src = Image.FromStream(input)) // PNG and the like; an SVG or WEBP picture is left out
                    {
                        double scale = Math.Min(1.0, 96.0 / Math.Max(src.Width, src.Height));
                        int w = Math.Max(1, (int)Math.Round(src.Width * scale)), h = Math.Max(1, (int)Math.Round(src.Height * scale));
                        using (var bmp = new Bitmap(w, h))
                        {
                            using (var g = Graphics.FromImage(bmp))
                            {
                                g.InterpolationMode = System.Drawing.Drawing2D.InterpolationMode.HighQualityBicubic;
                                g.DrawImage(src, 0, 0, w, h);
                            }
                            return LaptopApps.DataUrl(bmp);
                        }
                    }
                }
            }
            catch (Exception) { return null; } // no picture (404), or one System.Drawing can't read
        }
    }
}
