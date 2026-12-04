# Draws the Redmi 9C's notch, safe area and content margins onto a panel screenshot (landscape, rotation 90).
param([string]$In, [string]$Out)
Add-Type -AssemblyName System.Drawing
$src = [System.Drawing.Bitmap]::FromFile($In)
# extra room on the right to sketch the phone's thick chin bezel (physical, outside the display)
$chin = 70
$bmp = New-Object System.Drawing.Bitmap ($src.Width + $chin + 20), ($src.Height + 60)
$g = [System.Drawing.Graphics]::FromImage($bmp)
$g.SmoothingMode = 'AntiAlias'
$g.Clear([System.Drawing.Color]::FromArgb(255, 245, 245, 245))
$g.DrawImage($src, 10, 10, $src.Width, $src.Height)
$ox = 10; $oy = 10
$font = New-Object System.Drawing.Font('Segoe UI', 13, [System.Drawing.FontStyle]::Bold)
$small = New-Object System.Drawing.Font('Segoe UI', 11)
$red = New-Object System.Drawing.Pen ([System.Drawing.Color]::FromArgb(255, 239, 68, 68)), 3
$amber = New-Object System.Drawing.Pen ([System.Drawing.Color]::FromArgb(255, 245, 158, 11)), 2
$amber.DashStyle = 'Dash'
$cyan = New-Object System.Drawing.Pen ([System.Drawing.Color]::FromArgb(255, 34, 211, 238)), 2
$cyan.DashStyle = 'Dash'
# camera cutout: x 0-55, y 301-419
$g.DrawEllipse($red, $ox + 2, $oy + 318, 50, 84)
$g.DrawRectangle($red, $ox, $oy + 301, 55, 118)
# notch strip (safe-area inset 55 px, full height)
$g.DrawLine($amber, $ox + 55, $oy, $ox + 55, $oy + $src.Height)
# right content edge (14 px margin)
$g.DrawLine($cyan, $ox + $src.Width - 14, $oy, $ox + $src.Width - 14, $oy + $src.Height)
# chin bezel sketch
$chinBrush = New-Object System.Drawing.SolidBrush ([System.Drawing.Color]::FromArgb(255, 20, 20, 20))
$g.FillRectangle($chinBrush, $ox + $src.Width, $oy, $chin, $src.Height)
$white = [System.Drawing.Brushes]::White
$fmt = New-Object System.Drawing.StringFormat
$fmt.FormatFlags = 'DirectionVertical'
$g.DrawString('thick chin (bezel, not screen)', $small, $white, $ox + $src.Width + 22, $oy + 220, $fmt)
$dark = [System.Drawing.Brushes]::Black
$g.DrawString('red: camera dot (cutout 55 x 118 px)   amber: left content edge, 55 px (= notch inset)   cyan: right content edge, 14 px   right of screen: chin bezel', $small, $dark, 10, $src.Height + 22)
$bmp.Save($Out, [System.Drawing.Imaging.ImageFormat]::Png)
$g.Dispose(); $bmp.Dispose(); $src.Dispose()
"saved $Out"
