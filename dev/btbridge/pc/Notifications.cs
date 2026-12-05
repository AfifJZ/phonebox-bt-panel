// Windows notifications go to the phone panel instead of the desktop while the phone is linked: every 1.5 s the bridge
// reads the toasts in Windows' notification centre (UserNotificationListener; Windows answers "Allowed" for this
// desktop app), sends each new one to the phone as a note card (NOTE frame, source "windows": the app's name and own
// icon, the toast's text), then removes it from Windows' notification centre, and keeps Windows' Do not disturb on
// (alarms only, so not even priority apps pop up) so the desktop shows nothing: the panel only. When the link drops, Do not disturb goes back off, only if the bridge turned
// it on (a file next to the exe remembers that across restarts). Toasts of apps whose news already reaches the phone
// (Claude, Codex: the agent hooks' note cards) are left out, so nothing comes twice.
using System;
using System.Collections.Generic;
using System.IO;
using System.Linq;
using System.Runtime.InteropServices;
using System.Threading;
using Windows.Foundation;
using Windows.UI.Notifications;
using Windows.UI.Notifications.Management;

namespace PanelBridge
{
    static class Notifications
    {
        static readonly HashSet<string> SkipApps = new HashSet<string>(StringComparer.OrdinalIgnoreCase) { "Claude", "ChatGPT", "Codex" };
        static string MarkPath { get { return Path.Combine(AppDomain.CurrentDomain.BaseDirectory, "dnd-by-bridge"); } }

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
            if (File.Exists(MarkPath)) Quiet(false); // left on by a bridge that stopped while linked
            while (true)
            {
                try
                {
                    var l = link();
                    bool up = l != null && !l.Closed;
                    if (!up)
                    {
                        if (forLink != null) { forLink = null; Quiet(false); }
                    }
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
                            Quiet(true);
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
                            try { listener.RemoveNotification(n.Id); } catch (Exception) { } // on the panel only
                        }
                        // the ids Windows still holds: keeps the set small
                        seen.IntersectWith(toasts.Select(n => n.Id));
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

        // Windows' Do not disturb: the shell's quiet hours profile (WNF_SHEL_QUIETHOURS_ACTIVE_PROFILE_CHANGED;
        // 0 off, 1 priority only, 2 alarms only), which Settings and the notification centre show as Do not disturb.
        const ulong QuietHours = 0x0D83063EA3BF1C75;
        [DllImport("ntdll.dll")] static extern int NtUpdateWnfStateData(ref ulong name, byte[] buffer, int length, IntPtr type, IntPtr scope, uint matchingStamp, int checkStamp);
        [DllImport("ntdll.dll")] static extern int NtQueryWnfStateData(ref ulong name, IntPtr type, IntPtr scope, out uint stamp, byte[] buffer, ref int size);

        static int Profile()
        {
            ulong name = QuietHours; uint stamp; byte[] b = new byte[16]; int size = b.Length;
            return NtQueryWnfStateData(ref name, IntPtr.Zero, IntPtr.Zero, out stamp, b, ref size) == 0 && size >= 4 ? BitConverter.ToInt32(b, 0) : -1;
        }

        static void SetProfile(int value)
        {
            ulong name = QuietHours; byte[] b = BitConverter.GetBytes(value);
            int r = NtUpdateWnfStateData(ref name, b, b.Length, IntPtr.Zero, IntPtr.Zero, 0, 0);
            if (r != 0) throw new Exception("Do not disturb not changed (0x" + r.ToString("X8") + ")");
        }

        /// <summary>Do not disturb on while linked (unless the user already had it on), off again only if the bridge set it.</summary>
        static void Quiet(bool on)
        {
            try
            {
                if (on)
                {
                    if (Profile() != 0) return; // the user's own Do not disturb: left as it is, and left on afterwards
                    SetProfile(2);
                    File.WriteAllText(MarkPath, DateTime.Now.ToString("o"));
                    Log.Write("do not disturb on: Windows notifications go to the phone");
                }
                else if (File.Exists(MarkPath))
                {
                    int p = Profile();
                    if (p == 1 || p == 2) SetProfile(0); // 1: set by an earlier bridge (priority only)
                    File.Delete(MarkPath);
                    Log.Write("do not disturb off: Windows notifications on the desktop again");
                }
            }
            catch (Exception e) { Log.Write("do not disturb: " + e.Message); }
        }
    }
}
