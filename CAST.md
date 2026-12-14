# Testing CMediaPlayer on Google TV

## Sideload over Wi-Fi

Use the same trusted Wi-Fi network for the PC and Streamer. Android TV 13 and later support the wireless pairing workflow when the manufacturer exposes it. For older sets, use Play internal testing or a manufacturer-supported ADB connection.

1. On Google TV open **All settings → System → About**. Press the remote’s center button seven times on **Android TV OS build**. Return to **System → Developer options**, turn on **Wireless debugging**, then choose **Pair device with pairing code**.
2. In PowerShell at the repo root, run the following. Skip the first line if you already have the intended debug APK.

```powershell
.\gradlew.bat :app:assembleDebug
.\tools\install-tv.ps1
```

3. Enter the pairing screen’s IPv4 address and port together, e.g. `192.168.1.20:41234`. Type the temporary code into ADB at its prompt. Back on the main Wireless debugging page, enter that page’s address and port. The port usually differs. The script checks the selected device for Android TV support and asks before installing on hardware. It opens the app after a successful install.
4. Allow LAN access if Android asks and use **Network → Search for servers** to test browsing and playback. Turn off Wireless debugging when finished. No Cast registration is needed for the TV app’s own controls.

Use `-PairOnly` to stop after connecting. For an already connected target, use `-Serial` with the exact serial from `adb devices`. The interactive address prompts accept private IPv4 home networks. An installation signed with a different key requires a compatible build. This tool does not uninstall or clear data.

## Cast a video

Open a direct HTTP(S) stream or DLNA item on your phone or tablet. Tap the **Cast** icon in the playback controls, **Choose device**, then **Send to TV**. The TV receives the complete URL, including signed query parameters. Only share links with a trusted receiver. Local documents, the demo and SMB shares cannot be fetched this way. The phone provides pause, play, ten-second jumps, seeking when a duration is known, and Stop casting. Stopping returns to the local item paused. Reconnecting does not resend the URL.

The receiver fetches the stream on its own network. Playback depends on server access, format, device codec support and, on web receivers, [Cast media and CORS requirements](https://developers.google.com/cast/docs/media). There is no transcoding or relay. Local CRT effects and locally selected subtitle files are not transmitted.

## Enable Cast Connect

The same APK contains both roles. Without a configured ID it uses Google’s Default Media Receiver for ordinary casting and disables the native launch alias. No domain or web server is required. A separate Cast registration is needed for native routing.

1. In the [Cast SDK Developer Console](https://cast.google.com/publish/), register a **Styled Media Receiver** for CMediaPlayer. Leave the stylesheet empty to use Google’s hosted default appearance. Associate the Android TV package `com.cattailsw.mediaplayer` with this application ID. The shared Default Media Receiver ID cannot carry an app-specific package association.
2. For sideloaded testing, register the TV’s **Cast software serial** in the same console. Follow [Google’s test device instructions](https://developers.google.com/cast/docs/registration) for enabling development and restarting the device. A Google Play test track and a Cast receiver registration are separate.
3. Supply that public eight-digit hexadecimal app ID via the `cmediaCastAppId` Gradle property, for example in your user Gradle properties. Or supply it just for the build. Install this same build on the sender and TV.

```powershell
$castId = Read-Host 'Registered Cast application ID'
.\gradlew.bat :app:assembleDebug "-PcmediaCastAppId=$castId"
.\tools\install-tv.ps1
```

4. Verify two physical routes. First test a registered TV with the app installed, starting a paused DLNA video partway through. Check resume position, remote controls, the TV’s own picture modes, phone reconnect and Stop. Then choose a Cast device without CMediaPlayer and verify Google’s hosted player takes over. It does not run the native CRT renderer. The Cast platform decides which receiver starts. A media decoding error does not trigger a second load on a different receiver.

See [Google’s Cast Connect integration guide](https://developers.google.com/cast/docs/android_tv_receiver/core_features) and [troubleshooting](https://developers.google.com/cast/docs/android_tv_receiver/troubleshooting). The local emulator suite checks request serialization, validation, ID selection, session controls and screen behavior. It cannot verify Google’s association of a real TV and receiver ID.
