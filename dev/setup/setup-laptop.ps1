<#
.SYNOPSIS
  Sets up a Windows laptop for the Bluetooth phone panel: PhoneBox, the Bluetooth bridge, the panel's pages and tiles,
  the Claude Code / Codex hooks, and (phone on USB) the phone app's permissions and its choice of PC. Or (-Export) saves
  this laptop's panel as my-profile.json. Every step is also described by hand in INSTALL.md.

.DESCRIPTION
  Run it from a normal PowerShell window, not from inside the Claude desktop app (that app redirects writes to AppData
  into its own package, so nothing would be installed for real):

      powershell -ExecutionPolicy Bypass -File dev\setup\setup-laptop.ps1

  With the phone on a USB cable (USB debugging on) the PhoneBox app on the phone pairs with this laptop and is pointed at
  it. Any Android phone (Android 10 or newer). In order:
   1. PhoneBox (ersinkoc/phonebox, the pinned version): left as it is when it runs; otherwise installed with PhoneBox's
      own setup script from that version's tag (it checks the download's SHA-256, installs the agent, and the phone app
      over USB).
   2. The Bluetooth bridge: built from dev\btbridge\pc (the .NET Framework compiler that comes with Windows) and
      installed with deploy.ps1 (Startup shortcut; with -Phone only that phone is accepted, otherwise any paired one).
   3. PhoneBox's settings: pages, tiles, shortcuts, display, night, weather, AI quota and Claude switches from
      my-profile.json if there is one (your own, from -Export; not in git), else panel-profile.json (the neutral one
      that comes with the repository); shortcuts pointed at this laptop's bridge; LAN on port 8766, the port the
      bridge uses.
      The settings before are saved next to this script (backup-settings-<time>.json, not in git).
   4. Hooks: PhoneBox's own Claude Code (and Codex) permission hooks, and phone-notify.ps1 for the agents' messages, in
      ~/.claude/settings.json and ~/.codex/hooks.json (each file is saved as *.panel-setup.bak once before).
   5. The phone: the phone app (Panel settings, panel.btbridge) installed from dev\btbridge\phone\out\btbridge.apk
      when it is built and not on the phone yet; its permissions granted over adb; told this laptop's Bluetooth address;
      and, once PhoneBox shows this laptop's panel, the agent leaves the USB cable alone (ignoredDeviceSerials), so the
      panel stays on Bluetooth.
  It ends with what is left to do by hand. Running it again changes only what is missing.

.PARAMETER Export
  On the laptop the panel already works with: writes my-profile.json from PhoneBox's settings (no tokens, no
  passwords: only the sections listed above). It is in .gitignore: it holds your weather location.
.PARAMETER PhoneOnly
  Only step 5: the phone (on USB) links to this laptop from now on. For moving the panel between two set-up laptops.
.PARAMETER Phone
  The phone's Bluetooth address (AA:BB:CC:DD:EE:FF); the bridge then accepts only this phone. Without it, any phone
  paired with this laptop may connect.
.PARAMETER NoHooks
  Leaves ~/.claude and ~/.codex alone.
.PARAMETER KeepUsb
  The agent keeps using the USB cable when the phone is plugged in (by default it is told to leave it alone).
