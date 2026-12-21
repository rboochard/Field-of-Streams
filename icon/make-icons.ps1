# Generates the Android launcher resources and a preview from the 1024px master icon.
# Run: powershell.exe -NoProfile -ExecutionPolicy Bypass -File artifacts/streamfinder/icon/make-icons.ps1
Add-Type -AssemblyName System.Drawing

$ErrorActionPreference = "Stop"
$appRoot = Split-Path -Parent $PSScriptRoot
$resRoot = Join-Path $appRoot "app\src\main\res"
$srcPath = Join-Path $PSScriptRoot "field-of-streams-icon-1024.png"
if (-not (Test-Path $srcPath)) { throw "Missing master icon: $srcPath" }

$src = [System.Drawing.Image]::FromFile($srcPath)
$bgColor = [System.Drawing.ColorTranslator]::FromHtml("#0B1220")

function Set-HighQuality($g) {
    $g.InterpolationMode = [System.Drawing.Drawing2D.InterpolationMode]::HighQualityBicubic
    $g.PixelOffsetMode = [System.Drawing.Drawing2D.PixelOffsetMode]::HighQuality
    $g.CompositingQuality = [System.Drawing.Drawing2D.CompositingQuality]::HighQuality
    $g.SmoothingMode = [System.Drawing.Drawing2D.SmoothingMode]::HighQuality
}

$attr = New-Object System.Drawing.Imaging.ImageAttributes
$attr.SetWrapMode([System.Drawing.Drawing2D.WrapMode]::TileFlipXY)

# Adaptive icon foreground: 432x432 with the art drawn at 264x264, centered.
# 264px is the 66dp safe zone, so the whole artwork stays visible in every mask.
$fgPath = Join-Path $resRoot "drawable-xxxhdpi\ic_launcher_foreground.png"
$fgDir = Split-Path -Parent $fgPath
if (-not (Test-Path $fgDir)) { New-Item -ItemType Directory -Path $fgDir -Force | Out-Null }
$fg = New-Object System.Drawing.Bitmap(432, 432, ([System.Drawing.Imaging.PixelFormat]::Format32bppArgb))
$g = [System.Drawing.Graphics]::FromImage($fg)
Set-HighQuality $g
$g.Clear([System.Drawing.Color]::Transparent)
$dst = New-Object System.Drawing.Rectangle(84, 84, 264, 264)
$g.DrawImage($src, $dst, 0, 0, $src.Width, $src.Height, [System.Drawing.GraphicsUnit]::Pixel, $attr)
$g.Dispose()
$fg.Save($fgPath, [System.Drawing.Imaging.ImageFormat]::Png)
$fg.Dispose()
Write-Output "Wrote $fgPath (432 x 432)"

# Legacy launcher icons for each density.
$densities = @(
    @{ name = "mdpi"; size = 48 },
    @{ name = "hdpi"; size = 72 },
    @{ name = "xhdpi"; size = 96 },
    @{ name = "xxhdpi"; size = 144 },
    @{ name = "xxxhdpi"; size = 192 }
)
foreach ($d in $densities) {
    $size = $d.size
    $bmp = New-Object System.Drawing.Bitmap($size, $size, ([System.Drawing.Imaging.PixelFormat]::Format32bppArgb))
    $g = [System.Drawing.Graphics]::FromImage($bmp)
    Set-HighQuality $g
    $g.Clear($bgColor)
    $art = [int][math]::Round($size * 264 / 432)
    $off = [int][math]::Floor(($size - $art) / 2)
    $rect = New-Object System.Drawing.Rectangle($off, $off, $art, $art)
    $g.DrawImage($src, $rect, 0, 0, $src.Width, $src.Height, [System.Drawing.GraphicsUnit]::Pixel, $attr)
    $g.Dispose()
    $out = Join-Path $resRoot ("mipmap-{0}\ic_launcher.png" -f $d.name)
    $dir = Split-Path -Parent $out
    if (-not (Test-Path $dir)) { New-Item -ItemType Directory -Path $dir -Force | Out-Null }
    $bmp.Save($out, [System.Drawing.Imaging.ImageFormat]::Png)
    $bmp.Dispose()
    Write-Output "Wrote $out ($size x $size)"
}

# Round preview of what the adaptive launcher icon shows (central 288px of the 432px layers).
$previewPath = Join-Path $PSScriptRoot "field-of-streams-icon-preview.png"
$preview = New-Object System.Drawing.Bitmap(600, 600, ([System.Drawing.Imaging.PixelFormat]::Format32bppArgb))
$g = [System.Drawing.Graphics]::FromImage($preview)
Set-HighQuality $g
$g.Clear([System.Drawing.Color]::Transparent)
$clip = New-Object System.Drawing.Drawing2D.GraphicsPath
$clip.AddEllipse(30, 30, 540, 540)
$g.SetClip($clip)
$g.Clear($bgColor)
$artSize = [int][math]::Round(540 * 264 / 288)
$artOff = [int][math]::Floor((600 - $artSize) / 2)
$artRect = New-Object System.Drawing.Rectangle($artOff, $artOff, $artSize, $artSize)
$g.DrawImage($src, $artRect, 0, 0, $src.Width, $src.Height, [System.Drawing.GraphicsUnit]::Pixel, $attr)
$g.ResetClip()
$g.Dispose()
$clip.Dispose()
$preview.Save($previewPath, [System.Drawing.Imaging.ImageFormat]::Png)
$preview.Dispose()
Write-Output "Wrote $previewPath (600 x 600 round preview)"

$src.Dispose()
$attr.Dispose()
