"""Home's bottom row: PhoneBox's four "stat" tiles (CPU, GPU, RAM, NETWORK) become one Custom HTML widget,
dev\\stats-tile.html (id stats-custom, x 0 y 4 w 12 h 2, no card), whose readings drop to 0 when no fresh data comes.
The four tiles as they were are kept in dev\\restore\\home-stats.json; --undo puts them back.

Usage: python -I home-stats.py <backup.json> [--undo]
"""
import json, os, re, sys, urllib.request

API = 'http://127.0.0.1:8765/api/settings'
HERE = os.path.dirname(os.path.abspath(__file__))
RESTORE = os.path.join(HERE, 'restore', 'home-stats.json')

s = json.load(urllib.request.urlopen(API))
json.dump(s, open(sys.argv[1], 'w', encoding='utf-8'), ensure_ascii=False)  # backup of the settings before
home = next(p for p in s['pages'] if p['id'] == 'home')

if '--undo' in sys.argv[2:]:
    old = json.load(open(RESTORE, encoding='utf-8'))
    home['widgets'] = [w for w in home['widgets'] if w['id'] != 'stats-custom'] + old
else:
    stats = [w for w in home['widgets'] if w['type'] == 'stat']
    if stats:
        os.makedirs(os.path.dirname(RESTORE), exist_ok=True)
        json.dump(stats, open(RESTORE, 'w', encoding='utf-8'), ensure_ascii=False, indent=1)
    tile = open(os.path.join(HERE, 'stats-tile.html'), encoding='utf-8').read()
    tile = re.sub(r'^<!--.*?-->\s*', '', tile, flags=re.S)
    home['widgets'] = [w for w in home['widgets'] if w['type'] != 'stat' and w['id'] != 'stats-custom'] + [
        {'id': 'stats-custom', 'type': 'html', 'x': 0, 'y': 4, 'w': 12, 'h': 2, 'options': {'html': tile, 'transparent': True}}]

req = urllib.request.Request(API, data=json.dumps(s).encode('utf-8'), method='PUT', headers={'Content-Type': 'application/json'})
print(urllib.request.urlopen(req).status, [w['id'] for w in home['widgets']])
