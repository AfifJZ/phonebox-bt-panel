"""Music page: PhoneBox's own media widget (its source shows as "BRAVE._CRX_AGIMNAKNMLDOOML.USERDATA") becomes the same
Custom HTML player as Home's (dev\\media-tile.html, id music-custom, x 0 y 0 w 8 h 6): the app's name ("Brave"), and,
on this taller tile, the laptop's playing video in the cover's place. The 7-day forecast stays beside it.
PhoneBox's widget as it was is kept in dev\\restore\\music-media.json; --undo puts it back.

Usage: python -I music-page.py <backup.json> [--undo]
"""
import json, os, re, sys, urllib.request

API = 'http://127.0.0.1:8765/api/settings'
HERE = os.path.dirname(os.path.abspath(__file__))
RESTORE = os.path.join(HERE, 'restore', 'music-media.json')

s = json.load(urllib.request.urlopen(API))
json.dump(s, open(sys.argv[1], 'w', encoding='utf-8'), ensure_ascii=False)  # backup of the settings before
music = next(p for p in s['pages'] if p['id'] == 'music')

if '--undo' in sys.argv[2:]:
    music['widgets'] = [w for w in music['widgets'] if w['id'] != 'music-custom'] + json.load(open(RESTORE, encoding='utf-8'))
else:
    old = [w for w in music['widgets'] if w['type'] == 'media']
    if old:
        os.makedirs(os.path.dirname(RESTORE), exist_ok=True)
        json.dump(old, open(RESTORE, 'w', encoding='utf-8'), ensure_ascii=False, indent=1)
    tile = open(os.path.join(HERE, 'media-tile.html'), encoding='utf-8').read()
    tile = re.sub(r'^<!--.*?-->\s*', '', tile, flags=re.S)
    music['widgets'] = [w for w in music['widgets'] if w['type'] != 'media' and w['id'] != 'music-custom'] + [
        {'id': 'music-custom', 'type': 'html', 'x': 0, 'y': 0, 'w': 8, 'h': 6, 'options': {'html': tile, 'transparent': False}}]

req = urllib.request.Request(API, data=json.dumps(s).encode('utf-8'), method='PUT', headers={'Content-Type': 'application/json'})
print(urllib.request.urlopen(req).status, [(w['id'], w['x'], w['y'], w['w'], w['h']) for w in music['widgets']])
