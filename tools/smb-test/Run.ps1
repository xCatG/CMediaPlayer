#requires -Version 7.4
# Run in a fresh PowerShell process. The test has no dependency on Windows file sharing.
[CmdletBinding()]
param(
    [Parameter(Mandatory)][ValidatePattern('^emulator-\d+$')][string] $Serial,
    [Parameter(Mandatory)][string] $AvdName,
    [Parameter(Mandatory)][string] $SmbLibrary,
    [switch] $Smb3
)
$ErrorActionPreference = 'Stop'
$root = (Resolve-Path "$PSScriptRoot\..\..").Path
$adb = Join-Path $env:ANDROID_HOME 'platform-tools\adb.exe'
$pkg = 'com.cattailsw.mediaplayer'
$dll = (Resolve-Path -LiteralPath $SmbLibrary).Path
if ((Get-FileHash -LiteralPath $dll).Hash -ne 'E1AA5835D4FB9512780CBBF9D0ECD1C27D91456376643DB08B60BDCB4F1522FD') {
    throw 'Expected SMBLibrary 1.5.8.1 from NuGet, lib/netstandard2.0/SMBLibrary.dll'
}
function Invoke-TestAvd {
    & $adb -s $Serial @args
    if ($LASTEXITCODE) { throw 'Emulator command failed' }
}
function Confirm-TestAvd {
    if ((Invoke-TestAvd emu avd name | Select-Object -First 1).Trim() -ne $AvdName -or
        (Invoke-TestAvd shell getprop ro.kernel.qemu).Trim() -ne '1' -or
        (Invoke-TestAvd shell getprop sys.boot_completed).Trim() -ne '1') { throw 'Wrong or unready AVD' }
}
Confirm-TestAvd
Add-Type -LiteralPath $dll
Add-Type -LiteralPath "$PSScriptRoot\Fixture.cs" -ReferencedAssemblies @(
    $dll, 'netstandard.dll', 'System.Runtime.dll', 'System.Collections.dll',
    'System.Net.Primitives.dll', 'System.Memory.dll'
)
Push-Location $root
$server = $null
try {
    & .\gradlew.bat --console=plain --no-configuration-cache -I "$PSScriptRoot\test.gradle" :app:assembleDebug :app:assembleDebugAndroidTest
    if ($LASTEXITCODE) { throw 'Build failed' }
    Confirm-TestAvd
    Invoke-TestAvd install -r "$root\app\build\outputs\apk\debug\app-debug.apk"
    Invoke-TestAvd install -r "$root\app\build\outputs\apk\androidTest\debug\app-debug-androidTest.apk"
    if ([int](Invoke-TestAvd shell getprop ro.build.version.sdk) -ge 37) {
        Invoke-TestAvd shell pm grant $pkg android.permission.ACCESS_LOCAL_NETWORK
    }
    $password = [Convert]::ToHexString([Security.Cryptography.RandomNumberGenerator]::GetBytes(10)).ToLowerInvariant()
    $server = [LocalClipFixture.Fixture]::Start(24455, "$root\app\src\main\res\raw\night_train.webm", $password, $Smb3.IsPresent)
    $password | & $adb -s $Serial shell "run-as $pkg sh -c 'cat > cache/test-input'"
    if ($LASTEXITCODE) { throw 'Fixture setup failed' }
    $dialect = if ($Smb3) { '3' } else { '2' }
    $result = Invoke-TestAvd shell am instrument -w -e smbDialect $dialect -e class "$pkg.SmbFixtureTest" "$pkg.test/androidx.test.runner.AndroidJUnitRunner"
    $result -replace $password, '[fixture]'
    if (!($result -match '^OK \(3 tests\)')) { throw 'SMB integration failed' }
} finally {
    if ($null -ne $server) { $server.Stop() }
    Pop-Location
}
