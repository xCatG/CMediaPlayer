# Read only CMediaPlayer video surface timestamps. Do not reset any counters.
[CmdletBinding()]
param(
    [Parameter(Mandatory)][string]$Serial,
    [ValidateRange(1, 30)][int]$Seconds = 5,
    [ValidateRange(1, 10)][int]$Samples = 3,
    [string]$Sdk = $env:ANDROID_HOME
)
$ErrorActionPreference = 'Stop'
if (!$Sdk) { $Sdk = Join-Path $env:LOCALAPPDATA 'Android\Sdk' }
$adb = Join-Path $Sdk 'platform-tools\adb.exe'
$features = & $adb -s $Serial shell pm list features
if ($LASTEXITCODE -or !($features -match '^feature:android\.software\.leanback(?:$|\.)')) {
    throw 'Select one connected Android TV.'
}

function Read-PresentationTimes([string]$Layer) {
    $values = & $adb -s $Serial shell "dumpsys SurfaceFlinger --latency '$Layer'"
    if ($LASTEXITCODE) { throw 'Cannot read video presentation counters.' }
    $values | ForEach-Object {
        if ($_ -match '^\s*\d+\s+(\d+)\s+\d+\s*$') {
            $stamp = [long]$Matches[1]
            if ($stamp -gt 0 -and $stamp -lt [long]::MaxValue) { $stamp }
        }
    } | Sort-Object -Unique
}

$layers = & $adb -s $Serial shell dumpsys SurfaceFlinger --list | Where-Object {
    $_ -match 'SurfaceView' -and $_.Contains('com.cattailsw.mediaplayer/') -and
        $_ -match '^[a-zA-Z0-9 ._#:/()\[\]\-{}@,=]+$'
}
# Find the child layer with actual timing data, ignoring empty parents.
$active = @(foreach ($layer in $layers) {
    $times = @(Read-PresentationTimes $layer)
    if ($times.Count -gt 1) { [pscustomobject]@{ Layer = $layer; Last = $times[-1] } }
})
if ($active.Count -ne 1) { throw 'Expected one active CMediaPlayer video surface with timing data.' }
$last = $active[0].Last
foreach ($sample in 1..$Samples) {
    Start-Sleep -Seconds $Seconds
    $times = @(Read-PresentationTimes $active[0].Layer | Where-Object { $_ -ge $last })
    if ($times.Count -lt 3) { throw 'Too few new frames. Check playback and try again.' }
    # A fast clip may have wrapped the system history buffer. Use only consecutive retained frames.
    $last = $times[-1]
    $n = $times.Count - 1
    $deltas = @(for ($i = 1; $i -le $n; $i++) { ($times[$i] - $times[$i - 1]) / 1e6 })
    $sorted = @($deltas | Sort-Object)
    [pscustomobject]@{
        Sample = $sample
        Intervals = $n
        Fps = [math]::Round($n * 1e9 / ($last - $times[0]), 1)
        MedianMs = [math]::Round($sorted[[math]::Ceiling($n * .5) - 1], 1)
        P95Ms = [math]::Round($sorted[[math]::Ceiling($n * .95) - 1], 1)
    }
}
