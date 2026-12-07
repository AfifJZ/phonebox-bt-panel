# phonebox-bt-panel

Turn a spare Android phone into a desk panel for your Windows PC, linked over **Bluetooth only**: no USB cable, no
Wi-Fi. The panel itself is [PhoneBox](https://github.com/ersinkoc/phonebox) (PC stats, AI coding sessions and quotas,
media, notifications, shortcuts); this project adds the Bluetooth link and a set of panel pages around it.

Works on any phone with **Android 10 or newer** and Bluetooth, with a Windows 10 / 11 PC.

**To install it, follow [INSTALL.md](INSTALL.md)** — a step-by-step guide that needs no AI and no Android Studio.

## What you get

- **Bluetooth link**: PhoneBox on the phone talks to PhoneBox on the PC through a small app on each side. TLS and
  PhoneBox's key stay end to end; the link only carries bytes. It reconnects by itself after the PC's Bluetooth was
  turned off and on.
- **Live readings that drop when the PC is gone**: within about 3 s of losing the PC every reading empties, so a
  frozen value is never mistaken for a live one; after 20 s a big clock says why (*PC not connected*, *PhoneBox is not
  running on the PC*).
- **Pages**: Home (clock with today's weather, now playing, CPU / GPU / RAM / network), Notifications (the PC's
  Windows notifications), AI quotas, Sessions, System, Processes, Media & Weather, Focus, World, **Application** (your
  PC's apps with their own icons, opened from the phone) and **Deck** (your own keys: programs, key combinations,
  macros; see [DECK.md](DECK.md)). Keys and apps run on a **second tap**, so a stray touch runs nothing.
- **AI agent cards**: Claude Code / Codex messages and permission questions as full-screen cards with answer buttons.
- **Idle clock**: a big clock with the battery when neither the PC nor the phone was used for a few minutes.
- **Panel settings** app on the phone: link status, the choice of PC, brightness, volume, the idle clock, permissions.
- **Optional**: weather for a phone without internet (fetched through the PC), a hidden navigation bar (Android 10
  and older), and device-owner mode (PhoneBox as the fixed home app, lock screen off, phone features blocked, the
  phone's clock set from the PC).

## Folders

| Path | What it is |
|---|---|
| `INSTALL.md` | The install guide. Start here. |
| `DECK.md` | Adding and changing the Deck page's keys yourself. |
| `dev/btbridge/phone/` | The phone app **Panel settings** (`panel.btbridge`), Java, built with `build.ps1` (JDK + two Android SDK ZIPs, no Gradle). |
| `dev/btbridge/pc/` | The PC bridge `PhoneBoxBtBridge.exe`, C#, built with `build.ps1` (the compiler that comes with Windows), installed with `deploy.ps1`. Also lists the PC's apps for the Application page, sends Windows notifications and the Deck keys. |
| `dev/btbridge/PROTOCOL.md` | The Bluetooth link's frames. |
| `dev/setup/setup-laptop.ps1` | Optional: does most of INSTALL.md in one go on a PC; `-Export` saves your panel as `my-profile.json` (not in git), `-PhoneOnly` moves the phone to this PC. |
| `dev/setup/panel-profile.json` | The panel's pages, tiles and shortcuts (no personal data). |
| `dev/*-tile.html` | PhoneBox *Custom HTML* widgets: Home clock, now playing, readings row, Notifications, Application, Deck. |
| `dev/*.py` | Put one page or the tiles into PhoneBox (`python -I dev\tiles.py backup.json` after editing a tile). |
| `dev/claude-hooks/phone-notify.ps1` | Claude Code / Codex hook that sends the agent's messages to the phone. |
| `history/` | Records of the first build on a Redmi 9C. Not needed for other phones. |

## Credits and licence notes

PhoneBox is by [ersinkoc](https://github.com/ersinkoc/phonebox) (MIT). This project does not change PhoneBox; it uses
its local API and Custom HTML widgets. Tested with PhoneBox 0.10.11.
