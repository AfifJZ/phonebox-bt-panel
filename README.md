# redmi9c-panel

A Redmi 9C (M2006C3MG, MIUI 12.0.23, Android 10) turned into a pure [PhoneBox](https://github.com/ersinkoc/phonebox)
control panel for this PC: phone features removed, device-owner restrictions with PhoneBox as the home app, and a
Bluetooth link to the PC instead of a cable or Wi-Fi.

- `changes.md` — everything changed on the phone and the PC, with undo commands. Start here.
- `DECK.md` — how to add and change the Deck page's keys yourself (in PhoneBox's settings page).
- `dev/btbridge/` — the Bluetooth bridge (`PROTOCOL.md`):
  - `phone/` — "Panel settings" Android app (package `panel.btbridge`): RFCOMM link, lockdown, camera band, idle and
    offline clock, agent note cards, agent-coloured approval cards, the weather's way out (an HTTPS proxy for
    Open-Meteo only, over the link); MIUI-style settings screens (Panel settings, and
    a landscape "Settings"); its own MIUI-style Control center (swipe down on the right of the top edge). Build:
    `phone\build.ps1` (needs a JDK and `dev\android-sdk` with build-tools 34 and platform 29; the SDK is not in git). `phone\btbridge.keystore` signs the app: the
    device-owner app can only be updated with this same key, so keep it.
  - `pc/` — `PhoneBoxBtBridge.cs` (compile:
    `pc\build.ps1`, which runs the csc that comes with Windows),
    `deploy.ps1` installs it with the hook script into `%LOCALAPPDATA%\PhoneBox\bt-bridge` and restarts it.
- `dev/setup/setup-laptop.ps1` — sets up another laptop for the panel in one go: PhoneBox (installed with its own
  setup if missing), the Bluetooth bridge, the pages / tiles / shortcuts from `dev/setup/panel-profile.json`, LAN on
  8766, the Claude Code / Codex hooks, and points the phone (on USB) at that laptop. Run it from a normal PowerShell
  window on the new laptop, in a clone of this repository: `powershell -ExecutionPolicy Bypass -File dev\setup\setup-laptop.ps1`.
  `-Export` (on the laptop the panel works with) refreshes panel-profile.json after the panel changed; `-PhoneOnly`
  moves the phone to the laptop it runs on. The phone links to one laptop at a time.
- `dev/claude-hooks/phone-notify.ps1` — Claude Code / Codex hook: the agent's message as a card on the phone.
- `dev/clock-tile.html`, `dev/media-tile.html` — PhoneBox Custom HTML widgets: the Home clock, and the media player
  (Home's Now playing, and the Music page's bigger player).
- `dev/stats-tile.html`, `dev/home-stats.py` — Home's CPU / GPU / RAM / NETWORK row, whose readings drop to 0 when no
  fresh data comes (`python -I dev\home-stats.py backup.json`, `--undo` for PhoneBox's own tiles).
- `dev/deck-tile.html`, `dev/deck-page.py` — the Deck page after Application: PhoneBox's own shortcuts as big keys (made
  in PhoneBox's settings page, Shortcuts; the PC bridge's `pc\Deck.cs` sends them), run on a second tap.
- `dev/music-page.py` — the Music page's player: the same as Home's (dev/media-tile.html), bigger (`--undo` for
  PhoneBox's own media widget).
- `dev/tiles.py` — puts the Custom HTML tiles' HTML from `dev/` into PhoneBox after an edit (clock, Now playing,
  Home row, Notifications, Phone page; only their HTML changes): `python -I dev	iles.py backup.json`.
- `dev/notifs-page.py`, `dev/notifs-page-tile.html` — PhoneBox's Notifications page (the list lives in the PC
  bridge, `pc\NotifHistory.cs`).
- `dev/phone-page.py`, `dev/phone-page-tile.html` — PhoneBox's Phone page: Phone (Settings, Security) top left, the
  chosen laptop apps with their own icons round it (`python -I dev\phone-page.py backup.json`). The PC bridge
  (`pc\LaptopApps.cs`) lists the Start menu apps and pushes them; Start menu "Panel laptop apps" chooses them on the PC.
- `dev/restore-finddevice.sh`, `dev/remove-round3.sh` — phone recovery and debloat records.

Installing an app update on the phone (USB debugging on: Settings > Additional settings > Developer options):
`adb install -r -t dev\btbridge\phone\out\btbridge.apk`.
