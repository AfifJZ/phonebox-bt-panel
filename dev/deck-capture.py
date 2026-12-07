"""The Deck's screen capture keys (deck "Shortcuts"): screenshot of the whole screen, an area or the window in front;
recording of an area or of the app in front; the screenshots and recordings folders. Adds them to PhoneBox's shortcuts
(before the others; earlier copies, by id, are replaced) and uploads their pictures from dev\\deck-icons (drawn by
make-icons.ps1 there). All use Windows' own tools, nothing to install:

  Screenshot          Win + PrtScn          whole screen, saved to Pictures\\Screenshots
  Screenshot area     Win + Shift + S       Snipping Tool: drag an area (copied; its notification saves it)
  Screenshot window   Win + Alt + PrtScn    Game Bar: the window in front, saved to Videos\\Captures
  Record area         Win + Shift + R       Snipping Tool: drag an area (or pick full screen), Start / Stop on its bar
  Record app          Win + Alt + R         Game Bar: starts / stops recording the app in front (not the desktop)

Usage: python -I deck-capture.py <backup.json>   (the settings before are saved there)
"""
import json, os, sys, urllib.parse, urllib.request

API = 'http://127.0.0.1:8765/api'
ICONS = os.path.join(os.path.dirname(os.path.abspath(__file__)), 'deck-icons')
KEYS = [
    {'id': 'cap-shot-screen', 'label': 'Screenshot', 'icon': '📸', 'color': '#0ea5e9', 'cmd': 'builtin:keys', 'args': 'win+printscreen'},
    {'id': 'cap-shot-area', 'label': 'Screenshot area', 'icon': '✂️', 'color': '#14b8a6', 'cmd': 'builtin:keys', 'args': 'win+shift+s'},
    {'id': 'cap-shot-window', 'label': 'Screenshot window', 'icon': '🪟', 'color': '#6366f1', 'cmd': 'builtin:keys', 'args': 'win+alt+printscreen'},
    {'id': 'cap-rec-area', 'label': 'Record area', 'icon': '🎬', 'color': '#ef4444', 'cmd': 'builtin:keys', 'args': 'win+shift+r'},
    {'id': 'cap-rec-app', 'label': 'Record app (start / stop)', 'icon': '🔴', 'color': '#dc2626', 'cmd': 'builtin:keys', 'args': 'win+alt+r'},
    {'id': 'cap-folder-shots', 'label': 'Screenshots folder', 'icon': '🖼️', 'color': '#e5b84b', 'cmd': 'explorer.exe', 'args': 'shell:Screenshots'},
    {'id': 'cap-folder-videos', 'label': 'Recordings folder', 'icon': '📼', 'color': '#e5b84b', 'cmd': 'explorer.exe', 'args': 'shell:My Video'},
]
for k in KEYS:
    k['toggle'] = False

s = json.load(urllib.request.urlopen(API + '/settings'))
json.dump(s, open(sys.argv[1], 'w', encoding='utf-8'), ensure_ascii=False)  # backup of the settings before
ids = {k['id'] for k in KEYS}
s['shortcuts'] = KEYS + [x for x in s['shortcuts'] if x['id'] not in ids]
req = urllib.request.Request(API + '/settings', data=json.dumps(s).encode('utf-8'), method='PUT', headers={'Content-Type': 'application/json'})
print(urllib.request.urlopen(req).status, len(KEYS), 'capture keys')

for k in KEYS:
    png = os.path.join(ICONS, k['id'] + '.png')
    if not os.path.exists(png):
        continue
    req = urllib.request.Request(API + '/settings/shortcut-icon?id=' + urllib.parse.quote(k['id']), data=open(png, 'rb').read(),
                                 method='POST', headers={'Content-Type': 'image/png'})
    print(urllib.request.urlopen(req).status, 'picture', k['id'])
