# Draws the Deck's screen capture key pictures (256 x 256 PNG, transparent) into this folder: a big white symbol
# (camera, video camera, folder) with a small coloured badge in the bottom right saying which kind (whole screen, area,
# window, …). Symbols from Windows 11's own icon font, Segoe Fluent Icons (Windows 10: Segoe MDL2 Assets).
# Run: powershell -ExecutionPolicy Bypass -File dev\deck-icons\make-icons.ps1
$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.Drawing
$here = $PSScriptRoot
$fontName = if (Test-Path "$env:WINDIR\Fonts\SegoeIcons.ttf") { 'Segoe Fluent Icons' } else { 'Segoe MDL2 Assets' }

# glyphs of that font
$camera = [char]0xE722; $video = [char]0xE714; $folder = [char]0xE8B7
$full = [char]0xE740; $area = [char]0xE7A8; $window = [char]0xE737; $record = [char]0xE7C8

# file, base symbol, badge symbol, badge colour
$icons = @(
    @('cap-shot-screen', $camera, $full, '#0EA5E9'),
    @('cap-shot-area', $camera, $area, '#14B8A6'),
    @('cap-shot-window', $camera, $window, '#6366F1'),
    @('cap-rec-area', $video, $area, '#EF4444'),
    @('cap-rec-app', $video, $window, '#DC2626'),
    @('cap-folder-shots', $folder, $camera, '#E5B84B'),
    @('cap-folder-videos', $folder, $video, '#E5B84B')
)

function Draw-Centered($g, [string]$text, [System.Drawing.Font]$font, [System.Drawing.Brush]$brush, [System.Drawing.RectangleF]$box) {
    $f = New-Object System.Drawing.StringFormat
    $f.Alignment = 'Center'; $f.LineAlignment = 'Center'
    $g.DrawString($text, $font, $brush, $box, $f)
}

foreach ($i in $icons) {
    $bmp = New-Object System.Drawing.Bitmap 256, 256
    $g = [System.Drawing.Graphics]::FromImage($bmp)
    $g.SmoothingMode = 'AntiAlias'; $g.TextRenderingHint = 'AntiAliasGridFit'
    $g.Clear([System.Drawing.Color]::Transparent)
    # the symbol, white, a little up and left to make room for the badge
    $big = New-Object System.Drawing.Font($fontName, 184, [System.Drawing.GraphicsUnit]::Pixel)
    Draw-Centered $g $i[1] $big ([System.Drawing.Brushes]::White) (New-Object System.Drawing.RectangleF(-14, -10, 250, 250))
    # the badge: a coloured circle with a dark ring, its symbol in white
    $c = [System.Drawing.ColorTranslator]::FromHtml($i[3])
    $g.FillEllipse((New-Object System.Drawing.SolidBrush([System.Drawing.Color]::FromArgb(255, 11, 17, 20))), 140, 140, 116, 116)
    $g.FillEllipse((New-Object System.Drawing.SolidBrush($c)), 147, 147, 102, 102)
    $small = New-Object System.Drawing.Font($fontName, 56, [System.Drawing.GraphicsUnit]::Pixel)
    Draw-Centered $g $i[2] $small ([System.Drawing.Brushes]::White) (New-Object System.Drawing.RectangleF(147, 149, 102, 102))
    if ($i[0] -eq 'cap-rec-app') { # a red recording dot on the window badge's corner
        $g.FillEllipse([System.Drawing.Brushes]::White, 212, 140, 40, 40)
        $g.FillEllipse((New-Object System.Drawing.SolidBrush([System.Drawing.Color]::FromArgb(255, 239, 68, 68))), 218, 146, 28, 28)
    }
    $g.Dispose()
    $bmp.Save((Join-Path $here ($i[0] + '.png')), [System.Drawing.Imaging.ImageFormat]::Png)
    $bmp.Dispose()
}
Write-Host "drew $($icons.Count) pictures in $here"
