# 从 doc/images/icon.png 生成 Eric输入法 的启动图标
# 用法：powershell -ExecutionPolicy Bypass -File D:\EricIME\scripts\gen_icon.ps1
Add-Type -AssemblyName System.Drawing
$root = if (Test-Path "$PSScriptRoot\..\fcitx5-android\settings.gradle.kts") { Resolve-Path "$PSScriptRoot\..\fcitx5-android" } else { Resolve-Path "$PSScriptRoot\.." }
$src = [System.Drawing.Image]::FromFile("$root\doc\images\icon.png")
$res = "$root\app\src\main\res"

function Save-Icon([int]$size, [string]$path, [string]$shape) {
    $bmp = New-Object System.Drawing.Bitmap $size, $size
    $g = [System.Drawing.Graphics]::FromImage($bmp)
    $g.SmoothingMode = 'AntiAlias'
    $g.InterpolationMode = 'HighQualityBicubic'
    $g.PixelOffsetMode = 'HighQuality'
    $g.Clear([System.Drawing.Color]::Transparent)
    $gp = New-Object System.Drawing.Drawing2D.GraphicsPath
    if ($shape -eq 'round') {
        $gp.AddEllipse(0, 0, $size - 1, $size - 1)
    } elseif ($shape -eq 'rounded') {
        $r = [int]($size * 0.18); $d = $r * 2; $e = $size - 1
        $gp.AddArc(0, 0, $d, $d, 180, 90); $gp.AddArc($e - $d, 0, $d, $d, 270, 90)
        $gp.AddArc($e - $d, $e - $d, $d, $d, 0, 90); $gp.AddArc(0, $e - $d, $d, $d, 90, 90)
        $gp.CloseFigure()
    } else {
        $gp.AddRectangle((New-Object System.Drawing.Rectangle 0, 0, $size, $size))
    }
    $g.SetClip($gp)
    $g.DrawImage($src, 0, 0, $size, $size)
    $g.Dispose()
    New-Item -ItemType Directory -Force (Split-Path $path) | Out-Null
    $bmp.Save($path, [System.Drawing.Imaging.ImageFormat]::Png)
    $bmp.Dispose()
}

$densities = @{ mdpi = 48; hdpi = 72; xhdpi = 96; xxhdpi = 144; xxxhdpi = 192 }
foreach ($d in $densities.Keys) {
    $s = $densities[$d]
    foreach ($name in 'ic_launcher', 'ic_launcher_debug') { Save-Icon $s "$res\mipmap-$d\$name.png" 'rounded' }
    foreach ($name in 'ic_launcher_round', 'ic_launcher_round_debug') { Save-Icon $s "$res\mipmap-$d\$name.png" 'round' }
}
# 自适应图标（Android 8+）用的方形原图，72dp 可见区域 × 4（xxxhdpi）
Save-Icon 288 "$res\drawable-nodpi\ic_eric_icon_image.png" 'square'
$src.Dispose()
"done"
