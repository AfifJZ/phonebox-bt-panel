# Editing the Deck page yourself

The Deck page on the panel shows PhoneBox's **shortcuts**. You make and change them on the laptop, in PhoneBox's own
settings page. No other app is needed, and nothing has to be rebuilt: a saved change shows on the panel within a few
seconds. On the panel a key runs on the **second tap** (the first tap lights it up and says "Tap again").

## Open the editor

1. On the laptop, open PhoneBox's settings: click the PhoneBox icon in the taskbar's tray, or open
   **http://127.0.0.1:8765** in a browser.
2. In the list on the left, under **Layout**, click **Shortcuts**.
3. You see all keys. **Click a key** to edit it, **drag** keys to change their order (the Deck shows them in this order),
   or click **New shortcut** to add one.
4. When you are done, click **Save** at the top. **Revert** throws away what you have not saved yet.

> Leave these 11 keys alone (don't delete them or change their Id): Previous, Play/Pause, Next, Volume down, Volume up,
> Clear notification, Open laptop app, Show / hide laptop app, Move laptop app, Open phone app, Laptop icons for choosing. They run the
> panel's player, Notifications and Application pages. The Deck does not show them.

## Decks: groups of keys

The Deck page shows one **deck** at a time. The chips at the top right of the page switch between them (one tap),
for example **Shortcuts** for everyday keys and **Stream** for streaming. The dashed **+** chip reminds you how to
make a new one.

A key's deck comes from the start of its **Label**:

| Label in PhoneBox | Deck | Name on the key |
|---|---|---|
| `Screenshot` | Shortcuts | Screenshot |
| `[Stream] Go live` | Stream | Go live |
| `[Stream] Scene: Camera` | Stream | Scene: Camera |
| `[Editing] DaVinci` | Editing | DaVinci |

- A label without `[...]` at the start goes to **Shortcuts**.
- **To make a new deck**, give a key a label starting with `[Deck name]`, then **Save**. Its chip shows up a few
  seconds later. A deck name can be up to 24 characters.
- **To move a key** to another deck, change the name in brackets. **To remove a deck**, move or delete all its keys.
- Decks appear in the order of their first key in the Shortcuts list; keys keep their order within a deck. Drag keys
  in PhoneBox's list to change both.
- The page remembers the chosen deck while it is open; after PhoneBox restarts it may show the first deck again.

### Example: a Stream deck

1. New shortcut → Label `[Stream] Go live`, Icon 🔴, What it does: **Press keys** `ctrl+shift+f9` (the hotkey you
   gave *Start Streaming* in OBS, see [Streaming with OBS](#streaming-with-obs)). **Save**.
2. New shortcut → Label `[Stream] End stream`, Icon ⏹️, **Press keys** `ctrl+shift+f10`. **Save**.
3. On the panel's Deck page a **Stream** chip appears next to **Shortcuts**. Tap it to see the two keys.

## The screen capture keys

The Deck comes with seven keys in **Shortcuts**, all using Windows' own tools (nothing to install):

| Key | Keys it presses | What happens |
|---|---|---|
| Screenshot | `win+printscreen` | The whole screen, saved to Pictures › Screenshots (the screen dims for a moment). |
| Screenshot area | `win+shift+s` | Snipping Tool: drag an area. It is copied; click its notification to save it. |
| Screenshot window | `win+alt+printscreen` | Game Bar: the window in front, saved to Videos › Captures. |
| Record area | `win+shift+r` | Snipping Tool: drag an area (or choose full screen in its bar), then **Start**; **Stop** on its bar. Windows 11 only. |
| Record app (start / stop) | `win+alt+r` | Game Bar: starts recording the app in front, a second run stops it. Records one app, not the desktop; saved to Videos › Captures. |
| Screenshots folder | `explorer.exe shell:Screenshots` | Opens the screenshots folder. |
| Recordings folder | `explorer.exe shell:My Video` | Opens the Videos folder (Captures and Screen Recordings are in it). |

- Game Bar keys need Game Bar on: Windows Settings → Gaming → Xbox Game Bar.
- For recording the **whole desktop**, or recording and streaming with more control, use OBS (see
  [Streaming with OBS](#streaming-with-obs)).
- To put these keys (and their pictures) back on any PC: `python -I dev\deck-capture.py backup.json`. Their
  pictures are in `dev\deck-icons` (drawn by `make-icons.ps1` there: a big symbol with a small badge).

## The fields of a key

| Field | What to put there |
|---|---|
| **Label** | The name on the key, e.g. `DaVinci`, `Go live`. |
| **Icon (emoji)** | One emoji, e.g. 🎬 📡 🔴 🎙️ 🖥️. Press **Win + .** to open Windows' emoji picker. A key that runs a program shows that program's own icon instead, unless you upload a picture. |
| **Custom icon image** | A picture instead of the emoji: **Upload…** a PNG (512 KB max). Save the key once first. Use PNG: the Deck can't show WEBP or SVG pictures (it shows the emoji then). |
| **Icon size** | Default, Medium, Large, or Maximum (fills the key). |
| **Colour** | The key's colour on the panel. |
| **What it does** | See below. |
| **On / off key** | For keys that switch something on and off; PhoneBox remembers the state. The Deck does not show the state (PhoneBox's own Shortcut grid does). |
| **Long press runs** | Not used by the Deck (the Deck always asks for two taps). |
| **Test** | Runs the key on the laptop right away, to try it before you save. |
| **Delete** | Removes the key. |

### What it does

- **Run a program, file or address**: fill **Command** with the program, file, folder or web address; **Arguments** and
  **Working folder** when the program needs them. Anything the Windows Run dialog (Win + R) accepts works. **Pick a
  preset…** fills in common ones: Windows Terminal, File Explorer, a web address, a Store app, Windows Settings, Screen
  snip, Task Manager, toggle mute, turn the monitors off, lock the PC.
- **Press keys**: a key combination. Join keys with `+`, several presses with commas, e.g. `ctrl+shift+s` or
  `win+shift+s`. Names: Ctrl, Shift, Alt, Win, letters, digits, F1–F24, enter, tab, esc, space, arrows, home, end,
  pageup, pagedown, delete, numpad keys, playpause, next, prev, mute, volumeup, volumedown.
- **Type text**: types the text into the window in front.
- **Run a macro (several steps)**: one step per line, from top to bottom:
  - `keys:ctrl+shift+m` press keys · `text:Hello` type text · `paste:Hello` paste text (keeps your clipboard)
  - `wait:300` wait 300 ms (max 10000) · `page:home` switch the panel to a page (its id, number, `next` or `prev`)
  - `shortcut:id` run another key (its Id, shown at the bottom of its editor)
  - `if:running:obs64` … `else` … `endif` run lines only when a program runs (also `muted`, `!` to reverse)
- **Cycle through other keys**: each tap runs the next key of a list.

## Examples

### A video editing app (DaVinci Resolve, Premiere, CapCut…)

1. New shortcut → Label `DaVinci`, Icon 🎬, a colour.
2. What it does: **Run a program, file or address**.
3. Command: the program's path. To find it: Start menu → right-click the app → **Open file location** → right-click the
   shortcut → **Properties** → copy **Target**. For example
   `C:\Program Files\Blackmagic Design\DaVinci Resolve\Resolve.exe`.
   - An app from the Microsoft Store (no .exe path): in PowerShell run
     `Get-StartApps | Where-Object Name -like '*CapCut*'`, copy its **AppID**, and put `shell:AppsFolder\<AppID>` in
     Command (the preset "Store app" does the same).
4. **Test**, then **Save**. Tip: the Application page can show it too (its Choose button), but there each app is a
   launcher only; on the Deck you can also give it keys or macros.

### Streaming with OBS

- **Open OBS**: Run a program → Command `C:\Program Files\obs-studio\bin\64bit\obs64.exe`, Working folder
  `C:\Program Files\obs-studio\bin\64bit` (OBS needs its own folder as the working folder).
- **Start / stop the stream**: in OBS, **Settings → Hotkeys**, give *Start Streaming* a combination such as
  `Ctrl+Shift+F9` and *Stop Streaming* `Ctrl+Shift+F10`. Then make two keys: Press keys `ctrl+shift+f9`
  (Label `Go live`, 🔴) and `ctrl+shift+f10` (Label `End stream`, ⏹️). OBS hotkeys work while OBS is in the background.
- **Recording, scenes, mute mic**: the same way: give it a hotkey in OBS, then a Press keys key.
- One key that opens OBS and starts streaming: a macro:
  ```
  if:!running:obs64
  shortcut:<id of your Open OBS key>
  wait:5000
  endif
  keys:ctrl+shift+f9
  ```

### Other useful keys

| Key | What it does | Setting |
|---|---|---|
| 🌐 YouTube | open a website | Run → Command `https://www.youtube.com` |
| 📁 Projects | open a folder | Run → preset File Explorer, Arguments `D:\Projects` |
| ✂️ Snip | screenshot of an area | Press keys `win+shift+s` (or the Screen snip preset) |
| 🔇 Mute | mute the laptop | preset "Built-in: toggle mute" |
| 🔒 Lock | lock the laptop | preset "Built-in: lock the PC" |
| 🖥️ Desktop | show the desktop | Press keys `win+d` |
| 📋 Email sign-off | type a block of text | Type text |

## If a key does nothing

- Press **Test** in the editor: if nothing happens on the laptop either, the command or keys are wrong.
- A program path with spaces goes in Command as it is (no quotes needed); its options go in Arguments.
- Did you click **Save**? The panel only shows saved keys.
- The panel says "PC not connected": the Bluetooth link is down, so nothing can run.
