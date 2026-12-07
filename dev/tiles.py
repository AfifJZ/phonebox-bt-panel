"""Puts the Custom HTML tiles' current HTML from this folder into PhoneBox (only each widget's html; layout, shortcuts
and everything else stay). phone-page.py and notifs-page.py set those pages up in the first place.

  home   clock-custom  clock-tile.html
  home   media-custom  media-tile.html
  home   stats-custom  stats-tile.html   (set up by home-stats.py)
  music  music-custom  media-tile.html   (the same player, bigger; set up by music-page.py)
  notifs notifs-page   notifs-page-tile.html
  phone  phone-page    phone-page-tile.html
  deck   deck-custom   deck-tile.html    (set up by deck-page.py)

Usage: python -I tiles.py <backup.json>   (the settings before are saved there)
"""
import json, os, re, sys, urllib.request

API = 'http://127.0.0.1:8765/api/settings'
HERE = os.path.dirname(os.path.abspath(__file__))
FILES = {'clock-custom': 'clock-tile.html', 'media-custom': 'media-tile.html', 'stats-custom': 'stats-tile.html',
         'music-custom': 'media-tile.html',
         'notifs-page': 'notifs-page-tile.html', 'phone-page': 'phone-page-tile.html',
         'deck-custom': 'deck-tile.html'}

s = json.load(urllib.request.urlopen(API))
json.dump(s, open(sys.argv[1], 'w', encoding='utf-8'), ensure_ascii=False)  # backup of the settings before

changed = []
for p in s['pages']:
    for w in p.get('widgets', []):
        if w.get('type') == 'html' and w['id'] in FILES:
            html = open(os.path.join(HERE, FILES[w['id']]), encoding='utf-8').read()
            html = re.sub(r'^<!--.*?-->\s*', '', html, flags=re.S)  # the file's own notes stay out of the panel
            if w.setdefault('options', {}).get('html') != html:
                w['options']['html'] = html
                changed.append(w['id'])

if changed:
    req = urllib.request.Request(API, data=json.dumps(s).encode('utf-8'), method='PUT', headers={'Content-Type': 'application/json'})
    print(urllib.request.urlopen(req).status, 'updated:', ', '.join(changed))
else:
    print('nothing to update')
