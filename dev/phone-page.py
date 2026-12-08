"""PhoneBox's Phone page as one Custom HTML widget (dev\\phone-page-tile.html): Phone top left, Laptop round it.

Shortcuts it needs (PhoneBox appends the number a tap sends as the last argument; the agent checks the range):
  laptop-open  PhoneBoxBtBridge.exe --open N      opens laptop app N
  laptop-pick  PhoneBoxBtBridge.exe --pick N      shows / hides laptop app N on the phone
  laptop-move  PhoneBoxBtBridge.exe --move N      N = F*1000+T: the shown app at place F moves to place T
  phone-app    PhoneBoxBtBridge.exe --phone-app N  0 the phone's Panel settings (sent back to the phone)
  laptop-icons PhoneBoxBtBridge.exe --icons L     Choose mode: the icons of letter L's apps (1 A .. 26 Z, 27 others; 0 done)
The per-app shortcuts "pcapp-*" of the first Laptop list go; the Shortcuts page keeps showing only the others.

Usage: python -I phone-page.py <backup.json>
"""
import json, os, re, sys, urllib.request

API = 'http://127.0.0.1:8765/api/settings'
HERE = os.path.dirname(os.path.abspath(__file__))
EXE = os.path.join(os.environ['LOCALAPPDATA'], 'PhoneBox', 'bt-bridge', 'PhoneBoxBtBridge.exe')
OWN = {'laptop-open': ('Open laptop app', '--open', 999), 'laptop-pick': ('Show / hide laptop app', '--pick', 999),
       'laptop-move': ('Move laptop app', '--move', 999999),
       'phone-app': ('Open phone app', '--phone-app', 0), 'laptop-icons': ('Laptop icons for choosing', '--icons', 27)}

s = json.load(urllib.request.urlopen(API))
json.dump(s, open(sys.argv[1], 'w', encoding='utf-8'), ensure_ascii=False)  # backup of the settings before

others = [x for x in s['shortcuts'] if not x['id'].startswith('pcapp-') and x['id'] not in OWN]
s['shortcuts'] = others + [{'id': k, 'label': v[0], 'color': '#2dd4bf', 'cmd': EXE, 'args': v[1], 'toggle': False,
                            'value': {'min': 0, 'max': v[2], 'step': 1}} for k, v in OWN.items()]
for p in s['pages']:
    for w in p.get('widgets', []):
        if w['type'] == 'shortcuts':
            w.setdefault('options', {})['ids'] = [x['id'] for x in others]

tile = open(os.path.join(HERE, 'phone-page-tile.html'), encoding='utf-8').read()
tile = re.sub(r'^<!--.*?-->\s*', '', tile, flags=re.S)
phone = next(p for p in s['pages'] if p['id'] == 'phone')
phone['widgets'] = [{'id': 'phone-page', 'type': 'html', 'x': 0, 'y': 0, 'w': 12, 'h': 6,
                     'options': {'html': tile, 'transparent': True}}]

req = urllib.request.Request(API, data=json.dumps(s).encode('utf-8'), method='PUT', headers={'Content-Type': 'application/json'})
print(urllib.request.urlopen(req).status, len(s['shortcuts']), 'shortcuts')
