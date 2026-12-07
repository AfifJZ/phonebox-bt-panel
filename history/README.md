# history

Records of the project's first build, on a Redmi 9C (M2006C3MG, MIUI 12, Android 10). Kept for reference; none of
it is needed to set up the panel on another phone (see `INSTALL.md`).

- `redmi9c-changes.md` — everything changed on that phone and its PC, in order, with undo commands. Parts of it
  describe features that were removed later (a MIUI-style Settings copy, a control center, a camera band, a Security
  button).
- `remove-round3.sh` — the apps removed from that phone (`pm uninstall -k --user 0`; undo: `cmd package
  install-existing <package>`). For other phones use Universal Android Debloater (INSTALL.md, 8.5).
- `restore-finddevice.sh` — the recovery after removing `com.xiaomi.finddevice`, which made MIUI's system restart in a
  loop. Do not remove that package on Xiaomi phones.
- `shortcuts-page.json` — PhoneBox's own Shortcuts page and its keys, as they were before the Deck page replaced them.
