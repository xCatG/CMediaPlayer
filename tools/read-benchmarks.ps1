# Only user-initiated CMediaPlayer summaries from a debuggable build.
[CmdletBinding()]
param(
    [Parameter(Mandatory)][string]$Serial,
    [ValidateRange(1, 20)][int]$Last = 5,
    [string]$Sdk = $env:ANDROID_HOME
)
$ErrorActionPreference = 'Stop'
if (!$Sdk) { $Sdk = Join-Path $env:LOCALAPPDATA 'Android\Sdk' }
$adb = Join-Path $Sdk 'platform-tools\adb.exe'
$data = & $adb -s $Serial exec-out run-as com.cattailsw.mediaplayer cat shared_prefs/playback_benchmarks.xml
if ($LASTEXITCODE -or !($data -match '<map>')) {
    throw 'No accessible benchmark history. A debug build and at least one completed benchmark are required.'
}
$xml = [xml]($data -join '')
$entries = $xml.SelectSingleNode('/map/string[@name="runs"]').InnerText | ConvertFrom-Json
$entries | Select-Object -Last $Last -Property atMs,picture,source,videoCodec,videoDecoder,input,sourceFps,processing,viewport,speed,
    elapsedMs,glFrames,glFps,glMedianMs,glP95Ms,glMaxMs,decoderOutput,decoderDrops,droppedInputBuffers,keyframeSkips,stalls,bufferMs
