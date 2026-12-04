# Re-pairs this PC with the phone over Bluetooth (WinRT, Windows PowerShell 5.1).
#   -Unpair  : only remove the existing pairing
#   default  : remove a stale pairing if any, then pair (Windows shows a confirm prompt; the phone shows one too)
param([string]$Address = '74:15:75:00:29:35', [switch]$Unpair)
Add-Type -AssemblyName System.Runtime.WindowsRuntime
$asTask = ([System.WindowsRuntimeSystemExtensions].GetMethods() | Where-Object {
    $_.Name -eq 'AsTask' -and $_.GetParameters().Count -eq 1 -and $_.GetParameters()[0].ParameterType.Name -eq 'IAsyncOperation`1' })[0]
function Await($op, [Type]$t) { $task = $asTask.MakeGenericMethod($t).Invoke($null, @($op)); [void]$task.Wait(90000); $task.Result }
[Windows.Devices.Bluetooth.BluetoothDevice, Windows.Devices.Bluetooth, ContentType = WindowsRuntime] | Out-Null
[Windows.Devices.Enumeration.DeviceInformation, Windows.Devices.Enumeration, ContentType = WindowsRuntime] | Out-Null
[Windows.Devices.Enumeration.DevicePairingResult, Windows.Devices.Enumeration, ContentType = WindowsRuntime] | Out-Null
[Windows.Devices.Enumeration.DeviceUnpairingResult, Windows.Devices.Enumeration, ContentType = WindowsRuntime] | Out-Null

$mac = [Convert]::ToUInt64(($Address -replace ':', ''), 16)
$dev = Await ([Windows.Devices.Bluetooth.BluetoothDevice]::FromBluetoothAddressAsync($mac)) ([Windows.Devices.Bluetooth.BluetoothDevice])
if (-not $dev) { 'device not found'; exit 1 }
$p = $dev.DeviceInformation.Pairing
"device: $($dev.Name)  paired: $($p.IsPaired)"
if ($p.IsPaired) {
    $u = Await ($p.UnpairAsync()) ([Windows.Devices.Enumeration.DeviceUnpairingResult])
    "unpair: $($u.Status)"
    if ($Unpair) { exit 0 }
    Start-Sleep -Seconds 3
    $dev = Await ([Windows.Devices.Bluetooth.BluetoothDevice]::FromBluetoothAddressAsync($mac)) ([Windows.Devices.Bluetooth.BluetoothDevice])
    $p = $dev.DeviceInformation.Pairing
} elseif ($Unpair) { exit 0 }
$r = Await ($p.PairAsync()) ([Windows.Devices.Enumeration.DevicePairingResult])
"pair: $($r.Status)"
