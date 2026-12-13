# Run interactively on a trusted network. adb reads the temporary code directly.
[CmdletBinding()]
param(
    [string]$Serial,
    [switch]$PairOnly,
    [string]$Sdk = $env:ANDROID_HOME
)
$ErrorActionPreference = 'Stop'
if (!$Sdk) { $Sdk = Join-Path $env:LOCALAPPDATA 'Android\Sdk' }
$adb = Join-Path $Sdk 'platform-tools\adb.exe'
if (!(Test-Path -LiteralPath $adb)) { throw 'Set ANDROID_HOME to your Android SDK.' }
$apk = Join-Path (Split-Path -Parent $PSScriptRoot) 'app\build\outputs\apk\debug\app-debug.apk'

function Read-TvEndpoint([string]$Prompt) {
    $endpoint = (Read-Host $Prompt).Trim()
    if ($endpoint -notmatch '^((?:\d{1,3}\.){3}\d{1,3}):([1-9]\d{0,4})$' -or
        [int]$Matches[2] -gt 65535) { throw 'Enter the IPv4 address and port shown on the TV, separated by a colon.' }
    $address = [ipaddress]::Parse($Matches[1])
    if ($address.ToString() -ne $Matches[1] -or $address.ToString() -notmatch '^(10\.|192\.168\.|172\.(1[6-9]|2[0-9]|3[01])\.)') {
        throw 'Expected a private home network address.'
    }
    return $endpoint
}

if (!$Serial) {
    Write-Host 'On the TV open Developer options > Wireless debugging.'
    $pairHost = $null
    if ($PairOnly -or (Read-Host 'Pair this PC for the first time? [Y/n]') -notmatch '^[Nn]') {
        Write-Host 'Choose Pair device with pairing code and leave the TV screen open.'
        $pairing = Read-TvEndpoint 'Pairing screen IP address and port'
        & $adb pair $pairing
        if ($LASTEXITCODE) { throw 'Pairing failed. Open a fresh pairing code and try again.' }
        $pairHost = $pairing.Split(':')[0]
    }
    Write-Host 'Return to the main Wireless debugging page. Its connection port can be different.'
    $Serial = Read-TvEndpoint 'Main screen IP address and port'
    if ($pairHost -and $Serial.Split(':')[0] -ne $pairHost) { throw 'The two TV addresses differ.' }
    & $adb connect $Serial
    if ($LASTEXITCODE) { throw 'Could not connect to the TV.' }
}
$state = & $adb -s $Serial get-state
if ($LASTEXITCODE -or $state -ne 'device') { throw 'ADB has no authorized connection to that device.' }
$features = & $adb -s $Serial shell pm list features
if ($LASTEXITCODE -or !($features -match '^feature:android\.software\.leanback(?:$|\.)')) {
    throw 'Expected an Android TV. No installation attempted.'
}
$model = & $adb -s $Serial shell getprop ro.product.model
Write-Host "Connected to $model"
if ($PairOnly) { return }
if (!(Test-Path -LiteralPath $apk)) { throw 'Build the debug APK with .\gradlew.bat :app:assembleDebug first.' }
if ($Serial -notmatch '^emulator-\d+$' -and (Read-Host "Install CMediaPlayer on $model ($Serial)? [y/N]") -ne 'y') { return }
& $adb -s $Serial install -r $apk
if ($LASTEXITCODE) { throw 'Installation failed. The script will not uninstall an existing app.' }
& $adb -s $Serial shell am start -W -a android.intent.action.MAIN -c android.intent.category.LEANBACK_LAUNCHER -n com.cattailsw.mediaplayer/.MainActivity
if ($LASTEXITCODE) { throw 'Installed, but could not open CMediaPlayer.' }
