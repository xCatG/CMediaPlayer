# Boot an isolated, headless Google TV AVD for D-pad and streaming tests.
param([string]$Sdk = $env:ANDROID_HOME, [int]$Port = 5586)
$ErrorActionPreference = 'Stop'
if (!$Sdk) { $Sdk = Join-Path $env:LOCALAPPDATA 'Android\Sdk' }
$env:ANDROID_HOME = $Sdk
$dir = Join-Path (Split-Path -Parent $PSScriptRoot) 'build\tv'
$env:ANDROID_AVD_HOME = $dir
$name = 'CMedia_TV'
$avd = Join-Path $dir "$name.avd"
$system = 'system-images\android-36\google-tv\x86_64\'
if (!(Test-Path -LiteralPath (Join-Path $Sdk ($system + 'system.img')))) {
    throw 'Install system-images/android-36/google-tv/x86_64 with the Android SDK manager.'
}
if ((& "$Sdk\platform-tools\adb.exe" devices) -match "emulator-$Port\s") { throw 'Emulator port already in use' }
if (!(Test-Path $avd)) {
    New-Item -ItemType Directory -Path $avd -Force | Out-Null
    @("avd.ini.encoding=UTF-8","path=$avd","target=android-36") | Set-Content (Join-Path $dir "$name.ini") -Encoding ascii
    @"
AvdId=$name
avd.ini.displayname=CMedia TV
abi.type=x86_64
hw.cpu.arch=x86_64
hw.cpu.ncore=4
hw.device.name=tv_1080p
hw.initialOrientation=landscape
hw.dPad=yes
hw.mainKeys=yes
hw.touchScreen=no
hw.keyboard=yes
hw.gpu.enabled=yes
hw.gpu.mode=auto
hw.lcd.width=1920
hw.lcd.height=1080
hw.lcd.density=320
hw.ramSize=3072
hw.accelerometer=no
hw.gps=no
hw.camera.back=none
hw.camera.front=none
hw.audioInput=no
disk.dataPartition.size=4G
image.sysdir.1=$system
tag.id=google-tv
tag.display=Google TV
showDeviceFrame=no
skin.dynamic=yes
vm.heapSize=256
"@ | Set-Content (Join-Path $avd 'config.ini') -Encoding ascii
}
$process = Start-Process -FilePath "$Sdk\emulator\emulator.exe" -ArgumentList @(
    '-avd',$name,'-port',$Port,'-no-window','-no-snapshot','-no-audio','-no-boot-anim','-gpu','host','-no-metrics'
) -WindowStyle Hidden -PassThru -RedirectStandardOutput (Join-Path $dir 'boot.log') -RedirectStandardError (Join-Path $dir 'boot.err')
"Starting $name as emulator-$Port, PID $($process.Id)"
