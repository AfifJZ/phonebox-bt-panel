// Windows notifications on the phone panel while the phone is linked: every 1.5 s the bridge reads the toasts in
// Windows' notification centre (UserNotificationListener; Windows answers "Allowed" for this desktop app), sends each
// new one to the phone as a note card (NOTE frame, source "windows": the app's name and own icon, the toast's text).
// It only reads: nothing on the laptop is changed or removed (the user's choice), so the laptop shows its
// notifications as always; the panel is for when the screen is busy, e.g. a full-screen game, where Windows' own
// "when playing a game" Do not disturb rule (if the user has it on) keeps the banners back. When the link is down
// nothing is read. Toasts of apps whose news already reaches the
// phone (Claude, Codex: the agent hooks' note cards) are left alone, so nothing comes twice.
using System;
using System.Collections.Generic;
using System.Linq;
using System.Threading;
using Windows.Foundation;
using Windows.UI.Notifications;
using Windows.UI.Notifications.Management;

namespace PanelBridge
{
    static class Notifications
    {
        static readonly HashSet<string> SkipApps = new HashSet<string>(StringComparer.OrdinalIgnoreCase) { "Claude", "ChatGPT", "Codex" };

        public static void Start(Func<Link> link)
        {
            var t = new Thread(() => Run(link)); t.IsBackground = true; t.Start();
        }

        static void Run(Func<Link> link)
        {
            var json = new System.Web.Script.Serialization.JavaScriptSerializer { MaxJsonLength = 4 * 1024 * 1024 };
            var seen = new HashSet<uint>();
            Link forLink = null;
            string lastError = null;
            UserNotificationListener listener = null;
            while (true)
            {
                try
                {
                    var l = link();
                    if (l == null || l.Closed) forLink = null;
                    else
                    {
                        if (listener == null)
                        {
                            listener = UserNotificationListener.Current;
                            var access = listener.GetAccessStatus();
                            if (access != UserNotificationListenerAccessStatus.Allowed) throw new Exception("Windows does not allow reading notifications: " + access);
                        }
                        var toasts = Await(listener.GetNotificationsAsync(NotificationKinds.Toast));
                        if (forLink != l)
                        {
                            // newly linked: what is already there stays on the PC; only new toasts go to the phone
                            seen = new HashSet<uint>(toasts.Select(n => n.Id));
                            forLink = l;
                        }
                        foreach (var n in toasts.OrderBy(n => n.CreationTime))
                        {
                            if (!seen.Add(n.Id)) continue;
                            string app = "", aumid = "";
                            try { app = n.AppInfo.DisplayInfo.DisplayName; aumid = n.AppInfo.AppUserModelId; } catch (Exception) { }
                            if (SkipApps.Contains(app)) continue;
                            var binding = n.Notification.Visual.GetBinding(KnownNotificationBindings.ToastGeneric);
                            var texts = binding == null ? new List<string>() : binding.GetTextElements().Select(t => t.Text).Where(t => !string.IsNullOrWhiteSpace(t)).ToList();
                            if (texts.Count == 0) continue;
                            string text = string.Join("\n", texts);
                            if (text.Length > 3000) text = text.Substring(0, 2999) + "…";
                            string icon = null;
                            if (aumid.Length > 0) using (var bmp = LaptopApps.IconBitmap(aumid, 48)) if (bmp != null) icon = LaptopApps.DataUrl(bmp);
                            var note = new Dictionary<string, object> {
                                { "source", "windows" }, { "kind", "info" }, { "app", app.Length > 0 ? app : "Laptop" },
                                { "session", "" }, { "sessionId", "win:" + (aumid.Length > 0 ? aumid : app) }, { "text", text },
                                { "at", n.CreationTime.ToUnixTimeMilliseconds() } };
                            if (icon != null) note["icon"] = icon;
                            if (!l.SendNote(json.Serialize(note))) continue;
                            Log.Write("windows notification sent to the phone: " + app); // never its text
                            NotifHistory.Add("windows", app.Length > 0 ? app : "Laptop", aumid, text, n.CreationTime.ToUnixTimeMilliseconds(), icon);
                        }
                        seen.IntersectWith(toasts.Select(n => n.Id)); // the ids Windows still holds: keeps the set small
                    }
                    lastError = null;
                }
                catch (Exception e)
                {
                    string m = e is AggregateException && e.InnerException != null ? e.InnerException.Message : e.Message;
                    if (m != lastError) { Log.Write("windows notifications: " + m); lastError = m; }
                }
                Thread.Sleep(1500);
            }
        }

        /// <summary>A WinRT operation's result, waited for here (System.Runtime.WindowsRuntime's AsTask needs the SDK's Windows.winmd).</summary>
        static T Await<T>(IAsyncOperation<T> op)
        {
            var until = DateTime.UtcNow.AddSeconds(10);
            while (op.Status == AsyncStatus.Started)
            {
                if (DateTime.UtcNow > until) { op.Cancel(); throw new TimeoutException("Windows did not answer"); }
                Thread.Sleep(20);
            }
            if (op.Status != AsyncStatus.Completed) throw op.ErrorCode ?? new Exception("Windows: " + op.Status);
            return op.GetResults();
        }
    }
}
