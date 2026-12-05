# Installs the PC side of the phone panel into PhoneBox's own folder, %LOCALAPPDATA%\PhoneBox\bt-bridge:
#   PhoneBoxBtBridge.exe  the Bluetooth bridge (from out\), started at login by the Startup shortcut
#                         "PhoneBox BT Bridge.lnk", which this script points there (its arguments are kept)
#   phone-notify.ps1      the Claude Code / Codex hook script (from ..\..\claude-hooks)
#   Start menu "Panel laptop apps"  PhoneBoxBtBridge.exe --choose (the laptop apps the phone shows)
# then (re)starts the bridge. PhoneBox's uninstaller removes that folder as well: the bridge only serves PhoneBox.
# Run it outside the Claude desktop app (its writes to AppData are redirected into its own package), for example
# from a normal PowerShell window: powershell -ExecutionPolicy Bypass -File deploy.ps1
# -Phone AA:BB:CC:DD:EE:FF  only that paired phone may connect (the shortcut's arguments become --phone ... --agent-port 8766);
#                           without it the shortcut keeps its arguments, or gets --agent-port 8766 (any paired phone)
param([string]$Phone)
$ErrorActionPreference = 'Stop'
$here = $PSScriptRoot
$dest = Join-Path $env:LOCALAPPDATA 'PhoneBox\bt-bridge'
Start-Transcript (Join-Path $here 'deploy.log') -Force | Out-Null
try {
    $lnkPath = Join-Path ([Environment]::GetFolderPath('Startup')) 'PhoneBox BT Bridge.lnk'
    $shell = New-Object -ComObject WScript.Shell
    $lnk = $shell.CreateShortcut($lnkPath)
    $arguments = if ($Phone) { "--phone $Phone --agent-port 8766" } elseif ($lnk.Arguments) { $lnk.Arguments } else { '--agent-port 8766' }

    New-Item -ItemType Directory -Force $dest | Out-Null
    Get-Process PhoneBoxBtBridge -ErrorAction SilentlyContinue | Stop-Process -Force
    Start-Sleep -Seconds 1
    Copy-Item (Join-Path $here 'out\PhoneBoxBtBridge.exe') $dest -Force
    Copy-Item (Join-Path $here '..\..\claude-hooks\phone-notify.ps1') $dest -Force

    $lnk.TargetPath = Join-Path $dest 'PhoneBoxBtBridge.exe'
    $lnk.Arguments = $arguments
    $lnk.WorkingDirectory = $dest
    $lnk.Save()

    Start-Process (Join-Path $dest 'PhoneBoxBtBridge.exe') -ArgumentList $arguments -WorkingDirectory $dest
    Write-Output "deployed to $dest; shortcut -> $($lnk.TargetPath) $arguments"

    # Start menu: "Panel laptop apps", the PC's window to choose the laptop apps the phone shows
    $menu = Join-Path ([Environment]::GetFolderPath('Programs')) 'Panel laptop apps.lnk'
    $choose = $shell.CreateShortcut($menu)
    $choose.TargetPath = Join-Path $dest 'PhoneBoxBtBridge.exe'
    $choose.Arguments = '--choose'
    $choose.WorkingDirectory = $dest
    $choose.Description = 'Choose the laptop apps shown on the phone panel'
    $choose.Save()
    Write-Output "start menu: $menu"
} finally {
    Stop-Transcript | Out-Null
}
