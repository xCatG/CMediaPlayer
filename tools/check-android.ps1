# PowerShell 7. Targets one named test emulator, including when a phone is attached.
param(
    [Parameter(Mandatory)][ValidatePattern('^emulator-\d+$')][string]$Serial,
    [Parameter(Mandatory)][string]$AvdName,
    [switch]$Resizable,
    [ValidatePattern('^[\w-]+$')][string]$ReportName = 'current',
    [string]$Sdk = $env:ANDROID_HOME
)
$ErrorActionPreference = 'Stop'
if (!$Sdk) { $Sdk = Join-Path $env:LOCALAPPDATA 'Android\Sdk' }
$adb = Join-Path $Sdk 'platform-tools\adb.exe'
$root = Split-Path -Parent $PSScriptRoot
$apk = Join-Path $root 'app\build\outputs\apk'
$reports = Join-Path $root 'app\build\reports\emulator'

function Invoke-TestDevice {
    $result = & $adb -s $Serial @args
    if ($LASTEXITCODE) { throw "ADB exited with $LASTEXITCODE. $result" }
    $result
}

function Confirm-TestDevice {
    $actual = (Invoke-TestDevice emu avd name | Select-Object -First 1).Trim()
    if ($actual -ne $AvdName -or (Invoke-TestDevice shell getprop sys.boot_completed).Trim() -ne '1') {
        throw "Expected booted $AvdName on $Serial, found $actual"
    }
}

function Test-PlayerLayout([string]$Name, [int]$Width, [int]$Height, [string]$Density) {
    Confirm-TestDevice
    if ($Width) {
        Invoke-TestDevice shell cmd display set-user-preferred-display-mode $Width $Height 60.000004 0 false
        Invoke-TestDevice shell wm density $Density
        $size = "Physical size: {0}x{1}" -f $Width, $Height
        for ($i = 0; $i -lt 15; $i++) {
            Start-Sleep -Milliseconds 500
            if ((Invoke-TestDevice shell wm size) -eq $size) { break }
        }
        if ($i -ge 15) { throw "Display mode unavailable. Expected $size" }
    }
    Invoke-TestDevice shell wm size
    Invoke-TestDevice shell wm density
    $time = (Invoke-TestDevice shell date '+%m-%d_%T.000').Trim().Replace('_',' ')
    $result = Invoke-TestDevice shell am instrument -w com.cattailsw.mediaplayer.test/androidx.test.runner.AndroidJUnitRunner
    $result | Tee-Object -FilePath (Join-Path $reports "$Name.txt")
    $pixels = Invoke-TestDevice logcat -T $time -d -s CrtTest:I
    $pixels | Tee-Object -FilePath (Join-Path $reports "$Name-pixels.txt")
    $passed = $result | Select-String '^OK \((\d+) tests\)' | Select-Object -First 1
    if (!$passed -or [int]$passed.Matches[0].Groups[1].Value -lt 12 -or @($pixels -match 'blue MAE vs original').Count -ne 8) {
        throw "Playback checks failed on $Name"
    }
}

Confirm-TestDevice
$previousHome = $env:ANDROID_HOME
Push-Location $root
try {
    $env:ANDROID_HOME = $Sdk
    & .\gradlew.bat --console=plain build :app:assembleDebugAndroidTest
    if ($LASTEXITCODE) { throw "Gradle failed" }
    New-Item -ItemType Directory -Path $reports -Force | Out-Null
    Confirm-TestDevice
    Invoke-TestDevice install -r (Join-Path $apk 'debug\app-debug.apk')
    Invoke-TestDevice install -r (Join-Path $apk 'androidTest\debug\app-debug-androidTest.apk')
    if ([int](Invoke-TestDevice shell getprop ro.build.version.sdk) -ge 37) {
        # The network tests connect only to an in-process loopback fixture.
        Invoke-TestDevice shell pm grant com.cattailsw.mediaplayer android.permission.ACCESS_LOCAL_NETWORK
    }
    if ($Resizable) {
        Test-PlayerLayout 'tablet' 1920 1200 '240'
        Test-PlayerLayout 'phone' 1080 2400 'reset'
    } else {
        Test-PlayerLayout $ReportName 0 0 ''
    }
} finally {
    $env:ANDROID_HOME = $previousHome
    Pop-Location
}
