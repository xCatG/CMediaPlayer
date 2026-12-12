# Reproduce the supplied CMediaPlayer mark. Windows PowerShell 7 and Segoe UI.
# By default only writes draft store art into the ignored build directory.
param([switch]$Launcher)
$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.Drawing
$root = Split-Path -Parent $PSScriptRoot
$out = Join-Path $root 'build\play-preview'
New-Item -ItemType Directory -Force -Path $out | Out-Null

function New-PlayerArt([string]$Path, [int]$Width, [int]$Height, [string]$Kind) {
    $icon = $Kind -eq 'icon'
    $format = if ($icon) { [Drawing.Imaging.PixelFormat]::Format32bppArgb } else { [Drawing.Imaging.PixelFormat]::Format24bppRgb }
    $bmp = [Drawing.Bitmap]::new($Width,$Height,$format)
    $g = [Drawing.Graphics]::FromImage($bmp)
    $mint = [Drawing.ColorTranslator]::FromHtml('#77E8CD')
    $pen = [Drawing.Pen]::new($mint, 2.6)
    $pathShape = [Drawing.Drawing2D.GraphicsPath]::new()
    $font = [Drawing.Font]::new('Segoe UI',34,[Drawing.FontStyle]::Bold,[Drawing.GraphicsUnit]::Pixel)
    $style = [Drawing.StringFormat]::new()
    $style.Alignment = $style.LineAlignment = [Drawing.StringAlignment]::Center
    try {
        $g.SmoothingMode = [Drawing.Drawing2D.SmoothingMode]::AntiAlias
        $g.TextRenderingHint = [Drawing.Text.TextRenderingHint]::AntiAliasGridFit
        $g.Clear([Drawing.ColorTranslator]::FromHtml('#0B1017'))
        $scale = [single]($Height / 180)
        $g.ScaleTransform($scale,$scale)
        $center = [single](90 * $Width / $Height)
        if (!$icon) {
            $g.DrawString('CMediaPlayer',$font,[Drawing.Brushes]::White,$center,123,$style)
            $g.TranslateTransform($center,56)
            $g.ScaleTransform(1.6,1.6)
        } else {
            $g.TranslateTransform($center,90)
            $g.ScaleTransform(2.4,2.4)
        }
        $g.TranslateTransform(-54,-53)
        $pathShape.AddArc(27,33,16,16,180,90)
        $pathShape.AddArc(65,33,16,16,270,90)
        $pathShape.AddArc(65,57,16,16,0,90)
        $pathShape.AddArc(27,57,16,16,90,90)
        $pathShape.CloseFigure()
        $g.DrawPath($pen,$pathShape)
        foreach ($part in @(
            @{color='#FF8E92'; points=@(45,41,50,44,50,62,45,65)},
            @{color='#77E8CD'; points=@(53,46,58,49,58,57,53,60)},
            @{color='#88B2FF'; points=@(61,50,67,53,61,56)}
        )) {
            $brush = [Drawing.SolidBrush]::new([Drawing.ColorTranslator]::FromHtml($part.color))
            try {
                [Drawing.PointF[]]$points = for ($i=0; $i -lt $part.points.Count; $i+=2) {
                    [Drawing.PointF]::new($part.points[$i], $part.points[$i + 1])
                }
                $g.FillPolygon($brush,$points)
            } finally { $brush.Dispose() }
        }
        $bmp.Save($Path,[Drawing.Imaging.ImageFormat]::Png)
        "$Width x $Height  $Path"
    } finally {
        $style.Dispose()
        $font.Dispose()
        $pathShape.Dispose()
        $pen.Dispose()
        $g.Dispose()
        $bmp.Dispose()
    }
}

New-PlayerArt (Join-Path $out 'icon.png') 512 512 icon
New-PlayerArt (Join-Path $out 'feature.png') 1024 500 banner
New-PlayerArt (Join-Path $out 'tv-banner.png') 1280 720 banner
if ($Launcher) {
    $widths = [ordered]@{ mdpi=160; hdpi=240; xhdpi=320; xxhdpi=480; xxxhdpi=640 }
    foreach ($density in $widths.Keys) {
        $folder = Join-Path $root "app\src\main\res\drawable-$density"
        New-Item -ItemType Directory -Force -Path $folder | Out-Null
        $width = $widths[$density]
        New-PlayerArt (Join-Path $folder 'tv_banner.png') $width ($width * 9 / 16) banner
    }
}
