# Redmi 9C (M2006C3MG, angelica_global) — panel changes

Applied 2026-12-04 over ADB. No flashing; bootloader still locked.

## Device facts
- MIUI V12.0.23.0.QCRMIXM, Android 10, security patch 2023-02-01
- MT6765G (Helio G35), 64-bit kernel, 32-bit userspace only (armeabi-v7a, zygote32)
- Treble on, VNDK 29, dynamic partitions, A-only
- Bootloader locked (verifiedbootstate green), OEM unlock allowed
- 2.8 GB RAM, 52 GB data, 720x1600 @ 320 dpi
- WebView 87.0.4280.101 (old; update via Play Store)

## Removed for user 0 (`pm uninstall -k --user 0`)
Bloat: com.amazon.mShop.android.shopping, com.amazon.appmanager, com.agoda.mobile.consumer,
cn.wps.xiaomi.abroad.lite, com.iqiyi.i18n, com.netflix.mediaclient, com.facebook.katana,
com.facebook.appmanager, com.facebook.services, com.facebook.system, com.linkedin.android, com.hk.ugc,
com.miui.msa.global, com.miui.analytics, com.google.android.youtube, com.google.android.gm,
com.google.android.apps.maps, com.google.android.calendar, com.google.ar.lens,
com.google.android.apps.googleassistant, com.google.android.projection.gearhead,
com.google.android.apps.subscriptions.red, com.google.android.apps.walletnfcrel, com.miui.player,
com.miui.videoplayer, com.miui.fm, com.miui.fmservice, com.miui.notes, com.xiaomi.midrop

Phone/SMS: com.google.android.dialer, com.google.android.apps.messaging, com.android.stk, com.miui.yellowpage

Disabled (uninstall refused, -1000): com.miui.android.fashiongallery

## Settings
- Lock screen disabled: `locksettings set-disabled true` (undo: `locksettings set-disabled false`)
- Screen stays on while powered: `settings put global stay_on_while_plugged_in 7` (undo: set to 0)

## PhoneBox
- Installed PhoneBox 0.10.11 (`net.oxog.phonebox.deskpanel`) over ADB; APK SHA-256 matched the release's SHA256SUMS
- Battery doze exempt: `dumpsys deviceidle whitelist +net.oxog.phonebox.deskpanel` (undo: `-net.oxog...`)
- Background run allowed: `cmd appops set net.oxog.phonebox.deskpanel RUN_IN_BACKGROUND allow`

## SIM removed (2026-12-04)
Tested after SIM removal + reboot: "Install via USB" (`adb install -r` → Success) and
"USB debugging (Security settings)" (`settings put global ...` accepted) both still work.
The `deviceidle` whitelist entry did not survive the reboot; re-added. Use MIUI's own
Battery saver → PhoneBox → No restrictions, plus Autostart on, for a setting that persists.

## PC agent (2026-12-04)
- PhoneBox agent 0.10.11 installed with the repo's setup.ps1 (`-Yes -NoPhone`); zip SHA-256 matched
- Installed to %LOCALAPPDATA%\PhoneBox\app, settings in %APPDATA%\PhoneBox, Start Menu + Startup shortcut
- Connected over USB (`adb reverse` tcp:8765), panel opened, live stream running
- Agent warning: WebView 87 is too old; widget scaling needs Chromium 105+ (update Android System WebView)

## Panel setup pass (2026-12-04)
- Record folder moved here from E:\redmi9c-panel (the E: copy could not be deleted by the tool; it is stale)
- MIUI Autostart for PhoneBox: was already on
- MIUI Battery saver for PhoneBox: No restrictions (persists across reboots)
- Android System WebView updated 87.0.4280.101 -> 158.0.8127.92 via Play Store; agent WebView warning gone
- PhoneBox home screen: agent setting `display.homeScreen = true` (PUT /api/settings), HomeAlias enabled,
  default home set: `cmd package set-home-activity net.oxog.phonebox.deskpanel/.HomeAlias`
  (undo: `cmd package set-home-activity com.miui.home/.launcher.Launcher`)
- Cellular radio off: Aeroplane mode on (Settings > Connection & sharing), Wi-Fi re-enabled (`svc wifi enable`).
  Bluetooth stays off until a Bluetooth link exists.
- More telephony removed (`pm uninstall -k --user 0`): com.android.cellbroadcastreceiver,
  com.android.simappdialog, com.xiaomi.simactivate.service, com.verizon.remoteSimlock,
  com.android.calllogbackup, com.android.ons, com.android.carrierdefaultapp, com.mediatek.op01.phone.plugin,
  com.mediatek.op01.telecom, com.mediatek.op09clib.telecom, com.google.android.contacts, com.android.emergency
- Kept on purpose (removal risks crash loops): com.android.phone, com.android.server.telecom,
  com.android.providers.telephony, com.android.mms.service, com.google.android.ims, com.mediatek.ims

## Bluetooth PAN test (2026-12-05, in progress)
- Phone: Bluetooth on (inside Aeroplane mode), Bluetooth tethering on (Settings > Tethering & portable hotspot).
  USB tethering was switched on by a mis-tap and switched off again.
- PC was already paired; Windows joined the phone's PAN on its own: PC 192.168.44.38, phone 192.168.44.1,
  3 Mbps, ping 9-55 ms. PC internet stays on Wi-Fi (metric 30 < Bluetooth 65).
- Agent: `lan.enabled = true` (port 8766, listens on 0.0.0.0), agent restarted.
- Bluetooth network set to Private (elevated `Set-NetConnectionProfile`); firewall rule
  "PhoneBox agent (Private, TCP 8766)" for C:\Users\afifj\AppData\Local\PhoneBox\app\PhoneBoxAgent.exe.
- Found: setup.ps1 had run inside the Claude desktop app's packaged (MSIX) storage, so the agent and config were
  really in %LOCALAPPDATA%\Packages\Claude_pzs8sxrjxfjjc\LocalCache\ and the Startup/Start Menu shortcuts pointed
  at a missing file. Fixed with fix-agent.ps1 (run once through Task Scheduler, outside the app): agent + config
  (same TLS cert and keys) copied to the real %LOCALAPPDATA%\PhoneBox\app and %APPDATA%\PhoneBox; packaged copy
  deleted; the two Public "phoneboxagent.exe" allow rules Windows had made for it removed (cleanup-rules.ps1).
- Agent settings now: `lan.enabled = true`, `ignoredDeviceSerials = ["MNSOCEXG7P5XHEQC"]` (agent ignores USB),
  `display.homeScreen = true`. To use the cable again: remove the serial in Settings (USB ignore list).
- Phone Wi-Fi off (`svc wifi disable`). Bluetooth-only result: panel live over 192.168.44.1 -> 192.168.44.38:8766.
- Disconnected screen works: the panel shows "PC not connected / Computer not connected" when the link drops.
- Not reliable yet:
  - Phone: Bluetooth tethering turns off after every phone reboot (Android 10 does not keep it).
  - PC: Windows does not rejoin the phone's network on its own. pan-connect.ps1 (NAP service off/on through
    BluetoothSetServiceState) rejoined once after the phone reboot, but failed 3 times after a manual
    "Disconnect from device network".
- pan-watchdog.ps1 runs hidden at sign-in (Startup shortcut "PhoneBox PAN watchdog.lnk") and calls the same
  rejoin every 30 s while the PAN adapter is down. Log: pan-watchdog.log. Remove: delete the shortcut and end the
  powershell process running pan-watchdog.ps1.
- Manual rejoin: Control Panel > Devices and Printers > right-click Redmi 9C > Connect using > Access point.

## RFCOMM bridge work (2026-12-05, in progress)
- Work folder: C:\Users\afifj\Downloads\redmi9c-panel\dev\ (phonebox source clone at tag v0.10.11,
  downloads\, android-sdk\). E:\ is a USB pendrive: everything first put on E:\dev and E:\redmi9c-panel was moved
  here or deleted; the two empty folders E:\dev and E:\redmi9c-panel are left for the user to delete.
- Design: separate phone app "BT Bridge" listens on 127.0.0.1:8766 and carries every TCP connection over one
  RFCOMM link (multiplexed) to PhoneBoxBtBridge.exe on the PC, which forwards to the agent at 127.0.0.1:8766.
  PhoneBox itself is unchanged; it gets the manual host 127.0.0.1 (its TLS pin and token stay end to end).
- Android SDK License Agreement accepted by the user for build-tools 34.0.0 and platform android-29.

