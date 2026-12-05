"""PhoneBox's Notifications page (dev\\notifs-page-tile.html, one Custom HTML widget 12 x 6), placed after Home, and the
shortcut it needs: notif-clear N (PhoneBoxBtBridge.exe --notif N: 0 clears all, N removes notification N; PhoneBox
appends the number). Run again to update the page; the list itself lives in the PC bridge (NotifHistory.cs).

Usage: python -I notifs-page.py <backup.json>
"""
import json, os, re, sys, urllib.request

API = 'http://127.0.0.1:8765/api/settings'
HERE = os.path.dirname(os.path.abspath(__file__))
EXE = os.path.join(os.environ['LOCALAPPDATA'], 'PhoneBox', 'bt-bridge', 'PhoneBoxBtBridge.exe')

s = json.load(urllib.request.urlopen(API))
json.dump(s, open(sys.argv[1], 'w', encoding='utf-8'), ensure_ascii=False)  # backup of the settings before

s['shortcuts'] = [x for x in s['shortcuts'] if x['id'] != 'notif-clear'] + [
    {'id': 'notif-clear', 'label': 'Clear notification', 'color': '#2dd4bf', 'cmd': EXE, 'args': '--notif', 'toggle': False,
     'value': {'min': 0, 'max': 999999, 'step': 1}}]
for p in s['pages']:  # the Shortcuts widget, if any, keeps its own list
    for w in p.get('widgets', []):
        if w['type'] == 'shortcuts' and 'ids' in w.get('options', {}):
            w['options']['ids'] = [i for i in w['options']['ids'] if i != 'notif-clear']

tile = open(os.path.join(HERE, 'notifs-page-tile.html'), encoding='utf-8').read()
tile = re.sub(r'^<!--.*?-->\s*', '', tile, flags=re.S)
widget = {'id': 'notifs-page', 'type': 'html', 'x': 0, 'y': 0, 'w': 12, 'h': 6, 'options': {'html': tile, 'transparent': True}}
page = next((p for p in s['pages'] if p['id'] == 'notifs'), None)
if page is None:
    page = {'id': 'notifs', 'title': 'Notifications', 'icon': '\U0001F514', 'enabled': True, 'widgets': []}
    at = next((i + 1 for i, p in enumerate(s['pages']) if p['id'] == 'home'), len(s['pages']))
    s['pages'].insert(at, page)
page['widgets'] = [widget]

req = urllib.request.Request(API, data=json.dumps(s).encode('utf-8'), method='PUT', headers={'Content-Type': 'application/json'})
print(urllib.request.urlopen(req).status, [p['id'] for p in s['pages'] if p.get('enabled')])
