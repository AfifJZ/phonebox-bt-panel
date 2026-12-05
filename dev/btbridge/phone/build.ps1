# Builds BT Bridge (panel.btbridge) without Gradle: javac -> d8 -> aapt2 -> zipalign -> apksigner.
# Output: out\btbridge.apk. Needs a JDK (javac, keytool) and ..\..\android-sdk (build-tools android-14, platforms android-10).
$ErrorActionPreference = 'Stop'
$here = $PSScriptRoot
$sdk = Join-Path $here '..\..\android-sdk' | Resolve-Path
$bt = Join-Path $sdk 'build-tools\android-14'
$jar = Join-Path $sdk 'platforms\android-10\android.jar'
$out = Join-Path $here 'out'
Remove-Item $out -Recurse -Force -ErrorAction SilentlyContinue
New-Item -ItemType Directory -Force "$out\classes", "$out\dex" | Out-Null

function Run([string]$exe, [string[]]$a) {
    & $exe @a
    if ($LASTEXITCODE -ne 0) { throw "$exe failed ($LASTEXITCODE)" }
}

$sources = Get-ChildItem (Join-Path $here 'src') -Recurse -Filter *.java | ForEach-Object FullName
Run javac (@('--release', '8', '-Xlint:-options', '-encoding', 'UTF-8', '-classpath', $jar, '-d', "$out\classes") + $sources)
$classes = Get-ChildItem "$out\classes" -Recurse -Filter *.class | ForEach-Object FullName
Run (Join-Path $bt 'd8.bat') (@('--release', '--min-api', '29', '--lib', $jar, '--output', "$out\dex") + $classes)
Run (Join-Path $bt 'aapt2.exe') @('compile', '--dir', (Join-Path $here 'res'), '-o', "$out\res.zip")
Run (Join-Path $bt 'aapt2.exe') @('link', '-o', "$out\base.apk", '-I', $jar, '--manifest', (Join-Path $here 'AndroidManifest.xml'),
    '--min-sdk-version', '29', '--target-sdk-version', '29', '--version-code', '20', '--version-name', '1.19', "$out\res.zip")

Add-Type -AssemblyName System.IO.Compression, System.IO.Compression.FileSystem
$zip = [System.IO.Compression.ZipFile]::Open("$out\base.apk", 'Update')
try { [void][System.IO.Compression.ZipFileExtensions]::CreateEntryFromFile($zip, "$out\dex\classes.dex", 'classes.dex') }
finally { $zip.Dispose() }

Run (Join-Path $bt 'zipalign.exe') @('-p', '-f', '4', "$out\base.apk", "$out\aligned.apk")

$ks = Join-Path $here 'btbridge.keystore'
if (-not (Test-Path $ks)) {
    $keytool = (Get-Command keytool -ErrorAction SilentlyContinue).Source
    if (-not $keytool) { $keytool = Get-ChildItem 'C:\Program Files\Java' -Recurse -Filter keytool.exe -ErrorAction SilentlyContinue | Select-Object -First 1 -ExpandProperty FullName }
    if (-not $keytool) { throw 'keytool not found (install a JDK)' }
    Run $keytool @('-genkeypair', '-keystore', $ks, '-storepass', 'btbridge', '-keypass', 'btbridge', '-alias', 'btbridge',
        '-keyalg', 'RSA', '-keysize', '2048', '-validity', '10000', '-dname', 'CN=BT Bridge')
}
Run (Join-Path $bt 'apksigner.bat') @('sign', '--ks', $ks, '--ks-pass', 'pass:btbridge', '--key-pass', 'pass:btbridge',
    '--ks-key-alias', 'btbridge', '--out', "$out\btbridge.apk", "$out\aligned.apk")
Run (Join-Path $bt 'apksigner.bat') @('verify', "$out\btbridge.apk")
Write-Host "built $out\btbridge.apk"