.PARAMETER Yes
  Answers yes to the one question (whether PhoneBox on the phone shows this laptop's panel).
#>
param(
    [switch]$Export,
    [switch]$PhoneOnly,
    [string]$Phone = '',
    [string]$PhoneBoxVersion = '0.10.11',
    [switch]$NoHooks,
    [switch]$KeepUsb,
    [switch]$Yes
)
$ErrorActionPreference = 'Stop'
$here = $PSScriptRoot
$dev = Split-Path $here # the repository's dev folder
$api = 'http://127.0.0.1:8765/api'
$profilePath = Join-Path $here 'my-profile.json' # yours, from -Export
$neutralProfile = Join-Path $here 'panel-profile.json' # the one in the repository
$apk = Join-Path $dev 'btbridge\phone\out\btbridge.apk'
$bridgeDir = Join-Path $env:LOCALAPPDATA 'PhoneBox\bt-bridge'
$bridgeExe = Join-Path $bridgeDir 'PhoneBoxBtBridge.exe'
$todo = New-Object System.Collections.Generic.List[string]

# The JSON work, in C#: PowerShell wraps the objects it passes around, which the serializer can't write back.
# PowerShell hands it text and gets text back.
Add-Type -ReferencedAssemblies System.Web.Extensions -TypeDefinition @'
using System;
using System.Collections;
using System.Collections.Generic;
using System.Text;
using System.Web.Script.Serialization;

public static class PanelJson
{
    static JavaScriptSerializer J() { var j = new JavaScriptSerializer(); j.MaxJsonLength = int.MaxValue; j.RecursionLimit = 512; return j; }
    static Dictionary<string, object> Obj(string json)
    {
        if (string.IsNullOrWhiteSpace(json)) return new Dictionary<string, object>();
        return (J().DeserializeObject(json) as Dictionary<string, object>) ?? new Dictionary<string, object>();
    }
    static Dictionary<string, object> Child(Dictionary<string, object> d, string key)
    {
        object v;
        var c = d.TryGetValue(key, out v) ? v as Dictionary<string, object> : null;
        if (c == null) { c = new Dictionary<string, object>(); d[key] = c; }
        return c;
    }
    static List<object> List(Dictionary<string, object> d, string key)
    {
        object v;
        var l = new List<object>();
        if (d.TryGetValue(key, out v) && v is IEnumerable && !(v is string) && !(v is IDictionary)) foreach (var x in (IEnumerable)v) l.Add(x);
        return l;
    }

    /// <summary>The panel's own sections of PhoneBox's settings; the bridge's path becomes {BRIDGE_EXE}.</summary>
    public static string Export(string settings, string about)
    {
        var s = Obj(settings);
        var p = new Dictionary<string, object>();
        p["about"] = about;
        p["pages"] = List(s, "pages").ToArray();
        var shortcuts = new List<object>();
        foreach (var o in List(s, "shortcuts"))
        {
            var sc = o as Dictionary<string, object>;
            if (sc == null) continue;
            var copy = new Dictionary<string, object>(sc);
            object cmd;
            if (copy.TryGetValue("cmd", out cmd) && cmd is string && ((string)cmd).EndsWith("\\PhoneBoxBtBridge.exe", StringComparison.OrdinalIgnoreCase)) copy["cmd"] = "{BRIDGE_EXE}";
            shortcuts.Add(copy);
        }
        p["shortcuts"] = shortcuts.ToArray();
        foreach (var section in new[] { "display", "night", "weather", "codexBar" }) if (s.ContainsKey(section)) p[section] = s[section];
        var claude = new Dictionary<string, object>(Child(s, "claude"));
        claude.Remove("extraCredentialDirs"); // folders of that laptop
        p["claude"] = claude;
        return Pretty(J().Serialize(p));
    }

    public static bool LanOn(string settings)
    {
        var lan = Child(Obj(settings), "lan");
        object e, port;
        return lan.TryGetValue("enabled", out e) && e is bool && (bool)e && lan.TryGetValue("port", out port) && Convert.ToInt32(port) == 8766;
    }

    public static int Count(string json, string key) { return List(Obj(json), key).Count; }

    /// <summary>PhoneBox's settings with the profile's pages, shortcuts (bridge path filled in) and sections, LAN on 8766.</summary>
    public static string Apply(string settings, string profile, string bridgeExe)
    {
        var s = Obj(settings);
        var p = Obj(profile);
        var shortcuts = List(p, "shortcuts");
        foreach (var o in shortcuts)
        {
            var sc = o as Dictionary<string, object>;
            object cmd;
            if (sc != null && sc.TryGetValue("cmd", out cmd) && "{BRIDGE_EXE}".Equals(cmd)) sc["cmd"] = bridgeExe;
        }
        s["pages"] = List(p, "pages").ToArray();
        s["shortcuts"] = shortcuts.ToArray();
        foreach (var section in new[] { "display", "night", "weather", "codexBar", "claude" })
        {
            object v;
            var from = p.TryGetValue(section, out v) ? v as Dictionary<string, object> : null;
            if (from == null) continue;
            var to = Child(s, section);
            foreach (var kv in from) to[kv.Key] = kv.Value;
        }
        var lan = Child(s, "lan");
        lan["enabled"] = true;
        lan["port"] = 8766;
        return J().Serialize(s);
    }

    public static string AddIgnoredSerial(string settings, string serial)
    {
        var s = Obj(settings);
        var list = List(s, "ignoredDeviceSerials");
        if (!list.Contains(serial)) list.Add(serial);
        s["ignoredDeviceSerials"] = list.ToArray();
        return J().Serialize(s);
    }

    /// <summary>
    /// A Claude Code settings.json / Codex hooks.json with a phone-notify.ps1 hook for each event that has none yet
    /// (events[i] runs "phone-notify.ps1 args[i]"); added says how many were added.
    /// </summary>
    public static string AddNotifyHooks(string file, string[] events, string[] args, string notifyPath, bool async, out int added)
    {
        var d = Obj(file);
        var hooks = Child(d, "hooks");
        added = 0;
        for (int i = 0; i < events.Length; i++)
        {
            var groups = List(hooks, events[i]);
            bool there = false;
            foreach (var g in groups)
            {
                var gd = g as Dictionary<string, object>;
                if (gd == null) continue;
                foreach (var h in List(gd, "hooks"))
                {
                    var hd = h as Dictionary<string, object>;
                    object c;
                    if (hd != null && hd.TryGetValue("command", out c) && c is string && ((string)c).Contains("phone-notify.ps1")) there = true;
                }
            }
            if (there) continue;
            var hook = new Dictionary<string, object>();
            hook["type"] = "command";
            hook["command"] = "powershell.exe -NoProfile -NonInteractive -ExecutionPolicy Bypass -File \"" + notifyPath + "\" " + args[i];
            hook["timeout"] = 20;
            if (async) hook["async"] = true;
            var group = new Dictionary<string, object>();
            group["hooks"] = new object[] { hook };
            groups.Add(group);
            hooks[events[i]] = groups.ToArray();
            added++;
        }
        return Pretty(J().Serialize(d));
    }

    /// <summary>The serializer's one line, indented by 2 spaces; strings untouched.</summary>
    public static string Pretty(string json)
    {
        var sb = new StringBuilder(json.Length * 2);
        int level = 0;
        bool inString = false, escaped = false;
        for (int i = 0; i < json.Length; i++)
        {
            char c = json[i];
            if (inString)
            {
                sb.Append(c);
                if (escaped) escaped = false; else if (c == '\\') escaped = true; else if (c == '"') inString = false;
                continue;
            }
            switch (c)
            {
                case '"': inString = true; sb.Append(c); break;
                case '{': case '[':
                    char close = c == '{' ? '}' : ']';
                    if (i + 1 < json.Length && json[i + 1] == close) { sb.Append(c).Append(close); i++; break; }
                    level++; sb.Append(c).Append('\n').Append(' ', 2 * level); break;
                case '}': case ']': level--; sb.Append('\n').Append(' ', 2 * level).Append(c); break;
                case ',': sb.Append(c).Append('\n').Append(' ', 2 * level); break;
                case ':': sb.Append(": "); break;
                default: sb.Append(c); break;
            }
        }
        return sb.Append('\n').ToString();
    }
}
'@

function Write-Step([string]$Text) { Write-Host ''; Write-Host "==> $Text" -ForegroundColor Cyan }
function Write-Ok([string]$Text) { Write-Host "    OK  $Text" -ForegroundColor Green }
function Write-Note([string]$Text) { Write-Host "    $Text" }
function Write-Warn([string]$Text) { Write-Host "    !   $Text" -ForegroundColor Yellow }

$utf8 = New-Object System.Text.UTF8Encoding $false
function Read-Text([string]$Path) { if (Test-Path $Path) { [System.IO.File]::ReadAllText($Path, [System.Text.Encoding]::UTF8) } else { '' } }
function Write-Text([string]$Path, [string]$Text) { [System.IO.File]::WriteAllText($Path, $Text, $utf8) }
function Get-Text([string]$Url) {
    $web = New-Object System.Net.WebClient
    $web.Encoding = [System.Text.Encoding]::UTF8
    try { $web.DownloadString($Url) } finally { $web.Dispose() }
}
function Send-Text([string]$Url, [string]$Method, [string]$Body) {
    $web = New-Object System.Net.WebClient
    $web.Encoding = [System.Text.Encoding]::UTF8
    $web.Headers['Content-Type'] = 'application/json'
    try { $web.UploadString($Url, $Method, $Body) } finally { $web.Dispose() }
}
function Test-Agent { try { [void](Get-Text "$api/settings"); $true } catch { $false } }
function Wait-Agent([int]$Seconds) {
    $end = (Get-Date).AddSeconds($Seconds)
    while ((Get-Date) -lt $end) { if (Test-Agent) { return $true }; Start-Sleep -Seconds 2 }
    $false
}

# the same places PhoneBox's agent looks, and scrcpy's copy
function Find-Adb {
    $found = Get-Command adb.exe -ErrorAction SilentlyContinue | Select-Object -First 1
    if ($found) { return $found.Source }
    $places = @(Join-Path $env:LOCALAPPDATA 'Android\Sdk\platform-tools\adb.exe')
    $winget = Join-Path $env:LOCALAPPDATA 'Microsoft\WinGet\Packages'
    if (Test-Path $winget) {
        $places += Get-ChildItem $winget -Directory -Filter 'Google.PlatformTools*' | ForEach-Object { Join-Path $_.FullName 'platform-tools\adb.exe' }
        $places += Get-ChildItem $winget -Directory -Filter 'Genymobile.scrcpy*' | ForEach-Object { Get-ChildItem $_.FullName -Recurse -Filter adb.exe | Select-Object -ExpandProperty FullName }
    }
    $places | Where-Object { $_ -and (Test-Path $_) } | Select-Object -First 1
}

# this laptop's Bluetooth address, AA:BB:CC:DD:EE:FF (Windows gives the radio's address to its Bluetooth network adapter)
function Get-LaptopBluetooth {
    $a = Get-NetAdapter -IncludeHidden -ErrorAction SilentlyContinue | Where-Object { $_.InterfaceDescription -match 'Bluetooth' -and $_.MacAddress } | Select-Object -First 1
    if ($a) { return ($a.MacAddress -replace '-', ':').ToUpper() }
    $null
}

# the Claude desktop app is a packaged app: what runs under it writes AppData into the package instead
function Test-InPackagedClaude {
    $p = Get-CimInstance Win32_Process -Filter "ProcessId=$PID"
    for ($n = 0; $p -and $n -lt 12; $n++) {
        if ($p.ExecutablePath -match '\\WindowsApps\\Claude') { return $true }
        $p = Get-CimInstance Win32_Process -Filter "ProcessId=$($p.ParentProcessId)" -ErrorAction SilentlyContinue
    }
    $false
}

# ------------------------------------------------------------------------------------------------ -Export
if ($Export) {
    if (-not (Test-Agent)) { throw "PhoneBox does not answer on $api" }
    $about = "Panel profile for setup-laptop.ps1: sections of PhoneBox $PhoneBoxVersion's settings, exported " + (Get-Date -Format 'yyyy-MM-dd HH:mm')
    Write-Text $profilePath ([PanelJson]::Export((Get-Text "$api/settings"), $about))
    Write-Host "Saved $profilePath ($([PanelJson]::Count((Read-Text $profilePath), 'pages')) pages, $([PanelJson]::Count((Read-Text $profilePath), 'shortcuts')) shortcuts)"
    return
}

if (Test-InPackagedClaude) {
    throw 'This runs inside the Claude desktop app, whose AppData writes are redirected into its own package. Run it from a normal PowerShell window.'
}
Start-Transcript (Join-Path $here 'setup.log') -Force | Out-Null
try {
    if (-not $PhoneOnly) {
        # ---------------------------------------------------------------------------------------- 1 PhoneBox
        Write-Step "PhoneBox $PhoneBoxVersion"
        $agentExe = Join-Path $env:LOCALAPPDATA 'PhoneBox\app\PhoneBoxAgent.exe'
        if (Test-Agent) { Write-Ok 'running' }
        elseif (Test-Path $agentExe) {
            Start-Process $agentExe
            if (-not (Wait-Agent 60)) { throw "PhoneBox ($agentExe) did not answer on $api within 60 s" }
            Write-Ok 'started'
        } else {
            [System.Net.ServicePointManager]::SecurityProtocol = [System.Net.SecurityProtocolType]::Tls12
            $url = "https://raw.githubusercontent.com/ersinkoc/phonebox/v$PhoneBoxVersion/setup.ps1"
            $tmp = Join-Path $env:TEMP "phonebox-setup-$PhoneBoxVersion.ps1"
            Write-Note "Not installed: running PhoneBox's own setup ($url). Connect the phone over USB first to get it paired."
            Invoke-WebRequest -UseBasicParsing $url -OutFile $tmp
            & powershell -NoProfile -ExecutionPolicy Bypass -File $tmp -Version $PhoneBoxVersion
            if (-not (Wait-Agent 90)) { throw "PhoneBox did not answer on $api after its setup" }
            Write-Ok 'installed'
        }

        # ---------------------------------------------------------------------------------------- 2 bridge
        Write-Step 'Bluetooth bridge'
        & (Join-Path $dev 'btbridge\pc\build.ps1')
        & (Join-Path $dev 'btbridge\pc\deploy.ps1') -Phone $Phone
        Write-Ok ("installed in $bridgeDir, starts at sign-in, accepts " + $(if ($Phone) { "only $Phone" } else { 'any paired phone' }))

        # ---------------------------------------------------------------------------------------- 3 settings
        Write-Step 'Panel pages and settings'
        $useProfile = if (Test-Path $profilePath) { $profilePath } else { $neutralProfile }
        if (-not (Test-Path $useProfile)) { throw "$neutralProfile is missing: get it again from the repository" }
        Write-Note "profile: $useProfile"
        $prof = Read-Text $useProfile
        $raw = Get-Text "$api/settings"
        $backup = Join-Path $here ('backup-settings-' + (Get-Date -Format 'yyyyMMdd-HHmmss') + '.json')
        Write-Text $backup $raw
        $lanWas = [PanelJson]::LanOn($raw)
        [void](Send-Text "$api/settings" 'PUT' ([PanelJson]::Apply($raw, $prof, $bridgeExe)))
        Write-Ok "$([PanelJson]::Count($prof, 'pages')) pages, $([PanelJson]::Count($prof, 'shortcuts')) shortcuts (settings before: $backup)"
        # the Deck keys' pictures (dev\deck-icons\<key id>.png): uploaded pictures are not part of the settings
        $pictures = 0
        foreach ($png in Get-ChildItem (Join-Path $dev 'deck-icons') -Filter *.png -ErrorAction SilentlyContinue) {
            if ($prof -notmatch ('"id":\s*"' + [regex]::Escape($png.BaseName) + '"')) { continue }
            $web = New-Object System.Net.WebClient
            $web.Headers['Content-Type'] = 'image/png'
            try { [void]$web.UploadData("$api/settings/shortcut-icon?id=$($png.BaseName)", 'POST', [System.IO.File]::ReadAllBytes($png.FullName)); $pictures++ }
            catch { Write-Warn "picture $($png.Name): $($_.Exception.Message)" }
            finally { $web.Dispose() }
        }
        if ($pictures) { Write-Ok "$pictures Deck key pictures" }
        if (-not $lanWas) {
            Write-Note 'LAN (port 8766) switched on: restarting PhoneBox'
            try { [void](Send-Text "$api/restart" 'POST' '') } catch { }
            Start-Sleep -Seconds 5
            if (-not (Wait-Agent 60)) { throw 'PhoneBox did not come back after its restart' }
            Write-Ok 'PhoneBox restarted with LAN on 8766'
        } else { Write-Ok 'LAN already on 8766' }

        # ---------------------------------------------------------------------------------------- 4 hooks
        if (-not $NoHooks) {
            Write-Step 'Claude Code / Codex hooks'
            $notify = (Join-Path $bridgeDir 'phone-notify.ps1') -replace '\\', '/'
            function Add-NotifyHooks([string]$File, [string[]]$Events, [string[]]$HookArgs, [bool]$Async) {
                $added = 0
                $text = [PanelJson]::AddNotifyHooks((Read-Text $File), $Events, $HookArgs, $notify, $Async, [ref]$added)
                if ($added -eq 0) { Write-Ok "$File already has the panel's message hooks"; return }
                if ((Test-Path $File) -and -not (Test-Path "$File.panel-setup.bak")) { Copy-Item $File "$File.panel-setup.bak" }
                New-Item -ItemType Directory -Force (Split-Path $File) | Out-Null
                Write-Text $File $text
                Write-Ok "$File : $added message hook(s) added"
            }
            try { [void](Send-Text "$api/claude/hook" 'POST' ''); Write-Ok "PhoneBox's Claude Code permission hook" }
            catch { Write-Warn "PhoneBox's Claude Code hook: $($_.Exception.Message) (PhoneBox settings > AI agents > Install hook)" }
            Add-NotifyHooks (Join-Path $HOME '.claude\settings.json') @('Stop', 'Notification', 'UserPromptSubmit') @('stop', 'notification', 'prompt') $true
            if (Test-Path (Join-Path $HOME '.codex')) {
                try { [void](Send-Text "$api/codex/hook" 'POST' ''); Write-Ok "PhoneBox's Codex permission hook" }
                catch { Write-Warn "PhoneBox's Codex hook: $($_.Exception.Message)" }
                Add-NotifyHooks (Join-Path $HOME '.codex\hooks.json') @('Stop', 'UserPromptSubmit') @('stop codex', 'prompt codex') $false
                $todo.Add('Codex: open Codex once and trust the new hooks (/hooks).')
            } else { Write-Note 'Codex is not installed here: no Codex hooks' }
        }
    }

    # -------------------------------------------------------------------------------------------- 5 phone
    Write-Step 'The phone'
    $mac = Get-LaptopBluetooth
    $paired = $Phone -and (Get-PnpDevice -PresentOnly -ErrorAction SilentlyContinue | Where-Object { $_.InstanceId -match ('DEV_' + ($Phone -replace ':', '')) })
    if ($paired) { Write-Ok "paired with this laptop over Bluetooth ($Phone)" }
    else { $todo.Add('Pair the phone with this laptop over Bluetooth, if not done yet: Windows Settings > Bluetooth & devices > Add device (or on the phone: Panel settings > Pair new device).') }
    $adb = Find-Adb
    $serial = $null
    if ($adb) { $serial = & $adb devices | Select-String '^(\S+)\s+device$' | ForEach-Object { $_.Matches[0].Groups[1].Value } | Select-Object -First 1 }
    $hasApp = $serial -and ((& $adb -s $serial shell pm list packages panel.btbridge) -match 'package:panel.btbridge')
    if ($serial -and -not $hasApp) {
        if (Test-Path $apk) {
            # -t: the app is marked testOnly, so that device-owner mode can be given up over adb without a factory reset
            & $adb -s $serial install -t $apk | Out-Null
            $hasApp = (& $adb -s $serial shell pm list packages panel.btbridge) -match 'package:panel.btbridge'
            if ($hasApp) { Write-Ok "phone app installed ($apk)" } else { Write-Warn "phone app: adb install $apk failed" }
        } else { $todo.Add('Build the phone app (INSTALL.md, "Build the phone app"), then run this again with -PhoneOnly to install it.') }
    }
    if ($hasApp) {
        # what the panel needs; WRITE_SECURE_SETTINGS only for the optional extras (weather route, hidden navigation bar)
        & $adb -s $serial shell appops set panel.btbridge SYSTEM_ALERT_WINDOW allow | Out-Null
        & $adb -s $serial shell appops set panel.btbridge GET_USAGE_STATS allow | Out-Null
        & $adb -s $serial shell appops set panel.btbridge WRITE_SETTINGS allow | Out-Null
        Write-Ok 'phone app permissions granted (overlay, usage access, system settings)'
        # some phones refuse this one (Xiaomi without "USB debugging (Security settings)"): only the optional extras need it
        $grant = cmd /c "`"$adb`" -s $serial shell pm grant panel.btbridge android.permission.WRITE_SECURE_SETTINGS 2>&1"
        if ($LASTEXITCODE -eq 0 -and -not ($grant -match 'Exception|Error')) { Write-Ok 'WRITE_SECURE_SETTINGS granted (weather route, hidden navigation bar)' }
        else { Write-Warn "WRITE_SECURE_SETTINGS not granted ($grant): the optional weather route and hidden navigation bar stay off" }
    }
    if (-not $mac) { $todo.Add('This laptop''s Bluetooth address was not found (is Bluetooth on?). Choose this laptop on the phone: Panel settings > Your PC.') }
    elseif (-not $hasApp) { $todo.Add("Choose this laptop on the phone: Panel settings > Your PC ($mac), once the phone app is installed.") }
    else {
        & $adb -s $serial shell am start -n panel.btbridge/.MainActivity --es pc $mac | Out-Null
        Write-Ok "the phone ($serial) links to this laptop ($mac) from now on"
        if (-not $KeepUsb) {
            $answer = if ($Yes) { 'y' } else { Read-Host '    Does PhoneBox on the phone show this laptop''s panel now (it pairs over the USB cable)? y/n' }
            if ($answer -match '^[yY]') {
                $raw = Get-Text "$api/settings"
                [void](Send-Text "$api/settings" 'PUT' ([PanelJson]::AddIgnoredSerial($raw, $serial)))
                Write-Ok "PhoneBox leaves the USB cable alone ($serial): the panel stays on Bluetooth"
            } else {
                $todo.Add("Once PhoneBox on the phone shows this laptop's panel, run this again with -PhoneOnly so PhoneBox leaves the USB cable alone.")
            }
        }
    }
    $todo.Add('On the phone, PhoneBox: page overview > Wi-Fi button > host 127.0.0.1 (the Bluetooth bridge), if it is not set for this laptop.')
    if (-not $PhoneOnly) { $todo.Add('Laptop apps on the panel: Start menu > Panel laptop apps.') }

    Write-Step 'Left to do by hand'
    $n = 1
    foreach ($t in $todo) { Write-Note "$n. $t"; $n++ }
} finally {
    Stop-Transcript | Out-Null
}
