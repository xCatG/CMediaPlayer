param(
    [Parameter(Mandatory)][ValidatePattern('^emulator-\d+$')][string]$Serial,
    [Parameter(Mandatory)][string]$AvdName,
    [Parameter(Mandatory)][ValidateSet('debug','release')][string]$Variant,
    [string]$Sdk = $env:ANDROID_HOME
)
# Run against an installed test build. Never touch a production device or server.
$ErrorActionPreference = 'Stop'
if (!$Sdk) { $Sdk = Join-Path $env:LOCALAPPDATA 'Android\Sdk' }
$adb = Join-Path $Sdk 'platform-tools\adb.exe'
$package = 'com.cattailsw.mediaplayer'
function Invoke-ErrorTestDevice {
    $result = & $adb -s $Serial @args
    if ($LASTEXITCODE) { throw "ADB failed ($LASTEXITCODE)" }
    $result
}
if ((Invoke-ErrorTestDevice emu avd name | Select-Object -First 1).Trim() -ne $AvdName) {
    throw "Unexpected AVD on $Serial"
}
if ([int](Invoke-ErrorTestDevice shell getprop ro.build.version.sdk) -ge 37) {
    Invoke-ErrorTestDevice shell pm grant $package android.permission.ACCESS_LOCAL_NETWORK
}
$listener = [Net.Sockets.TcpListener]::new([Net.IPAddress]::Loopback, 0)
try {
    $listener.Start()
    $url = "http://10.0.2.2:$($listener.LocalEndpoint.Port)/fixture.webm?token=HiddenMarker"
    Invoke-ErrorTestDevice shell am start -W -n "$package/.MainActivity" -a android.intent.action.VIEW -t video/webm -d $url | Out-Null
    $timeout = [Diagnostics.Stopwatch]::StartNew()
    # Media3 retries 403s before reporting a terminal error. Serve the entire load.
    $requests = 0
    $quiet = [Diagnostics.Stopwatch]::StartNew()
    while ($timeout.Elapsed.TotalSeconds -lt 18) {
        if (!$listener.Pending()) {
            if ($requests -gt 0 -and $quiet.Elapsed.TotalSeconds -gt 4) { break }
            Start-Sleep -Milliseconds 80
            continue
        }
        $client = $listener.AcceptTcpClient()
        try {
            $client.ReceiveTimeout = 3000
            $stream = $client.GetStream()
            $reader = [IO.StreamReader]::new($stream)
            if ($reader.ReadLine() -notlike 'GET /fixture.webm*') { throw 'Unexpected request' }
            while ($reader.ReadLine()) {}
            $response = "HTTP/1.1 403 Forbidden`r`nContent-Length: 6`r`nContent-Type: text/plain`r`nCache-Control: no-store`r`nConnection: close`r`n`r`nDenied"
            $bytes = [Text.Encoding]::ASCII.GetBytes($response)
            $stream.Write($bytes, 0, $bytes.Length)
        } finally { $client.Dispose() }
        $requests++
        $quiet.Restart()
    }
    if (!$requests) { throw 'No local media request' }
} finally { $listener.Stop() }
$timeout.Restart()
do {
    Start-Sleep -Milliseconds 300
    $ui = (Invoke-ErrorTestDevice exec-out uiautomator dump /dev/tty) -join ''
} until ($ui.Contains('Unable to play this media') -or $timeout.Elapsed.TotalSeconds -gt 10)
if (!$ui.Contains("The server couldn’t provide this media.") -or $ui.Contains('HiddenMarker')) {
    throw 'Expected a short error without the private token'
}
$details = $ui.Contains('text="Details"')
if ($details -ne ($Variant -eq 'debug')) { throw "Unexpected Details button for $Variant" }
"$Variant HTTP 403 ($requests requests), friendly message displayed, Details=$details"