## RFCOMM bridge: working (2026-12-05)
- Source: dev\btbridge\ (PROTOCOL.md; phone\ = Android app panel.btbridge, built by phone\build.ps1 with javac/d8/
  aapt2/zipalign/apksigner, key phone\btbridge.keystore; pc\ = PhoneBoxBtBridge.cs, built with the .NET Framework
  csc: `csc /target:winexe /platform:x64 /out:out\PhoneBoxBtBridge.exe PhoneBoxBtBridge.cs`).
- Build notes: JDK 25 javac + build-tools 34 d8 needs lambdas instead of anonymous classes and static nested
  classes instead of inner classes (d8 8.2 crashes on javac 21+ MethodParameters / anonymous-class output).
- Phone: BT Bridge 1.0 installed (MIUI "Install via USB" dialog confirmed), PC address F4:4E:B4:B4:24:58,
  MIUI Autostart on, Battery saver No restrictions, deviceidle whitelist. Starts at boot, listens on
  127.0.0.1:8766, one RFCOMM link to the PC, reconnects with back-off (2 s up to 15 s).
- PhoneBox: Connection settings (page overview > "Wi-Fi" button) manual host `127.0.0.1`.
- PC: PhoneBoxBtBridge.exe `--phone 74:15:75:00:29:35 --agent-port 8766`, RFCOMM channel 4 + SDP record,
  only that paired phone accepted (authentication required). Startup shortcut "PhoneBox BT Bridge.lnk".
  Log: dev\btbridge\pc\out\PhoneBoxBtBridge.log.
- Tests, with phone Wi-Fi off, Bluetooth tethering off, agent ignoring USB:
  - live panel over RFCOMM only (agent connected; 6 streams from the bridge to 127.0.0.1:8766)
  - phone reboot: back by itself, panel live about 75 s after the reboot started (boot 33 s)
  - PC bridge killed 20 s and restarted: phone relinked after 10 s, panel live after about 14 s
  - while the link is down the panel shows "PC not connected"
- PAN pieces removed: watchdog stopped and its Startup shortcut deleted; phone Bluetooth tethering off.
  pan-connect.ps1 / pan-watchdog.ps1 here are no longer used. The Bluetooth network stays Private and the
  "PhoneBox agent (Private, TCP 8766)" firewall rule stays (harmless; the bridge uses loopback).
- Undo: uninstall panel.btbridge on the phone, clear the manual host in PhoneBox, delete the Startup shortcut
  and stop PhoneBoxBtBridge.exe; un-ignore the USB serial in PhoneBox settings to use the cable again.

## Device owner lockdown (2026-12-05)
- Accounts removed by the user (Google removed, Mi signed out): `dumpsys account` = 0.
- `adb shell dpm set-device-owner panel.btbridge/.AdminReceiver` -> Success. BT Bridge 1.3 (testOnly) is device owner.
- BT Bridge applies: lock task allowlist (PhoneBox, BT Bridge, com.android.settings, com.miui.securitycenter,
  com.xiaomi.misettings, com.google.android.permissioncontroller), lock task features = power menu only,
  persistent Home = PhoneBox HomeAlias, keyguard off, status bar off, DISALLOW_SAFE_BOOT, DISALLOW_ADD_USER,
  stay on while plugged in. An enforcer re-locks the panel within 5 s (fresh task + lock option), backing off to 60 s.
- PhoneBox `display.pin = true` (agent setting) as a second lock.
- Settings access: panel page 8 "Phone" with the Apps widget (confirm tap). Only Settings (and the MIUI pages
  it opens) start; every other app is blocked by lock task. Back returns to the panel.
- Tests: Home, Recents, Settings/launcher intents, status-bar pull-down all stay on PhoneBox; Settings from the
  Phone page opens inside the lock; Chrome blocked. Reboot: locked 10 s after boot, panel linked at about 77 s.
- Bluetooth bond was lost once (after the Mi sign-out + reboot): re-paired from the phone's Bluetooth list
  (PC visible via Windows Settings > Bluetooth). pc\pair-phone.ps1 (PC-initiated pairing) failed on this PC.
  The next reboot kept the bond.
- Escape hatches (from a PC over USB):
  - unlock: `adb shell am start --activity-clear-task -n panel.btbridge/.MainActivity --es lockdown off`
    (also set PhoneBox pin off in the agent, or `adb shell am task lock stop`); relock: same with `--es lockdown on`
  - drop device owner: add `--ez remove_owner true`, or `adb shell dpm remove-active-admin panel.btbridge/.AdminReceiver`
- App updates over adb now work while locked (the MIUI "Install via USB" prompt is allowlisted).
- Found: Play/MIUI auto-installed com.block.juggle, com.oakever.tiletrip, com.google.android.apps.tachyon,
  com.google.android.apps.photos, com.google.android.apps.magazines on 2026-12-04 23:35-23:41 (Google signed in).

## Navigation, landscape, round 3 trim (2026-12-05)
- Navigation: MIUI 12.0 refuses full-screen gestures while a third-party app is Home. Instead the navigation bar
  is hidden in every app: `settings put global policy_control "immersive.navigation=*:immersive.preconfirms=*"`
  (swipe up from the bottom edge shows it for a moment). BT Bridge 1.5 re-applies this at every start; it holds
  WRITE_SECURE_SETTINGS (`pm grant panel.btbridge android.permission.WRITE_SECURE_SETTINGS`).
  Undo: set policy_control back to `immersive.preconfirms=*`.
- Landscape: `settings put system accelerometer_rotation 0`, `user_rotation 1`, `wm set-fix-to-user-rotation enabled`.
  MIUI Settings is portrait-only, so it shows as an upright column with black side bars.
- Removed apps: Play Store, File Manager, Clock, Downloads UI, Chrome, Google app, Calculator, Camera, Gallery,
  Recorder, Screen recorder, Scanner, Weather, Themes, Wallet, Services & feedback; plus the 5 auto-installed apps
  (Block Blast!, Tile Trip, Meet, Photos, News). Script/log: dev\remove-round3.sh, dev\remove-round3.log.
- Removed features: Mi Cloud (cloudservice, cloudbackup, micloudsync, micloud.sdk), Cast & Mi Share (milink,
  mi_connect_service, miplay_client, upnp), Printing (printspooler, bips, print recommendation), quick apps & store
  ads (hybrid x2, mipicks, glgm, discover, payment, mipay wallet, partnerbookmarks), bug report, cleaner, MTK logger.
- Location off (`settings put secure location_mode 0`).
- BT Bridge 1.4/1.5 restrictions: no_config_mobile_networks, no_outgoing_calls, no_sms, no_data_roaming,
  no_config_cell_broadcasts, no_modify_accounts (+ Google and Mi account types disabled), no_config_location,
  no_share_location, no_config_tethering, no_config_vpn, no_set_wallpaper, no_install_unknown_sources(_globally),
  plus no_safe_boot, no_add_user. adb installs still work, also while locked.

## Incident: Find Device (2026-12-05)
- `com.xiaomi.finddevice` was removed with the features above. MIUI's system_server needs it
  ("System error: connot find system app : com.xiaomi.finddevice") and crashed every ~10 s after the next reboot;
  Android's rescue then dropped the phone into MIUI Recovery (Reboot / Wipe data / MIAssistant).
- Fixed without data loss: Reboot to System, then dev\restore-finddevice.sh run on the phone (nohup loop) restored it
  with `cmd package install-existing com.xiaomi.finddevice` as soon as the package service answered.
- The rescue reset the policy_control setting; everything else held. Next clean reboot: 0 crashes, locked 7 s
  after boot, panel linked at 71 s.
- NEVER remove com.xiaomi.finddevice on this phone.

## Panel settings (2026-12-05)
- MIUI Settings can't be widened or trimmed (portrait-only system app; layout changes need root). Rebuilding it
  from decompiled code (REA) wouldn't run as a system app, and deleting com.android.settings risks a boot loop like
  Find Device did, so it stays installed but locked away.
- BT Bridge 1.6 is now "Panel settings": a landscape screen (own design) with Display (brightness, auto),
  Sound (media, notifications), Bluetooth & link (status, Pair new device), Time (synced from the PC),
  Battery, About & system (Restart, Advanced). Opened from panel page 8 "Phone" (tile "Panel settings").
