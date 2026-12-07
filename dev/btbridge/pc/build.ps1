# Builds the PC bridge: out\PhoneBoxBtBridge.exe (C# 5, the .NET Framework 4 compiler that comes with Windows).
$here = $PSScriptRoot
$fw = Join-Path $env:WINDIR 'Microsoft.NET\Framework64\v4.0.30319'
$md = Join-Path $env:WINDIR 'System32\WinMetadata'
New-Item -ItemType Directory -Force (Join-Path $here 'out') | Out-Null
Push-Location $here
try {
    & (Join-Path $fw 'csc.exe') /nologo /target:winexe /platform:x64 /optimize+ `
        /r:System.Web.Extensions.dll /r:System.Drawing.dll /r:System.Windows.Forms.dll /r:Microsoft.CSharp.dll /r:System.Core.dll `
        "/r:$fw\System.Runtime.dll" `
        "/r:$md\Windows.UI.winmd" "/r:$md\Windows.Foundation.winmd" "/r:$md\Windows.ApplicationModel.winmd" `
        /out:out\PhoneBoxBtBridge.exe PhoneBoxBtBridge.cs LaptopApps.cs Notifications.cs NotifHistory.cs Deck.cs
    if ($LASTEXITCODE -ne 0) { throw "csc failed ($LASTEXITCODE)" }
    Write-Output "built $here\out\PhoneBoxBtBridge.exe"
} finally { Pop-Location }
