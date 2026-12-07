"""The Deck page, after Application: one Custom HTML widget (dev\\deck-tile.html, id deck-custom, 12 x 6, no card) with
PhoneBox's own shortcuts as big keys that run on a second tap. The keys are made in PhoneBox's settings page
(Shortcuts); the PC bridge (Deck.cs) sends them to the page. --undo removes the page.

Usage: python -I deck-page.py <backup.json> [--undo]
"""
import json, os, re, sys, urllib.request

API = 'http://127.0.0.1:8765/api/settings'
HERE = os.path.dirname(os.path.abspath(__file__))

s = json.load(urllib.request.urlopen(API))
json.dump(s, open(sys.argv[1], 'w', encoding='utf-8'), ensure_ascii=False)  # backup of the settings before
s['pages'] = [p for p in s['pages'] if p['id'] != 'deck']

if '--undo' not in sys.argv[2:]:
    tile = open(os.path.join(HERE, 'deck-tile.html'), encoding='utf-8').read()
    tile = re.sub(r'^<!--.*?-->\s*', '', tile, flags=re.S)
    page = {'id': 'deck', 'title': 'Deck', 'icon': '\U0001F39B️', 'enabled': True,
            'widgets': [{'id': 'deck-custom', 'type': 'html', 'x': 0, 'y': 0, 'w': 12, 'h': 6, 'options': {'html': tile, 'transparent': True}}]}
    at = next((i + 1 for i, p in enumerate(s['pages']) if p['id'] == 'phone'), len(s['pages']))
    s['pages'].insert(at, page)

req = urllib.request.Request(API, data=json.dumps(s).encode('utf-8'), method='PUT', headers={'Content-Type': 'application/json'})
print(urllib.request.urlopen(req).status, [p['id'] for p in s['pages'] if p.get('enabled', True)])