- Lock task allowlist trimmed to PhoneBox, Panel settings, permission dialogs. Full Settings, Security and MIUI
  settings pages open only in a maintenance window: Advanced or Pair new device (10 min, ends on Done), or from a PC:
  `adb shell am start -n panel.btbridge/.MainActivity --es maintenance on` (needed before an adb app update,
  since the MIUI "Install via USB" prompt lives in Security). Their tiles on the Phone page don't open otherwise.
- Time: PC bridge (PhoneBoxBtBridge.exe, rebuilt; old binary kept as out\PhoneBoxBtBridge.v1.exe.bak) sends the
  PC clock on link up and every 6 h; the phone sets its clock (auto time off). Protocol: TIME frame (PROTOCOL.md).
- Tests: brightness slider changes screen_brightness; Settings tile blocked; Advanced -> full Settings opens,
  Back returns, Done closes the window and Settings is blocked again; reboot: 0 crashes, locked 7 s after boot,
  panel linked at 57 s, "time from PC: in step", navigation bar still hidden.

## Camera band + design canvas (2026-12-05)
- Real screen measured: landscape rotation 90, camera cutout on the LEFT edge, inset 55 px (27.5 CSS px), camera at
  rows 301-419. PhoneBox draws into the cutout and keeps its content 55 px from the left (max(14px, safe-area inset)),
  14 px from the right; the chin is the right-hand bezel. Annotated: screen-annotated.png; all pages: design\current\.
