param([string]$Kind = 'stop', [string]$Source = 'claude')
# AI coding agent hook (Claude Code, Codex): shows the agent's notification as a full-screen card on the phone panel.
# Reads the hook's JSON on stdin and leaves a note on the local PhoneBox agent as the pushed value "phone_note_<time>"
# (10-minute TTL). The Bluetooth bridge (PhoneBoxBtBridge.exe) sends it to the phone, where Panel settings draws it in
# the agent's colour with its logo (NoteCard.java), and removes it from the agent.
# Prints nothing and always exits 0, so it never changes what the agent does.
#   -Kind stop          "Finished"  + Claude's / Codex's whole last message
#   -Kind notification  "Needs you" + the notification text (Claude Code; permission prompts are left out, as
#                       PhoneBox's PermissionRequest hook already shows them as a card)
#   -Kind prompt        the user went on in that session on the computer: its note leaves the phone
#   -Source claude | codex   colour and logo on the phone (Claude orange, Codex white)
$ErrorActionPreference = 'SilentlyContinue'
$agent = 'http://127.0.0.1:8765'
$maxText = 6000

try {
    [Console]::InputEncoding = [Text.Encoding]::UTF8
    $in = [Console]::In.ReadToEnd() | ConvertFrom-Json
} catch { exit 0 }
if (-not $in) { exit 0 }
$sessionId = [string]$in.session_id

function Get-Clean([string]$text) {
    # light markdown clean-up for reading on the phone; line breaks stay
    if (-not $text) { return '' }
    $bullet = '$1' + [char]0x2022 + ' '
    $t = $text -replace "`r", ''
    $t = $t -replace '(?m)^[ \t]*```.*$', ''
    $t = $t -replace '\[([^\]]*)\]\([^)]*\)', '$1'
    $t = $t -replace '\*\*|__|`', ''
    $t = $t -replace '(?m)^[ \t]{0,3}#{1,6}[ \t]*', ''
    $t = $t -replace '(?m)^([ \t]*)[-*][ \t]+', $bullet
    $t = $t -replace '(?m)^[ \t]*\|?[ \t]*:?-{3,}[-:| \t]*$', ''
    $t = $t -replace "\n{3,}", "`n`n"
    $t = $t.Trim()
    if ($t.Length -gt $maxText) { $t = $t.Substring(0, $maxText - 1).TrimEnd() + [char]0x2026 }
    return $t
}

function Send-Note($note) {
    $key = 'phone_note_' + (Get-Date).ToUniversalTime().ToString('yyyyMMddHHmmssfff') + '_' + (Get-Random -Maximum 65535).ToString('x4')
    $json = $note | ConvertTo-Json -Compress
    Invoke-RestMethod -Method Post -Uri "$agent/api/push/$($key)?ttl=600" -ContentType 'application/json; charset=utf-8' `
        -Body ([Text.Encoding]::UTF8.GetBytes($json)) -TimeoutSec 3 | Out-Null
}

if ($Kind -eq 'prompt') {
    if ($sessionId) { try { Send-Note @{ clear = $sessionId } } catch { } }
    exit 0
}

# the session's name as PhoneBox's AI sessions list shows it (the desktop app's title), else the folder name
$name = $null
try {
    $work = Invoke-RestMethod -Uri "$agent/api/work" -TimeoutSec 3
    $s = @($work.sessions) | Where-Object { $_.id -eq "$($Source):$sessionId" -or ($sessionId -and $_.id -like "$($Source):*$sessionId*") } | Select-Object -First 1
    if ($s -and $s.name) { $name = [string]$s.name }
} catch { }
if (-not $name -and $in.cwd) { $name = Split-Path -Leaf ([string]$in.cwd) }

if ($Kind -eq 'notification') {
    $type = [string]$in.notification_type
    $wanted = @('idle_prompt', 'agent_needs_input', 'elicitation_dialog', 'elicitation_url_dialog')
    if ($type -and $wanted -notcontains $type) { exit 0 }
    if (-not $type -and ([string]$in.message) -match 'permission') { exit 0 }
    $text = Get-Clean ([string]$in.message)
    if (-not $text) { $text = 'Waiting for you.' }
    $what = 'needs'
} else {
    $last = [string]$in.last_assistant_message
    if (-not $last) { $last = [string]$in.'last-assistant-message' }
    $text = Get-Clean $last
    if (-not $text) { $text = 'Finished its turn.' }
    $what = 'finished'
}

try {
    Send-Note @{ source = $Source; kind = $what; session = $name; sessionId = $sessionId; text = $text
                 at = [DateTimeOffset]::UtcNow.ToUnixTimeMilliseconds() }
} catch { }
exit 0
