# PhoneBox BT Bridge — link protocol v1

Purpose: carry the PhoneBox app's HTTPS connections from the phone to the PC agent over one Bluetooth RFCOMM
link, with no data cable and no Wi-Fi. PhoneBox is unchanged: it is given the manual host `127.0.0.1`, connects
to `https://127.0.0.1:8766`, and the bridge carries the bytes. TLS (pinned certificate) and the bearer token stay
end to end between the PhoneBox app and the agent; the bridge never sees plaintext.

```
PhoneBox app --TCP--> 127.0.0.1:8766 [phone: BT Bridge app] ==RFCOMM==> [PC: PhoneBoxBtBridge.exe] --TCP--> 127.0.0.1:8766 agent
```

- RFCOMM service UUID: `7d1f3b2a-5c6e-4f80-9a1b-2c3d4e5f6a70`. The PC registers it in SDP; the phone looks it up.
- The phone connects (client), the PC listens (server). One link at a time; a new link replaces the old one.
- The PC accepts only authenticated (paired) devices and, when configured, only the phone's Bluetooth address.

## Frames

Every frame: `type (1 byte) | stream id (4 bytes, big-endian) | length (2 bytes, big-endian) | payload`.
Payload is at most 8192 bytes.

| type | name  | direction | stream | payload |
|------|-------|-----------|--------|---------|
| 1    | HELLO | both      | 0      | ASCII `PBBT1` |
| 2    | OPEN  | phone→PC  | new id | none: PC opens a TCP connection to the agent |
| 3    | DATA  | both      | id     | bytes of that TCP stream |
| 4    | CLOSE | both      | id     | none: the other side closes that TCP stream |
| 5    | PING  | both      | 0      | none |
| 6    | PONG  | both      | 0      | none |
| 7    | TIME  | PC→phone  | 0      | 8 bytes UTC Unix ms + 2 bytes signed UTC offset (minutes), big-endian |
| 8    | IDLE  | PC→phone  | 0      | 4 bytes: PC keyboard/mouse idle seconds, big-endian (0 while a permission card waits) |
| 9    | NOTE  | PC→phone  | 0      | UTF-8 JSON note for the phone's note card: `{source, kind, session, sessionId, text, at}` or `{clear: sessionId}` |
| 10   | APPROVALS | PC→phone | 0   | UTF-8 JSON `{"agent":true,"now":ms,"items":[...]}` (GET /api/approvals, details cut at 4000 chars) or `{"agent":false}` when PhoneBox does not answer |
| 11   | DECIDE | phone→PC | 0      | UTF-8 JSON `{"id","decision","value"}`: the phone's answer to a waiting request |
| 12   | PANEL | both      | 0      | UTF-8 JSON `{"rotate": bool}`: phone→PC sets PhoneBox's page rotation (Control center "Auto swipe"); PC→phone reports it |
| 13   | OPEN_APP | PC→phone | 0    | UTF-8 JSON `{"app": "settings" \| "security"}`: a tap on PhoneBox's Phone page; the phone opens that app (nothing else) |
| 14   | CARD_SOON | PC→phone | 0   | none: a permission / question card is on its way; the phone covers the screen until the card (APPROVALS) is drawn, at most 3 s |
| 15   | OPEN_WEB | phone→PC | new id | ASCII `host:443`: like OPEN, but the PC connects to that internet host, only api.open-meteo.com or air-quality-api.open-meteo.com |

- NOTE: the hook script `dev\claude-hooks\phone-notify.ps1` leaves notes on the agent as pushed values
  `phone_note_*`; the PC bridge polls GET /api/push every 2 s, sends them oldest first and deletes each one sent.
  `source` is claude | codex (colour and logo), `kind` finished | needs. The PC bridge also sends Windows
  notifications as notes while linked: `{source: "windows", kind: "info", app, sessionId: "win:<AppUserModelId>",
  text, at, icon: PNG data URL}` (pc\Notifications.cs), drawn in blue with the app's icon.
- CARD_SOON: the PC bridge reads the agent's own live stream (GET /api/stream on its local port) for its events; on a
  new request (`approval`) it sends CARD_SOON at once and then the list (APPROVALS), on `approval-done` the list. PhoneBox
  draws its own card only after that event and one more fetch over Bluetooth, so the phone's cover is up first and
  PhoneBox's green card is never seen; after an answer the phone's card stays 0.7 s, until PhoneBox's has gone too.
- APPROVALS is sent on change and on link up; the phone draws the first request as its own card (agent colour,
  buttons on the right) over PhoneBox's, and the note card steps aside while any request waits. `agent:false`
  shows the offline clock ("PhoneBox is not running on the PC") after 20 s, as a lost link does.
- DECIDE: the PC accepts it only for an id in its last APPROVALS frame and only allow | deny | always | skip |
  answer (value up to 4000 chars), then posts `POST /api/approvals/{id}?decision=...` to the agent's local port,
  where the agent checks it against the card like any answer from PhoneBox's phone app, and polls again at once.
- PANEL: the PC reads `display.rotationEnabled` from the agent's settings on link up and after each change and
  sends it; from the phone it accepts only `{"rotate": bool}`, reads the settings fresh, changes that one value and
  writes them back (PUT /api/settings on the local port).

- The PC sends TIME right after HELLO and every 6 hours. The phone (device owner) turns automatic time off and
  sets its clock when it is more than 2 s off; it sets an Etc/GMT zone only when the PC's offset differs.

- OPEN_WEB: the phone has no internet, so its weather (PhoneBox fetches Open-Meteo itself; the agent's fallback proxy
  is allowed over USB only) goes through the phone's HTTPS proxy on 127.0.0.1:8899 (the system proxy, set by the
  device owner, localhost excluded). It takes only `CONNECT <allowed host>:443` and opens an OPEN_WEB stream; the PC
  checks the same two hosts, connects off its read loop (DATA that arrives meanwhile waits), and carries the bytes.
  TLS stays end to end between PhoneBox and Open-Meteo.
- After connecting, each side sends HELLO; a side that gets anything else first drops the link.
- Each side sends PING every 4 s. No frame of any kind for 12 s means the link is dead: close it and every stream.
- Stream ids are chosen by the phone, counting up from 1 per link.
- DATA for an unknown stream id gets a CLOSE back.