- Design canvas (Claude design): https://claude.ai/artifact/PARnn5QZ7xyzbNeyyTb3Pc — Home today vs proposed,
  AI quotas and System proposed (graphite & teal; black band from the screen edge to the camera's edge).
- Panel settings 1.7: "Black camera band" overlay (CameraBand.java) — a black window over the cutout strip on
  whichever side the camera is (follows rotation), touches pass through; switch in Panel settings > Display.
  Needs the overlay permission. `appops set panel.btbridge SYSTEM_ALERT_WINDOW allow` alone is reset by MIUI at boot;
  it sticks once allowed in MIUI's own screen (Security > permissions > Panel settings > Display pop-up window),
  opened with `am start -n com.miui.securitycenter/com.miui.permcenter.permissions.PermissionsEditorActivity
  --es extra_pkgname panel.btbridge` inside a maintenance window. Reboot: band back on its own (x 0-54 = #000000).
- Weather set to Kuala Lumpur (3.139, 101.687). Known issue: the panel shows "Weather unavailable" over the
  Bluetooth link — the phone has no internet and PhoneBox's agent allows its feed proxy (/api/proxy) over USB only;
  the old Tallinn weather was cached from USB days.

## Gestures, quick panel, battery, idle clock (2026-12-05)
- Gap beside the camera band: PhoneBox `display.controlsSide = "left"` (page dots stacked beside the band;
  content starts inset + 26 CSS px; bottom row freed).
- Panel settings 1.8 "Panel gestures" (accessibility service, enabled by BridgeService through secure settings):
  swipe in from the left/right edge = Back; swipe down from the top edge = quick panel (brightness, media volume,
  auto-brightness, Bluetooth, camera band, battery, link, Panel settings). MIUI 12.0 full-screen gestures need MIUI's
  own launcher, and Android disables Quick Settings in lock task mode, hence this. Switch: Panel settings > Display.
- Home: GPU tile replaced; phone battery as a Custom HTML tile (battery symbol, % inside; dev\phone-battery-tile.html)
  fed by pushed value `phone_battery`, which the PC bridge copies from the agent's /api/charge every 20 s.
- Night screen (00:30-07:30) brightness 0.02 -> 0.2. Its brown colour and thin weight are fixed in PhoneBox.
- Panel settings 1.9 idle clock: the PC bridge sends the PC's keyboard/mouse idle time (GetLastInputInfo, once a
  second, sent every 5 s; IDLE frame 8). After 5 min idle the phone shows a bold clock with date and battery symbol;
  input on the PC or a tap brings the panel back. Switch: Panel settings > Display. Threshold from a PC:
  `adb shell am start -n panel.btbridge/.MainActivity --ei idle_minutes 5`.
- PC bridge cost measured: 20 MB private memory, 0 ms CPU over 10 s. Old binaries: out\PhoneBoxBtBridge.v*.exe.bak.
- Home clock replaced by a Custom HTML clock (dev\clock-tile.html): bold time, date, and a status line
  "● <PC name> · [battery symbol, % inside] ⚡ · Codex n% · Antigravity n%" (no wrong "Wi-Fi" transport label;
  quotas dropped later, see Home "Now playing" tile).
  The separate battery tile is gone; GPU tile back in the bottom row. Weather is not on this tile yet (the panel's
  weather fetch fails over Bluetooth). PhoneBox's own clock widget config saved in the scratchpad as a fallback:
  {"id":"clock","type":"clock","x":0,"y":0,"w":6,"h":4,"options":{"status":true,"weather":true}}.
- PhoneBox's scheduled night screen (00:30-07:30, thin brown clock) turned OFF (`night.enabled = false`):
  it showed before the bold idle clock and its font can't be changed.
- Panel settings 1.10/1.11: the bold clock also shows when the PC link has been down for the chosen wait
  (PC asleep, off or away), with "PC not connected"; it goes when the link returns. Tested: PC bridge stopped ->
  clock after ~67 s (1-minute wait then) -> bridge restarted -> clock gone.
- Wait chooser: Panel settings > Time and the quick panel, "Show it after" 1/2/5/10/15/30 min (default 5).
  From a PC: `adb shell am start -n panel.btbridge/.MainActivity --ei idle_minutes N`.

## AI coding permission prompts on the phone (2026-12-05)
- PhoneBox `claude.phoneApprovals = true` ("Ask on the phone") was already on.
- The user pressed Install hook for Claude Code (Settings > AI agents > AI coding agent permission prompts,
  http://127.0.0.1:8765/#s/ai/approvals). ~/.claude/settings.json now has PhoneBox hooks: PermissionRequest
  (phone Allow/Deny, 105 s), Stop (reply card, 105 s), and short PostToolUse / UserPromptSubmit / Stop "continued"
  hooks; backup ~/.claude/settings.json.phonebox.bak. No answer in time or no phone = Claude Code asks in the
  terminal as usual. Remove: same page, Remove hook.
- Codex: not installed (page says "Not installed"; ~/.codex/hooks.json has no PhoneBox entry; a backup
  hooks.json.phonebox.bak from 03:13 exists).

### Fix: "Bluetooth notification instead of the Claude one" (2026-12-05)
- Cause: PhoneBox's own "session finished" toast reads "<session title> finished". This chat's title is
  "Phone control panel via Bluetooth (fork)", so the toast looked like a Bluetooth notification and carried none
  of Claude's message. The permission path itself works: a test PermissionRequest showed the Allow/Deny card on the
  phone within 8 s (left unanswered, it expired). The agent had received no real permission prompt since the hook
  was installed (this chat runs with bypass permissions).
- Hook script `dev\claude-hooks\phone-notify.ps1 -Kind stop|notification|prompt -Source claude|codex`
  (prints nothing, always exits 0). It leaves a note on the agent as pushed value `phone_note_<time>` (10-min TTL):
  - stop -> "Finished" + the agent's whole last message (light markdown clean-up, up to 6000 chars).
  - notification (Claude: idle_prompt, agent_needs_input, elicitation dialogs) -> "Needs you" + the text.
    permission_prompt is skipped: the PermissionRequest card already shows it.
  - prompt (UserPromptSubmit) -> {clear: session}: you went on in that session on the PC, its note leaves the phone.
- Hooks (backups ~/.claude/settings.json.phone-notify.bak, .phone-notify2.bak, ~/.codex/hooks.json.phone-notify.bak):
  - ~/.claude/settings.json: async Stop, Notification, UserPromptSubmit entries running the script.
  - ~/.codex/hooks.json: Stop (`stop codex`) and UserPromptSubmit (`prompt codex`). Codex asks to trust new hooks
    once (Codex `/hooks`).
  - Undo: delete the entries that mention phone-notify.ps1.
- PhoneBox setting `display.finishToast = false`: its "<title> finished" toast is replaced by the note card.
  Undo: Settings > Display, turn it back on.
- PC bridge (PhoneBoxBtBridge.exe; previous builds out\PhoneBoxBtBridge.v4/.v5.exe.bak; compile now needs
  `/r:System.Web.Extensions.dll`): WatchPanel thread, every 2 s on the agent's local port:
  - GET /api/approvals: CARD frame to the phone on change; while a card waits, and 60 s after, PC idle is sent as 0
    so the idle clock does not cover the card.
  - GET /api/push: each `phone_note_*` goes to the phone as a NOTE frame (oldest first), then is deleted.
- Panel settings 1.12 (NoteCard.java): the note as a card over the dimmed panel (78% wide, gap around it).
  Claude Code: orange #D97757 with a pixel robot logo; Codex: white with a six-loop knot logo. Header: agent,
  Finished / Needs you, session · time · "1 of N". The whole message at the largest size that fits (22 down to
  14 sp; very long ones scroll). Closes on Done, a tap beside the card, or by itself after 30 s (90 s for Needs you).
  A newer note of the same session replaces the older one; up to 20 queue (Next, Clear all). Steps aside while a
  permission card waits, then comes back. Keeps the idle clock away while shown. Vibrates on arrival (VIBRATE added).
- App updates over adb: `am start -f 0x20000000 -n panel.btbridge/.MainActivity --es maintenance on` (the
  single-top flag makes the running screen get the command), then `adb install -r -t`.
- Tested: Claude and Codex notes (colours, logos, queue), tap beside closes, auto-close at 30 s, prompt clears the
  session's note, note hides under a permission test card and returns after (test card left unanswered).
- Message text from Claude and Codex goes to the phone panel.

## File locations (2026-12-05)
- Runtime now lives in PhoneBox's own folder `%LOCALAPPDATA%\PhoneBox\bt-bridge`: PhoneBoxBtBridge.exe (+ its log)
  and phone-notify.ps1. Startup shortcut "PhoneBox BT Bridge.lnk" and the 5 hook entries (~/.claude/settings.json,
  ~/.codex/hooks.json) point there. PhoneBox's uninstaller deletes that folder too (the bridge only serves PhoneBox).
  Re-deploy after a rebuild: `dev\btbridge\pc\deploy.ps1` from a normal PowerShell window.
- Project source and notes: git repository (this folder), backed up to a private GitHub repository. Not in git:
  `dev\android-sdk` (re-downloadable), build outputs (`out\`), logs.
- Sent to the Recycle Bin: dev\downloads (SDK zips), dev\phonebox (PhoneBox source clone), the PAN scripts, one-off
  fix scripts, logs, screen-annotated.png, phone-battery-tile.html, bridge builds v1-v4.
- Working copy: clone the repository (`gh repo clone AfifJZ/redmi9c-panel`) and put the Android SDK in
  dev\android-sdk before a phone-app build.

## Own approval card, offline clock, USB debugging guard (2026-12-05)
- PhoneBox's permission / question card has fixed colours (Allow green) inside its APK, which can't be changed
  without rebuilding PhoneBox (new signature: re-pairing, no more updates from the agent). Its buttons sat on the
  left because of `display.controlsSide = left` (set earlier for the gap beside the camera band).
- Panel settings 1.13 (ApprovalCard.java) draws PhoneBox's first pending request itself, over PhoneBox's card: the
  agent's colour and logo (Claude Code orange robot, Codex white knot, OpenCode violet, WorkBuddy green), kind chip,
  project · folder · "1 of N", time left before the PC asks, title, description, detail, high-risk badge; buttons on
  the right: Deny / Allow (high-risk: Allow twice) / Allow always when offered; question choices as buttons; Got it /
  Done for questions answered at the PC. "PhoneBox card" (or "Type an answer") hands that request to PhoneBox's own
  card (typed answers). A stray tap beside it does nothing.
- Answers: phone → DECIDE frame → PC bridge → `POST http://127.0.0.1:8765/api/approvals/{id}?decision=...`. The
  bridge takes only ids from its last APPROVALS frame and only allow/deny/always/skip/answer (value <= 4000 chars);
  the agent checks it like PhoneBox's own answers. Logged in PhoneBoxBtBridge.log without answer text.
  Tested: a test permission card was allowed from the phone card (two taps, high risk) and the hook got "allow".
- PhoneBox only offers a card while its panel is in front (phone seen in the last 5 s): with Panel settings open,
  prompts stay on the PC.
- Offline clock: 20 s after the Bluetooth link drops ("PC not connected") or PhoneBox stops answering on the PC
  ("PhoneBox is not running on the PC", APPROVALS `agent:false`), instead of waiting the idle-clock minutes. PhoneBox
  keeps its last readings (CPU, GPU, RAM, network) on screen without a PC; the clock covers them.
- Incident: USB debugging went off on the phone at about 04:41 (cause unknown; the phone showed as USB PID FF08,
  charging only). Turned back on by the user: Panel settings > Pair new device (opens the 10-min Settings window) or
  About & system > Advanced, then Settings > Additional settings > Developer options > USB debugging.
- 1.14 tried to turn USB debugging back on from the lockdown loop; it made adb flap and did not stop the switch-offs,
  so 1.15 removed it again.
- Recordings (USB props polled every second): adb_enabled=1, sys.usb.config=adb up to the last second; the switch-off
  is not logged. It lined up with PhoneBox coming to the front (pinned, or after Back), and the phone then shows as
  USB PID FF08 (charging only). Still open; turning it on: Settings > Additional settings > Developer options.

## No kiosk lock, MIUI pull-down, MIUI-style Panel settings (2026-12-05, Panel settings 1.15-1.18)
- User's choice: MIUI's own gestures/pull-down over the panel's own. MIUI 12.0 gestures need MIUI's launcher, so:
  - 1.15 removed the edge gestures (Back swipes) and the pull-down quick panel (PanelGestures service and its
    toggle); its accessibility entry is dropped on start.
  - 1.16 removed the lock task kiosk and the 10-minute maintenance window: lock task blocks MIUI's quick tiles.
    PhoneBox stays the permanent home app; keyguard off, accounts and phone features restricted as before; status bar
    on; "Android Settings" opens Settings directly; the link notification is IMPORTANCE_MIN ("PC link").
  - PhoneBox setting `display.pin` turned off: without the kiosk it became screen pinning (blocked other screens).
- MIUI quick tiles (`settings put secure sysui_qs_tiles`): bt, autobrightness, rotation, flashlight, mute,
  quietmode, papermode, night, screenlock, screenshot, batterysaver, edit. Before:
  cell,wifi,flashlight,mute,screenshot,bt,autobrightness,airplane,screenlock,gps,rotation,scanner,papermode,night,
  quietmode,batterysaver,(superpower, mishare, nearby sharing),vibrate,hotspot,edit.
- Auto-rotate on (`settings put system accelerometer_rotation 1`): PhoneBox and Panel settings stay landscape
  (sensorLandscape); MIUI Settings follows the phone, so it can be used upright. MIUI Settings itself can't be
  changed (signed system app, read-only system, locked bootloader).
- 1.17/1.18: Panel settings restyled after MIUI 12 Settings (dark): colours sampled from its screens (background
  #000000, text #E6E6E6, MIUI blue #0D84FF), centred title with back arrow, upper-case section headers, rows with
  round coloured icons, chevrons, MIUI-blue switches and sliders, two columns. rea (`npx rea-agents`, CLI only) was
  installed; its Android decoding needs apktool (not installed), so the look came from screenshots and aapt2.
  Panel settings, the note and approval cards and the idle clock opt out of MIUI's forced dark mode.


## Idle clock counts phone touches (2026-12-05, Panel settings 1.19)
- The big clock now shows only when the PC (keyboard/mouse, IDLE frames) and the phone (touches) have both been idle
  for the chosen minutes; a touch on the phone hides it at once. Touches are seen by a 1x1 transparent overlay with
  FLAG_WATCH_OUTSIDE_TOUCH (ACTION_OUTSIDE, no coordinates or content).
- PC gone (link down / PhoneBox not answering): clock after 20 s with the reason; a touch hides it for 30 s.
- The "PC idle N min" line on the clock is gone; the toggle reads "Big clock when not in use".
- Tested: offline clock appeared, touches every 9 s kept it away, back 30 s after the last touch, gone on link up.

## Landscape Settings (2026-12-05, Panel settings 1.20-1.23)
- New screen "Settings (landscape)" (SettingsActivity; own icon on PhoneBox's Phone page; Panel settings > All settings
  (landscape)). An alternative to MIUI Settings, which stays as it is. MIUI's main menu was read from Settings.apk
  (res/xml/settings_headers.xml via aapt2; rea needs apktool for Android, not installed) and trimmed at the user's
  request to: My device, Bluetooth, Display, Sound & vibration, Notifications, Battery & performance, Apps, Security,
  Additional settings. Shared MIUI look in MiuiUi.java.
- Native pages (this app as device owner): Display (brightness, auto, sleep, camera band, auto-rotate), Sound (5
  volumes, Do not disturb when allowed), Bluetooth (on/off with a warning, PC link, paired devices), Battery (level,
  state, temperature, voltage, health), My device (model, MIUI, Android, CPU, RAM, storage, kernel, up time), Apps
  (launchable apps -> MIUI app info), Additional settings, Developer options (USB debugging, stay awake while charging,
  animation speed).
- MIUI pages open directly through `com.android.settings/.SubSettings` with `:settings:show_fragment` (e.g.
  FullScreenDisplaySettings = system navigation). Display links: Full screen display, Dark theme, Reading mode, Colour
  scheme, Text size, Control center & Notification shade, all display settings. Additional settings: every entry of
  MIUI's own list (other_personal_settings.xml) in its order; entries whose app is gone are left out.
- Can't be rebuilt (only Xiaomi's signed apps may change them): per-app notifications, system language, MIUI Security
  extras, possibly dark mode; they open MIUI's page.
- The shown page survives the screen being rebuilt (MIUI pages turn the phone upright).
- Restarting the phone (Panel settings > Restart) brought USB debugging back when it was stuck at charging-only.

## Home "Now playing" tile (2026-12-05)
- PhoneBox's media tile crops the cover and shows the raw source id ("Brave._crx_agimnaknmldooml.UserData"); both are
  inside PhoneBox, so Home's media widget was replaced by a Custom HTML tile (dev/media-tile.html, widget id
  media-custom, same place 6,0 6x4). Undo: put back {"id":"media","type":"media","x":6,"y":0,"w":6,"h":4}.
  - Cover fits whole (object-fit: contain) over a blurred copy; source shortened to the app ("Brave").
  - Title, artist, position (from the state feed), prev / play-pause / next, volume bar (taps press volume keys).
  - New PhoneBox shortcuts (builtin:keys): media-prev, media-playpause, media-next, media-voldown, media-volup.
- PC bridge PushMediaArt thread: when /api/media's artId changes, GET /api/art, shrink to <=400 px JPEG (<=40 KB),
  push as "media_art" {id, src: data URL} (the tile's sandbox can't load the agent's image address). Compile now also
  needs /r:System.Drawing.dll.
- MIUI status bar: `settings put secure icon_blacklist rotate,headset,airplane,clock,mobile` (aeroplane icon hidden;
  `mobile` hides the no-SIM icon, added later the same day; the expanded pull-down keeps MIUI's own date/time header).
- MIUI Control center chosen by the user (`settings put system use_control_panel 1`): swipe down on the right =
  Control center, on the left = notifications. It reads `sysui_qs_tiles` when the value changes while it is active
  (MIUI also has `sysui_qs_old_mode_tiles`); its four big tiles (Mobile data, Wi-Fi, Bluetooth, Flashlight) are fixed
  in MIUI 12.0 and can't be replaced. Auto brightness is the "A" button beside the brightness slider.
- Tiles: `adb shell "settings put secure sysui_qs_tiles 'bt,flashlight,custom(panel.btbridge/.VolumeTile),
  autobrightness,rotation,mute,papermode,night,screenlock,screenshot,batterysaver,edit'"` (one line; quote it: the
  device shell trips on the parentheses). Grid: Volume, Lock orientation, Mute, Reading mode, Dark mode, Lock,
  Screenshot, Battery saver. Removed: DND, aeroplane, location, scanner, ultra battery saver, vibrate, sharing.
  Undo: `use_control_panel 0` for the classic pull-down.
- Panel settings 1.24: "Volume" quick tile (VolumeTile.java, res/drawable/ic_tile_volume.xml). MIUI has no volume
  slider in its pull-down; a tap closes it and opens MIUI's own volume slider for the phone's media volume.
- Later the same day: the Home clock's status line no longer shows AI quotas (they are on the AI quotas page); it
  keeps PC name, link dot, battery. Clock tile 6 -> 5 columns (`clock-custom` x 0 w 5), its time font
  `min(50vh,30vw)` so the time keeps its size. Now playing one column wider to the left (`media-custom` x 5 w 7);
  cover box 70% of the tile's height, centred. Prev / play-pause / next centred under the position bar. Bottom row unchanged. Undo: clock w 6 and `min(50vh,25vw)`, media x 6
  w 6, cover `height: 100%`, quota line from git history of dev/clock-tile.html.
- PhoneBox no longer goes back to Home by itself: `display.idleReturnSec` 90 -> 0 ("0 = never" in PhoneBox's own
  settings page; no page has its own `idleSec`, no page rules). Undo: set it back to 90.

## Panel's own Control center (2026-12-05, Panel settings 1.25)
- MIUI 12.0 won't drop Wi-Fi / Mobile data from its Control center or add a volume slider, so the user chose a copy
  (ControlCenter.java, an accessibility service only to draw above the status bar; reads nothing on screen).
  Colours and sizes from MiuiSystemUI.apk's qs_control_* resources (night values); background #6E6E6E, the grey of
  MIUI's own notification shade on this phone.
- Open: swipe down on the right half of the top edge (a 16 dp strip; MIUI's pull-down keeps the left half for
  notifications). Close: tap beside the tiles or swipe up.
- Right: Bluetooth (turning it off ends the PC link, so a second tap within 3 s), Flashlight, brightness slider with
  "A" (auto), media volume slider with mute. Left: Lock orientation, Mute, Reading mode, Dark mode, Lock, Screenshot,
  Battery saver, Settings (the panel's landscape Settings). A small gear at the top right opens official MIUI
  Settings.
- Enabled by BridgeService (adds `panel.btbridge/panel.btbridge.ControlCenter` to `enabled_accessibility_services`,
  sets `accessibility_enabled 1`). Grants: `adb shell appops set panel.btbridge WRITE_SETTINGS allow`,
  `adb shell cmd notification allow_dnd panel.btbridge`.
- The landscape Settings is now named "Settings" with a teal gear icon (ic_settings_app.xml; MIUI's keeps its grey
  one); its My device > Panel settings row opens Panel settings.
- Undo: remove the component from `enabled_accessibility_services` (and the service from the manifest, or BridgeService
  adds it back).

## Phone | Laptop page, Auto swipe and USB debugging tiles (2026-12-05, Panel settings 1.26)
- Control center, third row: "Auto swipe" (PhoneBox's own page rotation through all pages, `display.rotationEnabled`,
  every `rotationSec` 15 s; the phone sends PANEL frame 12, the PC bridge changes that one setting and reports it
  back) and "USB debugging" (device owner `adb_enabled`; for when MIUI turns it off by itself). PC bridge redeployed.
- Panel settings' app icon is now "Settings" with a grey MIUI-like gear (ic_settings_app.xml). The landscape Settings
  has no icon of its own any more (Control center Settings tile, Panel settings > Settings).
- MIUI's own Settings could not be taken off the app list: its entry is com.android.settings/.MainSettings, and
  Android refuses (`pm disable`: "Shell cannot change component state"; device owner has no such call). Hiding the
  whole Settings app would break the gear and every MIUI page, so it stays listed.
- PhoneBox Phone page: "Apps (this device)" titled Phone (x 0 w 4, double tap to open), a thin line (Custom HTML, x 4
  w 1), "Laptop" (Custom HTML, x 5 w 7): 144 Start-menu apps as PhoneBox shortcuts `pcapp-*` (cmd
  `shell:AppsFolder\<AppID>`, a path as it is), letter chips to filter. Made by dev\laptop-apps.py; the Shortcuts page
  keeps only the 17 other shortcuts. Skipped: documents, links, x86 / reset / skinned variants, Office telemetry and
  language tools, PhoneBox itself. Launch checked with Calculator.
- Undo: remove `pcapp-*` shortcuts, the Shortcuts widget's `ids`, and put back
  {"id":"phoneapps","type":"phoneapps","x":0,"y":0,"w":12,"h":6,"options":{"title":"Phone settings (only Settings opens)","confirm":true}}.

## Phone page: P and L (2026-12-05, Panel settings 1.27)
- The Phone page is one Custom HTML widget (dev\phone-page-tile.html, 12 x 6, no card), as the user drew it: Phone
  top left (Settings = Panel settings, Security), inside a line that runs down beside it and turns under it with a
  rounded corner; Laptop fills the rest, round it. PhoneBox won't overlap widgets, hence one widget. MIUI's own
  Settings is no longer on the page (its gear is in the Control center).
- Laptop: the apps chosen to show, with their own icons from Windows (shell IShellItemImageFactory, 48 px PNG).
  "Choose" on the phone shows every app (chosen ones ticked), a tap shows / hides it; on the PC the Start menu entry
  "Panel laptop apps" (PhoneBoxBtBridge.exe --choose) does the same in a window. First choice: Brave.
- How: the PC bridge (pc\LaptopApps.cs) lists the Start menu apps every 10 min, keeps laptop-apps.json and
  laptop-chosen.json next to its exe, and pushes "laptop_apps" (names, shown) and the icons in "laptop_icons_0..9"
  (the agent takes at most 64 KB a pushed value; 145 apps = 544 KB, sent again only when they change; the phone loads
  them all only on reconnect). Three PhoneBox shortcuts take a number (PhoneBox appends it as an argument):
  laptop-open N (--open), laptop-pick N (--pick), phone-app 0|1 (--phone-app: the bridge sends OPEN_APP frame 13 to
  the phone, which opens Panel settings or MIUI Security; a Custom HTML page can't open phone apps itself). Commands
  reach the running bridge on the pipe \\.\pipe\PhoneBoxBtBridge. The 144 pcapp-* shortcuts are gone.
- Set up by dev\phone-page.py. Checked on the PC: open (Calculator), pick on / off, phone-app frame sent.
- Fixed on the way: the first build took the bridge's own `--phone <address>` argument for the new command and quit
  at start (link down for a minute); the command is `--phone-app` now.
- Undo: PhoneBox Phone page back to the phoneapps widget (see the section before), delete the three shortcuts.

## Control center closes properly, Windows notifications on the panel, Shortcuts page deleted (2026-12-05, 1.28-1.29)
- Bug: the Control center could only be closed by a swipe up on the thin strip below its tiles, so it looked stuck.
  Now (1.28) a swipe up anywhere closes it (over the tiles too; sliders keep their own drags), a tap beside the tiles
  closes it, it closes itself after 30 s untouched, and when another app comes to the front.
- Windows notifications on the panel while the phone is linked (PC bridge pc\Notifications.cs, phone 1.29): the
  bridge reads new toasts every 1.5 s (UserNotificationListener: Windows answers "Allowed" to this desktop app) and
  sends each as a note card: app name, the app's own icon, the text, blue, "Laptop" tag; a newer one from the same app
  replaces the older. Read only: nothing on the laptop is changed or removed (the user wants the desktop and its
  settings left alone; a build that removed forwarded toasts, ending their banners after about a second, was undone).
  Meant for gaming: in a full-screen game Windows' own "when playing a game" Do not disturb rule (the user's setting)
  holds the banners back, and they come to the panel. Left out: Claude and ChatGPT/Codex toasts (their hooks' cards
  already come). Link down: nothing is read.
- Hiding the desktop banner completely was tried and dropped: the shell's quiet hours (WNF state, what Do not disturb
  used to be) were set on while linked, but this Windows build (26300) still showed banners (user's A/B test: both
  popped up). The only other way is changing each app's banner setting in the registry; the user does not want
  Windows settings changed, so the banner shows briefly. The bridge puts quiet hours back off once if an earlier build
  left them on (file dnd-by-bridge); value read back 0, as before the tests.
- PC bridge build: pc\build.ps1 (csc with Windows' own WinMetadata for the notification API).
- Shortcuts page deleted with the 12 shortcuts only it used (Terminal, Files, VS Code, Browser, Spotify, Calculator,
  Settings, Snip, Task Manager, Mute, Screen Off, Lock); the media keys and the Phone page's three stay. Saved for a
  restore in dev\restore\shortcuts-page.json.
- The link stays Bluetooth only (user restated): the "Wi-Fi connection" dialog seen once is PhoneBox's own, its
  address 127.0.0.1 is the Bluetooth bridge; it was cancelled, nothing changed.

## Cover stuck on the music note (2026-12-05)
- YouTube Music (Brave web app) showed the note placeholder, and the Home clock's battery stopped updating too. The
  cover was there (PhoneBox art 15, pushed as media_art); the 544 KB of laptop app icons (laptop_icons_0..9) had
  stopped every pushed value from reaching the phone (with them deleted, cover and battery came at once).
- Fix: the bridge pushes icons only for the apps shown on the Phone page, at most 150 KB in all (now 5 KB); in Choose
  mode the others get a letter (the PC's "Panel laptop apps" window still shows every icon). Chunk format
  {"idx":[index],"i":[icon]}. The cover works for any player that gives Windows one (PhoneBox /api/art); one that
  gives none keeps the note.

## Application page, icons by letter in Choose (2026-12-05)
- PhoneBox page "Phone" renamed "Application" (title only; id still phone).
- Choose mode has letter chips (All, A..Z, #). Picking a letter runs the new shortcut laptop-icons L (bridge
  --icons L): the bridge pushes that letter's icons as "laptop_icons_pick" (one value under 60 KB; letter S: 15 icons,
  54 KB) for 3 minutes or until Done (laptop-icons 0). The page keeps icons it got while open, so "All" shows those.
  Every Choose / letter also makes the bridge read the Start menu again, so a newly installed app is listed (with its
  icon) at once; otherwise it is read every 10 minutes.
- Choose moved next to the "Laptop" title: a tap at the page's top right corner reaches PhoneBox's own connection
  button (it showed "Saved. Connecting…" and once the "Wi-Fi connection" dialog; the address stays 127.0.0.1, the
  Bluetooth bridge).

## Notifications page (2026-12-05)
- New PhoneBox page "Notifications" (id notifs, after Home; one Custom HTML widget, dev\notifs-page-tile.html, set up
  by dev\notifs-page.py): the notifications that reached the panel, newest first, in two columns, like the desktop's
  notification centre without snooze or mute. Each: the app's own icon, name (Windows blue, Claude orange, Codex
  white), time, text (3 lines, a tap shows all), x to remove; "Open on laptop" for Windows ones (laptop-open N);
  "Clear all" next to the title (away from PhoneBox's top right corner button).
- PC bridge NotifHistory.cs keeps the list (50 at most) in notif-history.json next to its exe, so it survives
  restarts; Windows notifications (Notifications.cs) and the agents' notes (WatchPanel, icon from the Claude / ChatGPT
  desktop app) go in when they reach the phone. Pushed as "notif_list" and "notif_icons", each under 60 KB (now 4 KB).
  Shortcut notif-clear N (--notif N): 0 clears all, N removes one.
- Checked: a test toast and a WhatsApp message listed with icons; removing one through notif-clear worked.

## All icons in Choose, clean-up (2026-12-05, Panel settings 1.30)
- Choose showed icons only for "A": it asked the PC for the first letter only. Now, while Choose is open, the page
  asks for every letter in turn (about one a second, a tapped letter first) and keeps the icons; it puts arriving icons
  on the tiles in place instead of drawing the list again (a tap in progress stays). The PC still holds one letter at a
  time: "laptop_icons_pick", and "laptop_icons_pick2" when a letter is over 60 KB (W: 18 icons, 58 + 17 KB). New apps:
  every Choose / letter reads the Start menu again, so they are listed with their icons.
- Clean-up: no method or class was left uncalled (checked by scanning every declaration; the remaining ones are
  Android callbacks). Removed as features gone: the MIUI "Volume" quick tile (VolumeTile, ic_tile_volume; MIUI's own
  Control center can't be reached since the panel's replaced it; also taken out of sysui_qs_tiles), the
  PanelGestures accessibility-list migration, the lock task leftovers, the one-time quiet hours undo in the PC bridge
  (it ran), dev\annotate-screen.ps1 (early design canvas) and pc\pair-phone.ps1 (PC-started pairing never worked).
- Phone app caches cleared (`pm trim-caches`); no stale PhoneBox copy in the Claude app's LocalCache.
- Smoke test after: Control center opens / closes, phone-app opens Settings, Notifications page lists with icons.

## Link back after the laptop's Bluetooth goes off and on; Home <-> Application swipe (2026-12-05)
- Readings froze, then the "PC not connected" clock, and the link never came back by itself after the laptop's
  Bluetooth was turned off and on (14:05; also what an adapter reset does). Cause: Windows drops the bridge's SDP record
  with the radio, while the bridge's listener waits for ever; the phone's service lookup then finds nothing ("PC not
  reachable (read failed ... ret: -1)" every 15 s; logcat: bt_sdp process_service_search_attr_rsp). A bridge restart
  brought it back in 11 s.
- Fix (PC bridge): with no link for 20 s the listener and its SDP record are made again, every 20 s until the phone
  connects (log: "no link for 20 s: listening again ...", once per outage). While Bluetooth is off the listener can't be
  made: logged once ("server: ...; retry every 5 s"), tried every 5 s. Deployed; link up in 1 s after the deploy.
  Tested: laptop Bluetooth off/on at 14:34 -> link down 14:34:23, adapter back 14:34:32, listening again 14:34:42, link up 14:34:51 (28 s, no restart); panel stream live after.
- Manual way back (old builds): `Stop-Process -Name PhoneBoxBtBridge -Force`, then start the Startup shortcut
  "PhoneBox BT Bridge" (from a normal PowerShell window or Explorer, not from the Claude app).
- Swipe: Home is the first page and Application the last; PhoneBox's wrap-around between them (a quick sideways swipe off
  the end) is done by its own touch listeners, which never see touches inside a Custom HTML widget. Application is one
  such widget and Home's top two tiles are too, so the wrap only worked from Home's CPU / GPU / RAM / network row.
  The clock, Now playing and Phone page tiles now do the wrap themselves with PhoneBox's rule (under 0.7 s, at least
  40 px, mostly sideways; a sideways-scrolling row keeps its swipe): Home, swipe right -> Application
  (`phonebox.goto('phone')`); Application, swipe left -> Home (`goto('home')`). The other way the pager turns the page
  as before. Put in with the new dev	iles.py (backup of the settings before in the scratchpad).
- Tested on the phone with adb swipes: before, Application swipe left and Home clock swipe right did nothing; after, both
  wrap, Now playing too, and a left swipe on the Home clock still goes to Notifications.
- Also seen, not changed: the link dropped and came back within 1-2 s several times earlier today (bridge log "link
  closed by phone" / "aborted by the software in your host machine"), each after up to 12 s without data, when the
  readings freeze. Cause not found yet (the phone's log had rolled over).

## Readings drop when the PC is gone; one approval card only (2026-12-05, Panel settings 1.31)
- Readings froze, never dropped: PhoneBox keeps the last data it had (D.state, quotas, sessions, processes, media) when
  nothing more comes, by design, and its app can't be changed. While linked they did update every second (60 s of
  screenshots: CPU / network tiles changed every frame; the live stream reopens every 61 s as PhoneBox does on "Wi-Fi").
- Home bottom row: PhoneBox's four stat tiles (CPU, GPU, RAM, NETWORK) are one Custom HTML widget now,
  dev\stats-tile.html (id stats-custom, x 0 y 4 w 12 h 2), drawn like PhoneBox's (label, value, detail, 90-sample chart)
  from the same readings. A sample counts only while fresh (pc.seq changes): none for 3 s -> every value 0, charts
  fall, detail "No data from the PC" in red; the next sample brings them back. A tap on CPU / RAM opens Processes; it
  does the Home -> Application wrap swipe too. Set up by dev\home-stats.py (the four tiles as they were:
  dev\restore\home-stats.json; `python -I dev\home-stats.py backup.json --undo` puts them back).
- Home Now playing (media-tile.html): no new state for 3 s -> "Nothing playing", empty volume. Clock tile: its link dot
  goes red then too. Both count only new states (the agent's ts): PhoneBox hands its last state to the tiles again when
  it goes offline, which had kept the dot green.
- Every other page (AI quotas, Sessions, System, Processes, Music): Panel settings 1.31 (IdleClock) starts PhoneBox's
  panel afresh 3 s into an outage (link down or PhoneBox not answering on the PC), once, and only while PhoneBox is in
  front (else when it comes back; the Control center's window events say which app is in front). A fresh panel has
  only its saved layout: System's charts empty, AI quotas "Quota data arrives once the computer is connected", Home 0 /
  "Waiting for the PC"; all fill in by themselves about 10-15 s after the PC is back. A drop shorter than 3 s restarts
  nothing. The panel comes back on Home. Tested by stopping the PC bridge: restart 3.1 s after the link went
  (logcat "PC gone: PhoneBox's panel started afresh"), System refilled after relink.
- Two cards for one question / permission: PhoneBox drew its own card (green Allow) as soon as the agent's event came,
  and the panel's card covered it up to 2 s later (the PC bridge polled /api/approvals every 2 s); answering the panel's
  card took both away. Now the PC bridge reads the agent's own live stream on its local port for events
  (WatchAgentEvents): a new request sends CARD_SOON (new frame 14) at once, and the phone puts up the card's dim cover
  (ApprovalShield) before PhoneBox has fetched and drawn its card; the panel's card replaces the cover. After an answer
  the panel's card stays 0.7 s, until PhoneBox's has gone too. Screen recordings of a test card (`echo panel test`,
  denied): before, PhoneBox's green card showed 0.2 s before the panel's and 0.15 s after it; after, not in any frame.
  The bridge's local requests also skip the proxy lookup now (WebRequest.DefaultWebProxy = null).
- Android SDK for phone builds downloaded again into devndroid-sdk (build-tools_r34-windows.zip, platform-29_r05.zip
  from dl.google.com, SHA-1 checked against Google's repository2-3.xml); not in git.

## Setup script for another laptop (2026-12-05)
- dev\setup\setup-laptop.ps1 (PowerShell only; the JSON work is a small C# class it compiles, as PowerShell's wrapped objects
  can't be written back by the serializer). On the new laptop, from a normal PowerShell window, phone on USB:
  1. PhoneBox 0.10.11: left alone when it answers; started if installed; else PhoneBox's own setup.ps1 from the v0.10.11
     tag (it checks the zip's SHA-256 and installs the phone app over USB).
  2. Bridge: btbridge\pc\build.ps1, then deploy.ps1 -Phone 74:15:75:00:29:35 (new parameter: the shortcut's arguments).
  3. PhoneBox settings from dev\setup\panel-profile.json: pages (all tiles inline), shortcuts ({BRIDGE_EXE} -> that
     laptop's bridge), display, night, weather, codexBar, claude (without extraCredentialDirs); LAN on 8766, PhoneBox
     restarted when that changed. Settings before: dev\setup\backup-settings-<time>.json (not in git).
  4. Hooks: PhoneBox's POST /api/claude/hook and /api/codex/hook, and the phone-notify.ps1 entries in
     ~/.claude/settings.json and ~/.codex/hooks.json when missing (*.panel-setup.bak once before).
  5. Phone: adb (PATH, Android SDK, WinGet platform-tools or scrcpy) tells it the laptop's Bluetooth address (from the
     Bluetooth PAN adapter); once PhoneBox on the phone shows that laptop's panel, the phone's USB serial goes into
     ignoredDeviceSerials.
  Then it lists what is left by hand (Bluetooth pairing if missing, PhoneBox's host 127.0.0.1, Codex /hooks trust).
- panel-profile.json exported from this laptop (`-Export`): 10 pages, 10 shortcuts, no tokens or passwords; pages equal
  to the live ones. Re-export after changing the panel.
- Tested here, run as a one-time task outside the Claude app with -Yes: every step ran and changed nothing but the
  bridge restart (link back in about 2 s) and the phone opening Panel settings (the address step); hook groups in
  ~/.claude/settings.json unchanged (PhoneBox's own hook install rewrites the file, keeping settings.json.phonebox.bak).
  Not tested on a second laptop.

## Weather over Bluetooth, Music page without its clock (2026-12-05, Panel settings 1.32)
- "Weather unavailable": PhoneBox fetches the forecast from Open-Meteo on the phone itself, which has no internet, and
  its fallback through the agent (/api/proxy) is allowed over USB only, not over LAN (the bridge's port 8766).
- Checked first over the cable: a test HTTPS proxy on the PC (adb reverse) set as the phone's proxy got PhoneBox's
  CONNECT api.open-meteo.com:443 and the forecast showed, although the phone has no network at all. Without an
  exclusion list PhoneBox's own link (127.0.0.1:8766) went through the proxy too. Test undone (the global proxy cleared
  with `settings put global http_proxy :0`).
- Panel settings 1.32 (WebTunnel.java): an HTTPS proxy on 127.0.0.1:8899, the phone's system proxy (device owner,
  setRecommendedGlobalProxy, exclusions localhost and 127.0.0.1). It takes only CONNECT api.open-meteo.com:443 /
  air-quality-api.open-meteo.com:443 (anything else: 403) and carries it over the link as an OPEN_WEB stream (frame
  15); the PC bridge checks the same two hosts and connects. TLS stays between PhoneBox and Open-Meteo.
- Tested: from the phone `CONNECT api.open-meteo.com:443` -> 200, `CONNECT www.google.com:443` -> 403; a forced fetch
  (latitude nudged by 0.0000001 and put back) made the bridge connect to Open-Meteo and the 7-day forecast showed;
  the panel's own link stayed direct.
- Undo: `adb shell settings put global http_proxy :0` (clears the system proxy; Panel settings sets it again at its next
  start unless the WebTunnel.applyProxy call is taken out).
- Music page: the clock widget removed at the user's request; the 7-day forecast now fills the right column (x 8 y 0
  w 4 h 6). Undo: {"id":"clock","type":"clock","x":8,"y":0,"w":4,"h":2,"options":{"status":false,"weather":false}}
  and the forecast back to y 2 h 4. dev\setup\panel-profile.json exported again.

## Application page: bigger laptop apps, dividers (2026-12-05)
- Laptop apps (dev/phone-page-tile.html, #apps only): 10 to a full-width row instead of 11, 6 beside the Phone box
  instead of 7; icons 8.4vh -> 10.4vh, names 2.7vh -> 2.9vh, a 0.6vw gap between tiles (tile 9.1vw). The Phone box
  (Settings, Security) is unchanged. Checked on the phone, also in Choose mode (rows of 10). Profile re-exported.
- Then the rows beside the Phone box didn't line up with the full rows below. Now one column (--col, 9.7vw: tile +
  gap) sets both: the Phone box is exactly 3 columns wide, so the apps beside it sit in columns 4-10 (7 beside it,
  10 below); the box is as tall as two rows of apps (48.5vh), its line just above the third row; Settings and
  Security are centred in it, same size as before.
- Dividers as the user drew them: a second line beside the Phone box's own (an SVG drawn from the box's measured
  place: down the gap beside it, round its corner, under it level with the line under the rows beside it, to the
  left edge, then down that edge); a line between Settings and Security; thin grid lines between the laptop apps
  (between columns and rows, none at the end of a row or under the last row; set again on every redraw and resize).
  Tiles are now exactly one column wide (no gap), so the lines meet. Checked on the phone, also in Choose mode.
- 9 apps across and 3 rows to the screen: --col 10.9vw, --row 29.3vh (the title row plus 3 rows fill the height;
  more scroll). The Phone box is 3 columns by 2 rows, so 6 apps sit beside it; icons 12.4vh, names 3.1vh, centred in
  their cells. Phone apps the same size. Checked on the phone (Choose mode: full rows of 9).

## Music page: the Home player, bigger; live video preview tried and dropped (2026-12-05, Panel settings 1.33-1.34)
- PhoneBox's own media widget on the Music page showed the raw source "BRAVE._CRX_AGIMNAKNMLDOOML.USERDATA". It is now the
  same Custom HTML player as Home (dev\media-tile.html, id music-custom, x 0 y 0 w 8 h 6; set up by dev\music-page.py, the old
  widget kept in dev\restore\music-media.json, --undo): the app's name ("Brave"), and on this taller tile a bigger layout -
  the cover across the top (YouTube's thumbnail for a video), the song, the position, the controls and volume on one row.
- Live video of the laptop's YouTube was built and tried, then removed at the user's request (no change to the laptop's
  own settings, no lasting cost):
  - Proven: a sandboxed Custom HTML tile may show an MJPEG stream from http://127.0.0.1 (served by the phone app), and
    the whole path worked (PC bridge -> frames over the link -> phone -> Music page).
  - But the video itself never came: PrintWindow of Brave's YouTube window gave the page with a blank blur where the
    video is; a screen capture gives whatever covers the window; Windows.Graphics.Capture (stand-alone test, the window
    behind the Claude app) delivered 1 frame in 6 s, again without the video, as Brave stops drawing a covered window,
    and it added about 60 MB of memory. Live video would need Brave changed (no overlays, drawing covered windows).
  - Removed again: VideoPreview.cs (PC), VideoServer.java (phone, 1.34), the frame types and the player's video code.

## Clean-up after the video preview (2026-12-05)
- Audit: no video code left (PC bridge, phone app 1.34, live tiles, setup profile; the phone listens only on 8766 and
  8899); protocol frames 1-15 match the code on both sides; every shortcut and pushed value is in use.
- Removed at the user's choice: the 3 PhoneBox firewall rules ("PhoneBox agent (Private, TCP 8766)" from the PAN days
  and two Windows-made "phoneboxagent.exe" rules allowing any inbound TCP/UDP on Public networks; the bridge uses
  loopback, which the firewall does not filter - if Windows asks to allow PhoneBox again, Cancel); the stale copy of
  changes.md on the phone (/sdcard/Download/redmi9c-panel); the design/ screenshots (from before most changes; the
  older notes above that point at design\current refer to them); local backups and logs in dev\setup and pc; the test
  leftovers in the session's temp folder (194 MB: SDK zips, PhoneBox source copy, screenshots, test servers).
- Kept at the user's choice: the hidden Focus and World pages; two unused constants in the phone app
  (ControlCenter.UNAVAILABLE, Lockdown.PHONEBOX_MAIN) and the player tile's unused id "pos".

## Home: today's weather under the date (2026-12-07)
- The Home clock tile (dev\clock-tile.html) has a row under the date: icon, the temperature now, the condition, today's
  high and low, and today's chance of rain (e.g. "29° Light drizzle ↑33° ↓24° 💧98%"). It reads PhoneBox's own forecast
  (Open-Meteo, the same as the 7-day tile, over the weather tunnel); hidden while there is none. The time is a little
  smaller (44vh, was 50vh) to make room. Checked on the phone.

## Music page renamed "Media & Weather" (2026-12-07)
- The page holds the media player and the 7-day forecast, so its title is now "Media & Weather" (icon unchanged; its
  id stays `music`, which dev\music-page.py uses). Undo: set the page's title back to "Music" in PhoneBox's settings.

## Deck page; two taps to open or run (2026-12-07)
- New page "Deck" after Application (dev\deck-tile.html, one Custom HTML widget 12 x 6; set up by dev\deck-page.py,
  --undo removes it): PhoneBox's own shortcuts as big keys, 5 to a row, 3 rows to the screen (more scroll). No new app:
  keys are made and changed on the laptop in PhoneBox's settings page (Shortcuts): label, colour, emoji or picture, and
  what they do (a program, file or address, keys, text, a macro). The PC bridge (pc\Deck.cs) reads them every 5 s and,
  when they changed, pushes "deck_keys" (pictures as 96-px PNGs, under 60 KB in all), leaving out the panel's own
  shortcuts (media keys, notif-clear, laptop-*, phone-app). Empty: the page says where to make keys.
- Two taps: a Deck key, and every app on the Application page (laptop apps, Settings, Security), runs only on a second
  tap within 3 s; the first lights it up ("Tap again"). PhoneBox's own shortcut grid can't ask twice (it has a long
  press only), hence the own tile. Choose mode on the Application page stays one tap (it only shows / hides apps).
- Wrap-around: Deck is the last page now. Home's tiles (clock, Now playing, stats) jump to the Deck on a quick swipe
  right; the Deck jumps to Home on a swipe left; the Application page no longer jumps (the pager goes to the Deck).
- Fixed on the way: the Media & Weather page's player (the same file as Home's) also jumped on a swipe right; now it
  does that only on Home.
- Tested on the phone: a temporary test key (F24) lit up on one tap and ran on two (PhoneBox's log: "shortcut: Test
  key"), then deleted; Application: one tap selected Settings and nothing opened, two taps opened it; swipes Home ->
  Deck, Deck -> Home, Deck -> Application, Application -> Deck, Media & Weather -> Processes.

## Deck guide (2026-12-07)
- DECK.md: how to add and change Deck keys in PhoneBox's settings page (Shortcuts), with examples (a video editor,
  OBS streaming by hotkeys and a macro, websites, folders, snips), written from the settings page of PhoneBox 0.10.13
  (the agent has updated itself from 0.10.11).

## Accounts
A Google and a Mi account were signed in to enable "Install via USB". Device-owner (full kiosk lock)
needs zero accounts: sign out of both before `dpm set-device-owner`.

## Restore
One package: `adb shell cmd package install-existing <package>`
Glance: `adb shell pm enable com.miui.android.fashiongallery`
Everything: factory reset.
