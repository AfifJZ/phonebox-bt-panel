# Install guide

This guide turns an Android phone into a desk panel for a Windows PC, linked over **Bluetooth** only: no USB cable
and no Wi-Fi once it is set up. Every step is done by hand here. Where a script can do a step for you, the guide
says so, but you never need it.

It takes about an hour the first time. Do the parts in order.

| Part | What you do | Needed? |
|---|---|---|
| [1. What you need](#1-what-you-need) | Check the phone and the PC, get the tools | Yes |
| [2. Install PhoneBox](#2-install-phonebox) | The panel app (PC agent + phone app) | Yes |
| [3. Build the phone app](#3-build-the-phone-app) | "Panel settings", the phone side of the Bluetooth link | Yes |
| [4. Install the phone app](#4-install-the-phone-app-and-give-it-its-permissions) | Install it and give it its permissions | Yes |
| [5. Install the PC bridge](#5-install-the-pc-bridge) | The PC side of the Bluetooth link | Yes |
| [6. Link the phone and the PC](#6-link-the-phone-and-the-pc) | Pair, choose the PC, point PhoneBox at the link | Yes |
| [7. Put the panel's pages in](#7-put-the-panels-pages-in) | Home, Application, Deck and the other pages | Yes |
| [8. Optional extras](#8-optional-extras) | Weather route, hidden navigation bar, device-owner mode, AI agent hooks | No |
| [9. Check that it works](#9-check-that-it-works) | A short test | Yes |
| [10. Troubleshooting](#10-troubleshooting) | When something does not work | — |
| [11. Updating and uninstalling](#11-updating-and-uninstalling) | Later | — |

In this guide, *the repository folder* is the folder you get in step 1.3 (for example
`C:\Users\you\phonebox-bt-panel`). Commands are typed in **Windows PowerShell** (Start menu → type `powershell` →
Windows PowerShell). Run every command from the repository folder unless the step says otherwise:

```powershell
cd C:\Users\you\phonebox-bt-panel
```

> **Do not run the steps from inside an AI app's terminal** such as the Claude desktop app. That app redirects writes
> to `%LOCALAPPDATA%` into its own package, so what you install there is not really installed. Use a normal
> PowerShell window.

---

## 1. What you need

### 1.1 The phone

- **Android 10 or newer**, any brand (Samsung, Xiaomi / Redmi / POCO, Motorola, Pixel, Oppo, …).
- **Bluetooth**.
- A charger: the panel's screen stays on.
- A spare phone is best. The panel can block web access for other apps (see [8.1](#81-weather-through-the-pc)), and
  device-owner mode (optional) needs a phone without accounts.

Turn on **USB debugging** (you need it during setup only):

1. Settings → **About phone** → tap **Build number** 7 times. On Xiaomi phones it is **MIUI version** / **OS
   version**; on Samsung, Settings → About phone → **Software information** → Build number.
2. Go back to Settings → **System** → **Developer options** (on Xiaomi: Settings → Additional settings → Developer
   options) and turn on **USB debugging**.
   - Xiaomi phones only: also turn on **USB debugging (Security settings)** and **Install via USB**. They ask you to
     sign in to a Mi account; the panel does not need that account afterwards.

### 1.2 The PC

- **Windows 10 or 11** with **Bluetooth**.
- The .NET Framework 4 compiler that comes with Windows (nothing to install; the PC bridge build uses it).

### 1.3 Get the repository

Either download it: on the repository's GitHub page click **Code → Download ZIP**, then right-click the ZIP →
**Extract All…**. Or, with Git installed:

```powershell
git clone https://github.com/AfifJZ/phonebox-bt-panel.git
```

### 1.4 adb (Android Platform Tools)

`adb` talks to the phone over the USB cable during setup.

1. Download **SDK Platform-Tools for Windows** from <https://developer.android.com/tools/releases/platform-tools>.
2. Extract the ZIP, for example to `C:\platform-tools`.
3. Add that folder to the PATH for this window (or for good: Start → "Edit environment variables for your account" →
   Path → New):

   ```powershell
   $env:Path += ';C:\platform-tools'
   ```

4. Plug the phone into the PC with a data cable. On the phone, accept **Allow USB debugging?** (tick *Always allow*).
5. Check:

   ```powershell
   adb devices
   ```

   The phone must be listed as `device`. `unauthorized` means you have not accepted the prompt on the phone yet.

### 1.5 A JDK (Java), to build the phone app

Install **JDK 17 or newer** (64-bit), for example Eclipse Temurin from <https://adoptium.net>. Tick *Add to PATH*
in its installer. Check in a **new** PowerShell window:

```powershell
javac -version
```

---

## 2. Install PhoneBox

[PhoneBox](https://github.com/ersinkoc/phonebox) (by ersinkoc, MIT licence) draws the panel. This project was
tested with **PhoneBox 0.10.11**. Newer versions will most likely work too, but were not tested.

1. Install the PC agent, from PowerShell:

   ```powershell
   [Net.ServicePointManager]::SecurityProtocol = 'Tls12'
   irm https://raw.githubusercontent.com/ersinkoc/phonebox/v0.10.11/setup.ps1 -OutFile $env:TEMP\phonebox-setup.ps1
   powershell -ExecutionPolicy Bypass -File $env:TEMP\phonebox-setup.ps1 -Version 0.10.11
   ```

   Read the script first if you like: it downloads PhoneBox from its GitHub release and checks the checksum.
2. With the phone plugged in (USB debugging on), let the setup install the **PhoneBox app** on the phone when it
   offers to. (Or later: PhoneBox settings → **General → Phone connection → Install the phone app**.)
3. The PhoneBox app opens on the phone and shows the panel: it paired with the PC over the cable. Leave the cable in
   for now.
4. Turn on PhoneBox's network port (the Bluetooth link uses it):
   1. Open PhoneBox's settings on the PC: the PhoneBox icon in the taskbar's tray, or <http://127.0.0.1:8765> in a
      browser.
   2. **General** → **Wi-Fi & Tailscale** → turn on **Let the phone connect without the USB cable**.
   3. Click **Save**, then **Restart to apply** at the top. The line next to *Pair a phone over Wi-Fi* says
      **Listening on port 8766**.
   4. If Windows Firewall asks, you can leave every network type unticked: the Bluetooth bridge talks to PhoneBox
      on this PC only.

---

## 3. Build the phone app

"Panel settings" (`panel.btbridge`) is the phone side of the Bluetooth link. It is built from source with a small
build script; Android Studio and Gradle are not needed.

### 3.1 Get the two Android SDK parts

The build needs two ZIPs from Google (about 110 MB together):

| Download | Extract to |
|---|---|
| <https://dl.google.com/android/repository/build-tools_r34-windows.zip> | `dev\android-sdk\build-tools\` → you get `dev\android-sdk\build-tools\android-14\` |
| <https://dl.google.com/android/repository/platform-29_r05.zip> | `dev\android-sdk\platforms\` → you get `dev\android-sdk\platforms\android-10\` |

By hand: create the folders `dev\android-sdk\build-tools` and `dev\android-sdk\platforms` in the repository folder,
then right-click each ZIP → Extract All… into its folder. Or in PowerShell:

```powershell
New-Item -ItemType Directory -Force dev\android-sdk\build-tools, dev\android-sdk\platforms | Out-Null
Invoke-WebRequest https://dl.google.com/android/repository/build-tools_r34-windows.zip -OutFile $env:TEMP\bt.zip
Invoke-WebRequest https://dl.google.com/android/repository/platform-29_r05.zip -OutFile $env:TEMP\pf.zip
Expand-Archive $env:TEMP\bt.zip dev\android-sdk\build-tools
Expand-Archive $env:TEMP\pf.zip dev\android-sdk\platforms
```

Check that these two files exist:

- `dev\android-sdk\build-tools\android-14\d8.bat`
- `dev\android-sdk\platforms\android-10\android.jar`

### 3.2 Build

```powershell
powershell -ExecutionPolicy Bypass -File dev\btbridge\phone\build.ps1
```

It ends with `built ...\dev\btbridge\phone\out\btbridge.apk`. Warnings about "restricted method" or "deprecated
API" are normal.

> **Keep `dev\btbridge\phone\btbridge.keystore`.** The first build makes this signing key. Android installs an update
> of the app over the old one only when it is signed with the same key. It is in `.gitignore`, so it stays on your PC
> only: copy it somewhere safe. Without it, you have to uninstall the app before you install a new build (and in
> device-owner mode, first give up device owner, see [8.3](#83-device-owner-mode)).

---

## 4. Install the phone app and give it its permissions

With the phone on the cable:

```powershell
adb install -r -t dev\btbridge\phone\out\btbridge.apk
```

`-t` is needed: the app is marked *test only*, so that device-owner mode can later be removed with adb, without a
factory reset.

Give it its permissions:

```powershell
adb shell appops set panel.btbridge SYSTEM_ALERT_WINDOW allow
adb shell appops set panel.btbridge GET_USAGE_STATS allow
adb shell appops set panel.btbridge WRITE_SETTINGS allow
adb shell pm grant panel.btbridge android.permission.WRITE_SECURE_SETTINGS
```

| Permission | What the panel uses it for | Without it |
|---|---|---|
| Display over other apps (`SYSTEM_ALERT_WINDOW`) | The big clock, the AI agents' cards | No clock, no cards |
| Usage access (`GET_USAGE_STATS`) | Knowing whether PhoneBox is in front, before it clears old readings when the PC goes away | The panel may restart PhoneBox while you use another app during a PC outage |
| Modify system settings (`WRITE_SETTINGS`) | The brightness slider in Panel settings | The slider does nothing |
| `WRITE_SECURE_SETTINGS` (adb only) | The optional weather route and hidden navigation bar | Those two switches stay off |

The first three can also be given by hand on the phone: Settings → Apps → **Panel settings** → *Display over other
apps* / *Modify system settings*, and Settings → Apps → Special app access → **Usage access** → Panel settings.
`WRITE_SECURE_SETTINGS` can only be given with adb.

Some brands stop background apps. Let Panel settings run: Settings → Apps → Panel settings → **Battery** →
*Unrestricted* / *No restrictions* (on Xiaomi also **Autostart** on). Or with adb, which takes it off Android's
battery saving list for good:

```powershell
adb shell dumpsys deviceidle whitelist +panel.btbridge
```

---

## 5. Install the PC bridge

The PC bridge (`PhoneBoxBtBridge.exe`) answers the phone over Bluetooth and passes the bytes to PhoneBox on this PC.

1. Build it (uses the C# compiler that comes with Windows):

   ```powershell
   powershell -ExecutionPolicy Bypass -File dev\btbridge\pc\build.ps1
   ```

2. Install it:

   ```powershell
   powershell -ExecutionPolicy Bypass -File dev\btbridge\pc\deploy.ps1
   ```

   This copies it to `%LOCALAPPDATA%\PhoneBox\bt-bridge`, adds a Startup shortcut (*PhoneBox BT Bridge*, so it starts
   when you sign in), adds the Start menu entry **Panel laptop apps**, and starts it.

   To let **only your phone** connect (recommended once you know its Bluetooth address: phone Settings → About phone
   → Status → Bluetooth address):

   ```powershell
   powershell -ExecutionPolicy Bypass -File dev\btbridge\pc\deploy.ps1 -Phone AA:BB:CC:DD:EE:FF
   ```

   Without `-Phone`, any phone that is paired with this PC may connect. Either way the PC accepts paired devices only.

---

## 6. Link the phone and the PC

1. **Pair them over Bluetooth.** On the PC: Settings → **Bluetooth & devices** → **Add device** → Bluetooth → pick the
   phone, and confirm the same code on both. (Or on the phone: Panel settings → **Pair new device**.)
2. **Choose the PC on the phone.** Open **Panel settings** on the phone (its app icon is a teal gear on a dark square).
   Under **PC link**, tap **Your PC** and pick your PC from the list (computers are listed first, marked
   *computer*). The **Link** row then says **Connected to AA:BB:…**.
   - From the PC instead: `adb shell am start -n panel.btbridge/.MainActivity --es pc AA:BB:CC:DD:EE:FF` with the
     PC's Bluetooth address (PowerShell: `Get-NetAdapter -IncludeHidden | Where-Object InterfaceDescription -match Bluetooth`,
     column MacAddress; it is written with `-`, which the app accepts too).
3. **Point PhoneBox at the link.** In the PhoneBox app on the phone, open the **page overview** (the grid icon on the
   side bar), tap its **Wi-Fi** button, type `127.0.0.1` in the address field and tap **Save**. PhoneBox now connects
   to `127.0.0.1:8766` on the phone, which Panel settings carries over Bluetooth to the PC.
4. **Charge the phone from a wall charger**, not from the PC. Plugged into the PC with USB debugging on, PhoneBox
   switches back to the cable. To let it charge from the PC and still stay on Bluetooth, PhoneBox must ignore that USB
   device (its setting `ignoredDeviceSerials`). The setup script does that safely, with the phone plugged in:

   ```powershell
   powershell -ExecutionPolicy Bypass -File dev\setup\setup-laptop.ps1 -PhoneOnly
   ```

   It also grants step 4's permissions and points the phone at this PC again. Answer `y` when it asks whether
   PhoneBox shows this PC's panel.
5. Unplug the cable. Within a few seconds the panel shows the PC's readings again, now over Bluetooth.

---

## 7. Put the panel's pages in

The repository comes with the panel's pages in `dev\setup\panel-profile.json`: Home (clock with today's weather,
now playing, CPU / GPU / RAM / network), Notifications, AI quotas, Sessions, System, Processes, Media & Weather,
Focus, World, **Application** (your PC's apps, and Panel settings) and **Deck** (your own keys, see `DECK.md`).

**The easy way** is the setup script's step for this (it saves your current PhoneBox settings first):

```powershell
powershell -ExecutionPolicy Bypass -File dev\setup\setup-laptop.ps1
```

It also does steps 2 (if PhoneBox is missing), 4 (if the app is built), 5 and the hooks of [8.4](#84-ai-agent-cards-claude-code--codex),
and skips what is already done. It ends with a list of what is left to do by hand.

**By hand**, with Python 3 (<https://www.python.org>; tick *Add python.exe to PATH*), each page has its own script.
Each one first saves PhoneBox's settings to the file you name:

```powershell
python -I dev\phone-page.py backup-1.json     # Application page
python -I dev\notifs-page.py backup-2.json    # Notifications page
python -I dev\home-stats.py backup-3.json     # Home's readings row
python -I dev\music-page.py backup-4.json     # Media & Weather page's player
python -I dev\deck-page.py backup-5.json      # Deck page
python -I dev\deck-capture.py backup-7.json   # Deck's screenshot / recording keys and their pictures
python -I dev\tiles.py backup-6.json          # the latest HTML of every tile
```

After it:

- **Weather**: PhoneBox settings → **Weather**: set your city.
- **Laptop apps** on the Application page: Start menu → **Panel laptop apps**, tick the apps to show (or tap
  **Choose** on the Application page). To change their order, tap **Arrange**, tap an app, then tap the place it
  should go; tap **Done** when finished. An app opens on the PC on the **second tap**.
- **Deck keys**: see `DECK.md`.

If a page looks wrong, put the settings back from its backup: PhoneBox settings has no import button, so use

```powershell
Invoke-RestMethod http://127.0.0.1:8765/api/settings -Method Put -ContentType 'application/json' -InFile backup-1.json
```

---

## 8. Optional extras

All of these are switched in **Panel settings** on the phone (section **Panel options**) or need one adb command.

### 8.1 Weather through the PC

PhoneBox fetches its weather on the phone itself, from Open-Meteo. A phone without Wi-Fi and SIM has no internet,
so the weather says *Weather unavailable*. The **Weather through the PC** switch fixes that: the phone app becomes
the phone's web proxy (`127.0.0.1:8899`) and carries only the two Open-Meteo addresses over Bluetooth to the PC,
which fetches them. Everything stays encrypted end to end.

- Needs `WRITE_SECURE_SETTINGS` (step 4) or device-owner mode.
- **While it is on, other apps on the phone get no web access**, also not over Wi-Fi or mobile data: the proxy refuses
  every other address. Leave it off on a phone that has internet.
- Turning the switch off removes the proxy again (so does giving up device-owner mode, 8.3). If the phone ever stays
  without web access, for example after an uninstall, run both lines (the first makes sure the setting changes):

  ```powershell
  adb shell settings put global http_proxy 127.0.0.1:1
  adb shell settings put global http_proxy :0
  ```

### 8.2 Hide the navigation bar (Android 10 and older)

Hides the back / home / recents bar in every app; a swipe up from the bottom edge shows it for a moment. Needs
`WRITE_SECURE_SETTINGS`.

**Android 10 and older only.** Android 11 removed the setting it uses: there the switch is not shown and the app does
nothing (no effect on speed or battery). On Android 11 and newer use the phone's own **gesture navigation** instead
(Settings → System → Gestures → System navigation, or your brand's *Navigation bar* / *Full screen gestures*).

Undo by hand: `adb shell settings put global policy_control immersive.preconfirms=*`

### 8.3 Device-owner mode

Makes the phone a fixed panel (works on any brand):

- PhoneBox is the home app for good, the lock screen is off, the phone's clock follows the PC.
- Calls, SMS, mobile data settings, adding accounts, location, hotspot, VPN, wallpaper and installs from unknown
  sources are blocked (adb installs still work).
- Panel settings gets a **Restart** button, and the weather route works without `WRITE_SECURE_SETTINGS`.

Android allows a device owner only on a phone **without any accounts**. Remove every account first: Settings →
Accounts (Google, and your brand's own account: Samsung, Xiaomi / Mi, …). A Mi account with *Find device* on, or a
Google account with factory reset protection, must be signed out on the phone itself. Then:

```powershell
adb shell dpm set-device-owner panel.btbridge/.AdminReceiver
```

It answers `Success: Device owner set`. Then restart the phone: the restrictions are applied at start (and within
5 s while it runs), the weather route and the hidden navigation bar at start only.

In device-owner mode **Weather through the PC** and **Hide the navigation bar** are on by default, so other apps on
the phone get no web access. Switch them off in Panel settings if you do not want that.

**To undo** (no factory reset needed):

```powershell
adb shell am start -n panel.btbridge/.MainActivity --es lockdown off --ez remove_owner true
```

Or: `adb shell dpm remove-active-admin panel.btbridge/.AdminReceiver`. Without `--ez remove_owner true` the
restrictions are lifted but the app stays device owner (`--es lockdown on` applies them again).

### 8.4 AI agent cards (Claude Code / Codex)

When Claude Code or Codex finishes or asks you something, the phone shows it as a full-screen card, and permission
questions get buttons to answer on the phone.

1. PhoneBox settings → **AI agents** → **Install hook** (PhoneBox's own permission hook).
2. Add `dev\claude-hooks\phone-notify.ps1` (copied to `%LOCALAPPDATA%\PhoneBox\bt-bridge\` by step 5) as a hook
   for the events **Stop**, **Notification** and **UserPromptSubmit** in `%USERPROFILE%\.claude\settings.json`.
   The script's first lines show the exact command. The setup script does this for you (and for Codex), keeping a
   `.panel-setup.bak` copy of each file.

### 8.5 Removing apps from the phone (debloat)

Not needed for the panel. If you want a lighter phone, use **Universal Android Debloater Next Generation**
(<https://github.com/Universal-Debloater-Alliance/universal-android-debloater-next-generation>): it lists what each
package does for many brands and can undo. Remove only what its *Recommended* list says, and restart the phone after
each round to check it still starts. Some system packages look useless but are needed: on Xiaomi phones, removing
`com.xiaomi.finddevice` makes the phone restart in a loop.

---

## 9. Check that it works

1. The panel shows the PC's readings (Home: CPU, GPU, RAM, network move).
2. Panel settings → **Link** says *Connected to …*; **Panel permissions** says *All granted*.
3. Turn the PC's Bluetooth off: within about 3 s every reading on the panel drops to empty, and after 20 s a big
   clock says *PC not connected*. Turn it back on: within 30 s the panel is live again.
4. Application page: tap an app twice, it opens on the PC. Tap **Panel settings** twice, it opens on the phone.
5. With the weather route on: Home shows today's weather under the clock.

---

## 10. Troubleshooting

| Problem | What to do |
|---|---|
| Panel settings says *No PC chosen* | Tap **Your PC** and pick the PC (step 6.2). |
| *PC not reachable (read failed…)* | Is the PC bridge running? Task Manager → Details → `PhoneBoxBtBridge.exe`. If not, run `deploy.ps1` again. Are the two paired? Is Bluetooth on on both? With `-Phone`, is it the phone's right address? |
| The link was fine, then stays down after the PC's Bluetooth was off | The bridge registers itself again within 20 s; wait half a minute. Still down: run `deploy.ps1` again (it restarts the bridge). |
| *PhoneBox is not running on the PC* | Start PhoneBox on the PC (Start menu → PhoneBox). |
| The panel shows nothing, link is connected | Step 2.4: port 8766 on, *Listening on port 8766*. Step 6.3: the address `127.0.0.1` in PhoneBox's connection settings. |
| *Weather unavailable* | Turn on **Weather through the PC** (8.1), set the city in PhoneBox settings → Weather. |
| The phone stops the link after a while | Battery restrictions (end of step 4). |
| `adb install` says *INSTALL_FAILED_UPDATE_INCOMPATIBLE* | The installed app was signed with another key. Uninstall it first: `adb uninstall panel.btbridge` (in device-owner mode, undo it first, 8.3). |
| `dpm set-device-owner` says *there are already some accounts* | Remove every account (8.3). |
| The PC bridge's log | `%LOCALAPPDATA%\PhoneBox\bt-bridge\PhoneBoxBtBridge.log` |
| The phone app's log | `adb logcat -s BtBridge` |

The link itself is described in `dev\btbridge\PROTOCOL.md`.

---

## 11. Updating and uninstalling

**Update** after a `git pull` (or a new download):

```powershell
powershell -ExecutionPolicy Bypass -File dev\btbridge\phone\build.ps1
adb install -r -t dev\btbridge\phone\out\btbridge.apk
powershell -ExecutionPolicy Bypass -File dev\btbridge\pc\build.ps1
powershell -ExecutionPolicy Bypass -File dev\btbridge\pc\deploy.ps1
python -I dev\tiles.py backup.json
```

The phone app updates over the old one only with the same `btbridge.keystore` (see 3.2).

**Uninstall**:

1. In Panel settings turn off **Weather through the PC** and **Hide the navigation bar**.
2. Device-owner mode on? Undo it first (8.3).
3. `adb uninstall panel.btbridge`
4. On the PC: delete the Startup shortcut *PhoneBox BT Bridge* (Win + R → `shell:startup`), the Start menu entry
   *Panel laptop apps*, and the folder `%LOCALAPPDATA%\PhoneBox\bt-bridge` (end `PhoneBoxBtBridge.exe` in Task
   Manager first). PhoneBox's own uninstaller removes that folder too.
5. Remove the `phone-notify.ps1` hooks from `%USERPROFILE%\.claude\settings.json` if you added them (or put back its
   `.panel-setup.bak`).
6. PhoneBox itself: see its guide, <https://github.com/ersinkoc/phonebox/blob/main/docs/SETUP.md#uninstall>.
