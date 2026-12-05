"""PhoneBox's Phone page as "Phone | Laptop":
  left   Apps (this device), titled "Phone"
  middle a thin vertical line (Custom HTML, no card)
  right  "Laptop": every app of the PC's Start menu (Custom HTML, dev\\laptop-apps-tile.html)
Each laptop app becomes a PhoneBox shortcut "pcapp-<name>" (cmd shell:AppsFolder\\<AppID>, as PhoneBox's own VS Code
shortcut). The Shortcuts page keeps showing only the shortcuts that are not laptop apps. Run again after installing apps.

Usage: python -I laptop-apps.py <startapps.json> <backup.json>
  startapps.json: Get-StartApps | Sort-Object Name | Select-Object Name, AppID | ConvertTo-Json
"""
import json, os, re, sys, urllib.request

API = 'http://127.0.0.1:8765/api/settings'
HERE = os.path.dirname(os.path.abspath(__file__))
# Start menu entries that are not apps to open: documents, links, settings tools of other apps, duplicate variants
SKIP = {
    'Git FAQs (Frequently Asked Questions)', 'What is new in the latest version', 'User Guide',
    'Install Additional Tools for Node.js', 'Keutamaan Bahasa Office', 'Log Telemetri untuk Office',
    'Power Automate Troubleshooter', 'VLC media player - reset preferences and cache files', 'VLC media player skinned',
    'Skype for Business Recording Manager', 'Windows PowerShell (x86)', 'Windows PowerShell ISE 5.1 (x86)',
    'ODBC Data Sources (32-bit)', 'AMD Bug Report Tool', 'Spreadsheet Compare', 'PhoneBox',
}
SKIP_WORDS = re.compile(r'uninstall|readme|release notes|license|documentation|website|on the web|changelog', re.I)

raw = open(sys.argv[1], encoding='utf-8-sig').read()
start = [a for a in json.loads(raw) if (a.get('Name') or '').strip() and (a.get('AppID') or '').strip()]
web = lambda appid: '._crx_' in appid  # a browser's installed web app (Brave, Chrome)
counts = {}
for a in start: counts[a['Name'].strip()] = counts.get(a['Name'].strip(), 0) + 1
apps, names = [], set()
for a in start:
    name, appid = a['Name'].strip(), a['AppID'].strip()
    if name in SKIP or SKIP_WORDS.search(name) or appid.startswith('http'):
        continue
    if counts[name] > 1 and web(appid):  # the same name as an installed app: the web version says so
        name += ' (web)'
    while name in names:
        name += ' (2)'
    names.add(name)
    slug = re.sub(r'[^a-z0-9]+', '-', name.lower()).strip('-')[:48] or 'app'
    sid = 'pcapp-' + slug
    while any(x['id'] == sid for x in apps):
        sid += '-2'
    # an absolute path runs as it is; anything else through the shell's apps folder (UWP, Start menu links, PWAs)
    cmd = appid if re.match(r'^[A-Za-z]:\\', appid) else 'shell:AppsFolder\\' + appid
    apps.append({'id': sid, 'name': name, 'cmd': cmd})

s = json.load(urllib.request.urlopen(API))
json.dump(s, open(sys.argv[2], 'w', encoding='utf-8'), ensure_ascii=False)  # backup of the settings before

# shortcuts: the laptop apps replace any earlier pcapp-* ones; the others stay as they are
others = [x for x in s['shortcuts'] if not x['id'].startswith('pcapp-')]
palette = ['#2563eb', '#0d9488', '#7c3aed', '#db2777', '#ea580c', '#16a34a', '#0891b2', '#ca8a04', '#dc2626', '#4f46e5']
s['shortcuts'] = others + [{'id': a['id'], 'label': a['name'], 'color': palette[i % len(palette)], 'cmd': a['cmd'], 'toggle': False}
                           for i, a in enumerate(apps)]

# the Shortcuts page: only the shortcuts that are not laptop apps (it showed all of them before)
for p in s['pages']:
    for w in p.get('widgets', []):
        if w['type'] == 'shortcuts':
            w.setdefault('options', {})['ids'] = [x['id'] for x in others]

tile = open(os.path.join(HERE, 'laptop-apps-tile.html'), encoding='utf-8').read()
tile = re.sub(r'^<!--.*?-->\s*', '', tile, flags=re.S)
tile = tile.replace('/*APPS*/[]', json.dumps([{'id': a['id'], 'n': a['name']} for a in apps], ensure_ascii=False))
line = ('<style>html,body{height:100%;margin:0}body{display:flex;justify-content:center;padding:5vh 0;box-sizing:border-box}'
        'i{width:2px;border-radius:1px;background:linear-gradient(#ffffff00,#ffffff38 12%,#ffffff38 88%,#ffffff00)}</style><i></i>')

phone = next(p for p in s['pages'] if p['id'] == 'phone')
old = {w['id']: w for w in phone['widgets']}
apps_opts = dict(old.get('phoneapps', {}).get('options', {}))
apps_opts.update({'title': 'Phone', 'search': False})
phone['widgets'] = [
    {'id': 'phoneapps', 'type': 'phoneapps', 'x': 0, 'y': 0, 'w': 4, 'h': 6, 'options': apps_opts},
    {'id': 'phone-laptop-line', 'type': 'html', 'x': 4, 'y': 0, 'w': 1, 'h': 6, 'options': {'html': line, 'transparent': True}},
    {'id': 'laptop-apps', 'type': 'html', 'x': 5, 'y': 0, 'w': 7, 'h': 6, 'options': {'html': tile}},
]

req = urllib.request.Request(API, data=json.dumps(s).encode('utf-8'), method='PUT', headers={'Content-Type': 'application/json'})
print(urllib.request.urlopen(req).status, len(apps), 'laptop apps')
