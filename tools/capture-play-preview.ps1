# Capture only the home screen and built-in demo from a named disposable test AVD.
param(
    [Parameter(Mandatory)][ValidatePattern('^emulator-\d+$')][string]$Serial,
    [Parameter(Mandatory)][string]$AvdName,
    [Parameter(Mandatory)][ValidateSet('phone','tablet','tv')][string]$Form,
    [string]$Sdk = $env:ANDROID_HOME
)
$ErrorActionPreference = 'Stop'
if (!$Sdk) { $Sdk = Join-Path $env:LOCALAPPDATA 'Android\Sdk' }
$adb = Join-Path $Sdk 'platform-tools\adb.exe'
$pkg = 'com.cattailsw.mediaplayer'
$dir = Join-Path (Split-Path -Parent $PSScriptRoot) 'build\play-preview'
Add-Type -AssemblyName System.Drawing

function Invoke-PreviewDevice {
    $result = & $adb -s $Serial @args
    if ($LASTEXITCODE) { throw "ADB error $LASTEXITCODE" }
    $result
}

function Read-PreviewScreen([string]$Text) {
    $raw = (Invoke-PreviewDevice exec-out uiautomator dump /dev/tty) -join ''
    if ($raw -notmatch '(?s)<hierarchy.*</hierarchy>') { throw 'Could not read the emulator screen' }
    $tree = [xml]$Matches[0]
    $node = $tree.SelectSingleNode("//node[@package='$pkg' and @text='$Text']")
    if (!$node) { throw "Expected $Text in CMediaPlayer" }
    return $node
}

function Save-PreviewScreen([string]$Scene) {
    if (!((Invoke-PreviewDevice shell dumpsys window) -match "mCurrentFocus=.*$pkg/")) {
        throw 'CMediaPlayer does not have focus'
    }
    $path = Join-Path $dir "$Form-$Scene.png"
    $proc = [Diagnostics.Process]::new()
    $proc.StartInfo = [Diagnostics.ProcessStartInfo]::new($adb, "-s $Serial exec-out screencap -p")
    $proc.StartInfo.UseShellExecute = $false
    $proc.StartInfo.CreateNoWindow = $true
    $proc.StartInfo.RedirectStandardOutput = $true
    $stream = [IO.MemoryStream]::new()
    try {
        if (!$proc.Start()) { throw 'Could not start screen capture' }
        $proc.StandardOutput.BaseStream.CopyTo($stream)
        $proc.WaitForExit()
        if ($proc.ExitCode) { throw 'Screen capture failed' }
        $stream.Position = 0
        $image = [Drawing.Bitmap]::new($stream)
        $bounds = [Drawing.Rectangle]::new(0,0,$image.Width,$image.Height)
        $rgb = $image.Clone($bounds, [Drawing.Imaging.PixelFormat]::Format24bppRgb)
        try {
            $rgb.Save($path,[Drawing.Imaging.ImageFormat]::Png)
            "$($rgb.Width) x $($rgb.Height)  $path"
        } finally { $rgb.Dispose(); $image.Dispose() }
    } finally { $stream.Dispose(); $proc.Dispose() }
}

if ((Invoke-PreviewDevice emu avd name | Select-Object -First 1).Trim() -ne $AvdName) {
    throw 'Unexpected emulator'
}
New-Item -ItemType Directory -Path $dir -Force | Out-Null
Invoke-PreviewDevice shell am start -S -W -n "$pkg/.MainActivity" | Out-Null
Start-Sleep -Seconds 2
$null = Read-PreviewScreen 'Night train'
$picture = Read-PreviewScreen 'Picture mode'
Save-PreviewScreen 'home'
if ($Form -eq 'tv') {
    Invoke-PreviewDevice shell input keyevent 20 20 23
} else {
    if ($picture.bounds -notmatch '\[(\d+),(\d+)\]\[(\d+),(\d+)\]') { throw 'Missing Picture mode bounds' }
    $x = [int](([int]$Matches[1] + [int]$Matches[3]) / 2)
    $y = [int](([int]$Matches[2] + [int]$Matches[4]) / 2)
    Invoke-PreviewDevice shell input tap $x $y
}
Start-Sleep -Seconds 2
$null = Read-PreviewScreen 'Done'
Save-PreviewScreen 'picture'
Invoke-PreviewDevice shell input keyevent 4 4
