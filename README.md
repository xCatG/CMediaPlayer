# CMediaPlayer

A local-first Android audio and video player with an optional CRT display simulator. Browse a DLNA server or SMB share on Google TV, Android TV, phones and tablets. Open local media through the system document picker where available or choose CMediaPlayer from another app. No player account, ads, analytics or automatic library scan.

![Night train demo](app/src/main/res/drawable-nodpi/night_train.webp)

## Try it

1. Tap **Picture mode** on the home screen to compare presets on the bundled, silent 12-second *Night train* loop. Tap the cover or the collapsed **Night train** row for normal demo playback.
2. Choose **Open media** to use the system file picker. On TVs this option appears only when a picker is available. Choose **Network** for DLNA and SMB or **Stream URL** for a direct link. Tap the player to reveal transport controls, subtitles and **Picture**. The preview stays visible above the settings on narrow screens and beside them on wider landscape screens.
3. Leave **Source** selected to honor the video's aspect ratio. **4:3** and **16:9** stretch the picture to the chosen shape, which can correct incorrectly tagged material. **Done** or Back closes the panel. Back again stops playback and returns to the home screen or the calling app.

The app saves picture preferences and keeps a small HTTP cache. It does not build a playback history. The picker grants access to the selected document. Android may reject raw file paths from another app. Send an ACTION_VIEW intent with a media MIME type, a content URI and a temporary read grant. Existing HTTP and HTTPS playback remains available, including HLS. Prefer HTTPS where available. The app retains HTTP support for local media servers.

## TV and network playback

For wireless sideloading, sending DLNA or web streams from the phone, and setting up the native TV receiver with Google’s hosted fallback, see [Testing CMediaPlayer on Google TV](CAST.md). Use the Cast icon while a supported network stream is open. The default build uses Google’s web receiver until an app-specific ID is supplied.

### SMB shared folders

Choose **Network → Add folder** on any device. Enter a server and share name such as `smb://nas/video`, `nas/video/Recordings` or `\\nas\video`. Use the private IP if the server name does not resolve. Use the name of the exported share, which can differ from a DLNA category or a disk path. Enter your NAS or PC username and password in the separate fields. Domain users can enter `DOMAIN\user`. Choose **Connect as guest** only for a share configured for guest access.

The browser lists folders and supported audio and video extensions directly over SMB 2 or 3. It needs no DLNA index. Select a file to stream it through the usual player, including seeking and CRT effects. Back returns to the selection. **Disconnect** or Back from the root clears the session. Reconnect after switching networks or restarting the app.

Use a trusted LAN and an account limited to read access. The client requests reads only. It requires a private IPv4 or unique-local IPv6 address and protected sign-in for named users. It does not require transport encryption. No SMB1, share discovery, saved credentials, automatic fallback to guest, DFS referrals or playlist loading over SMB. The browser skips reparse points and limits a directory to 20,000 visible entries. Enter a more specific path for larger collections.

### DLNA media servers

Choose **Network** to start a DLNA scan. On Google TV or Android TV, press OK once from Home. On Android 17, allow local network access when prompted. You can use **Add folder** or **Add server** while the scan runs. Denying it leaves local files and the demo usable.

1. On a Synology NAS, run **Media Server** and make sure the recordings folder is indexed for video. See [Synology’s Media Server guide](https://kb.synology.com/index.php/en-global/DSM/help/MediaServer/application_mediaserver_general). On a PC, use a DLNA media server with the recording included in its library. A shared Windows folder by itself uses a different protocol.
2. Connect the player and server to the same trusted network. Pick the server, open folders and select a video. **Search this folder** filters the loaded rows. Choose **Load more** to include the next page. Phones have All, Folders and Media filters. Wide layouts separate folders and media when both are present. Back returns to the same folder, selection and search. The TV streams the media without needing a file transfer.
3. If the server is missing, check indexing, server access rules and guest network isolation, then choose **Rescan**. **Add server** accepts the full UPnP device description XML URL with the server’s private IPv4 address. The NAS management page and a Windows share path won’t work here. Use **Stream URL** for a direct HTTP, HTTPS or HLS media link instead.

**Empty folders**. If the server reports zero entries, check which folders the server indexes for video and which ones it shares with DLNA clients. On Synology, open **Control Panel → Indexing Service → Media Indexing → Indexed Folder**. When indexing is complete choose **Refresh** in the player. A folder with only unsupported media instead shows “No playable media on this page.” Choose **Load more** if the server offers another page.

Discovery uses an IPv4 SSDP MediaServer search, followed by UPnP ContentDirectory browsing. Discovery checks the private IPv4 sender. The control and advertised media URLs must match the description host. Playback redirects and playlist resources can use other hosts. Different ports are supported. It filters images and unsupported resource types. DLNA servers requiring sign-in, hostname aliases and transcoding are outside this version. The server and the Android decoder determine which formats and seeks work. Avoid sharing sensitive folders over DLNA or exposing the service to the internet.

## Playback controls

| Action | TV remote | Touch |
| --- | --- | --- |
| Play or pause | OK with controls hidden, or the media keys | Tap the video, then Play or Pause |
| Skip 10 seconds | Left or Right with controls hidden | Double-tap the left or right side |
| Seek | Down for transport, then select the timeline | Drag the timeline or swipe horizontally on the video at 1× zoom. Release to seek |
| Speed | Up with controls hidden, then OK on the rate | Tap the rate at the top |
| Media info | With controls hidden, press Up, Left, then OK. Scroll with Up and Down | Tap the video, then the circled **i** next to speed |
| Picture | Up with controls hidden, then Right and OK | Tap **Picture** |
| Toggle CRT | With controls hidden, press Up, Left twice, then OK. A live stream may require a restart confirmation | Select **Original** or a preset in **Picture** |
| Zoom | Choose Source, 4:3 or 16:9 in Picture | Pinch up to 4×, drag to pan and use **Fit** to reset |

When the transport is visible, directions move focus between controls. Speed ranges from 0.25× to 3× and stays in effect for the current session. Seeking requires a seekable source. A swipe spans at most two minutes. Zoom changes the video plane while subtitles and controls stay put. If a system video decoder fails after initialization, the player can retry once with a different decoder for unprotected video. Software decoding may be slower.

### Media info

The panel updates during playback and leaves pause, speed and position alone. **Close** or Back returns to the player. Available details include the container, duration, size, active codecs and decoder names, resolution, frame rate, color information, audio language, channels, sample rate and subtitle selection. Missing fields are omitted.

Track rates come from the player. The **≈** symbol marks the overall average calculated from file size and duration, including container overhead. **Server bitrate** comes from the selected DLNA resource. A server can send a different version of the file. Adaptive variant rates can include audio and video together. Playlist and segment lengths are excluded. Opening the panel makes no additional server request.

### When playback fails

If only the sound or picture can play, **Audio only** or **Video only** explains which decoder is unavailable. Open **Media info** to see the reason again. On devices without an MPEG-2 video decoder, for example, the audio can continue while the message stays on screen. If playback stops later, the error screen shows the separate cause when known.

**Try again** opens a fresh player. In a debug build, select **Details** on the error screen. On TV press Right from **Try again**, then OK. Use Up and Down to scroll and Back to close. The report includes the source type, position, Media3 error code, and available decoder, input format, HTTP or SMB details. When an automatic decoder or picture fallback also fails, the earlier attempt is included. DLNA and SMB browsing errors show a short technical line in place.

Release builds show the short explanation and recovery controls. The build variant determines this behavior, regardless of the signing key. Diagnostic reports use structured fields and omit links, filenames, accounts, request headers, response bodies and exception messages.

## Picture modes

| Mode | Appearance |
| --- | --- |
| Original | Default, no CRT pattern or color adjustment |
| FD Trinitron | Flat widescreen TV grille, varying pitch and two fine damper shadows |
| Sony G200 | Flat 17-inch monitor, tighter grille at the center |
| EIZO T966 | Flat 21-inch monitor, uniform grille pitch |
| Sony FW900 | Wide monitor, fine variable-pitch grille |
| Arcade RGB | Rounded glass, RGB stripes and a stronger beam |
| Living Room TV | Soft image with a staggered slot mask |
| Studio Monitor | Sharp sweep and fine dot mask |
| Afterglow | Longer, time-dependent colored trails |

On **Google TV and Android TV**, open **Picture** and press OK on **CRT**. Off shows the original video and keeps the aspect setting. On recalls your last preset, starting with FD Trinitron. Selecting any preset also turns CRT on. TV uses full preset strength and no extra corner falloff.

On **phones and tablets**, **Strength** applies when released. At zero it bypasses CRT processing. Flat presets also offer up to 5% corner falloff in linear light. Settings carry over to the next video. To keep faces and circles correctly proportioned, use Source for properly tagged widescreen content even with a classic monitor preset.

### Rendering details

On TV, starting with **CRT Off** sends Media3 decoder output directly to the player surface. This bypasses the app’s OpenGL ES effects and their processing size limit. Changing between direct playback and CRT on seekable recordings reopens the video at the current position, keeping playback speed and pause state. A short interruption is possible. Switching between CRT presets keeps the same player and effect graph. On phones and tablets, Original still uses a simple texture sample so the picture sliders can preview changes.

Live and non-seekable streams keep playing when you change the switch. If **Restart stream** appears, changing the video path requires restarting from the beginning or returning to the live position. Turning CRT off in an active graph removes the filter on the next frame. The benchmark shows **Original (GL)** until you restart. Turning CRT on from direct playback takes effect on restart or when you next open a video.

The flat presets model the grille, beam, damper wires and highlight protection. On TV, FD Trinitron, G200, T966 and FW900 use a lighter shader. It samples the video once, interpolates between two beam widths and reads a precomputed grille and scanline table (15 KiB at 1080p). It approximates light with a square curve and omits subpixel color convergence. Phones and tablets retain their full sRGB model, bloom and convergence.

The TV flat presets extract highlights into a buffer one quarter the width and height of the working picture (480×270 for Full HD). Two blur passes spread the highlights vertically and horizontally. FD has a warmer, wider halo. G200, T966 and FW900 have tighter halos. The sharp picture remains separate and the glow fades toward peak white. If the optional blur targets fail, playback can continue with the grille alone. In the TV effects graph, large SDR frames are fitted to the TV app display size, with a Full HD working minimum for widescreen UHD. A 4K input can still require a full-size decode and input conversion. A one-pixel glint can fall below the glow threshold when a 4K image is reduced to 1080p.

Arcade RGB, Living Room TV, Studio Monitor and Afterglow on TV use a repeating RGB, slot or dot mask. A center sample and two adjacent video samples approximate convergence and highlight spread. The mask stays fixed to the screen as the picture curves. This trades some precision and halo width for less shader work.

The renderer adapts stripe pitch and scan density to the visible pixels. The pattern is intentionally enlarged on small displays. The model cannot reproduce a tube's physical brightness, exact slit count or sub-frame light decay. Small sources are processed at up to an HD working size. 1920×1080 and 1600×1200 inputs retain their source detail before display fitting. Afterglow adds two source-sized RGBA buffers, about 16 MiB at 1080p, capped at the working resolution on TV. Seeks and timestamp discontinuities reset history.

The effect works on SDR output. HDR output bypasses the CRT stage. Media3 can also tone-map HDR input into SDR. Video processor initialization or rendering failures trigger one attempt at direct playback. Protected content and device-specific decoder support are outside the verified paths.

### Measuring playback

While a video is playing, open **Media info → Benchmark**. On TV press Left from **Close**, then OK. The player closes the dialog, waits two seconds and samples the next 15 seconds. Playback continues. The brief result shows throughput and decoder drops. Reopen **Media info** and scroll to **Last benchmark** for the full result. Choose **Stop** during a run to cancel. Pausing, seeking, changing speed or picture, changing format or leaving playback can cancel a sample. Normal buffering is included. The built-in demo can loop.

**GL fps** counts video frames submitted by the CRT stage per second of actual elapsed time. The frame gaps measure the time between calls finishing on the GL thread. GPU execution and presentation happen asynchronously. Direct and HDR passthrough paths report decoder output when available. Decoder drops can miss losses later in the chain. Buffering time measures time spent in the buffering state. It cannot identify the network as the cause by itself.

**Video codec** identifies the encoded picture inside a container such as MPEG-TS. **Video decoder** identifies the active Android component when available. **Input drops** are included in decoder drops. **Skips to keyframe** counts catch-up events, each of which can discard many frames. A decoder replacement during the sample cancels the run. Compare the same section at the same speed several times using **Direct**, **FD Trinitron** and **Living Room TV**. Compare drops and stalls across all three runs. Confirm smoothness using actual presentation intervals.

CMediaPlayer retains the latest 20 completed summaries privately on the device. Each includes time, source category, preset, input and rendering dimensions when known, playback speed, frame statistics, decoder counts and buffering. No media names, addresses, paths or account information are saved. Debug builds also write one `CMediaBench` line per completed run. On your own connected debug device, read the newest five summaries with `.\tools\read-benchmarks.ps1 -Serial <connected-device-serial>`. Supply `-Last 1` for only the latest.

For a comparison on TV, use the same moving section and speed with CRT Off and with the chosen preset. Let playback settle first. With permission, run `.\tools\measure-tv.ps1 -Serial <connected-tv-serial>` for each mode to sample actual presentation intervals. Substitute the serial from `adb devices`. This requires a TV that exposes SurfaceFlinger latency counters. The OS may retain only the newest frames in each interval. Input latency needs a separate test.

## Build and test

Use JDK 17, the Gradle wrapper and the Android SDK with platform 37.2 and Build Tools 37.0.0. Set ANDROID_HOME or configure local.properties. Minimum Android version is 9 (API 28). Target API is 37.

```powershell
.\gradlew.bat build :app:assembleDebugAndroidTest
```

The debug APK is in `app/build/outputs/apk/debug/app-debug.apk`. Release APKs are unsigned. For a booted, disposable Android emulator, use PowerShell 7 and supply its serial and AVD name.

```powershell
.\tools\check-android.ps1 -Serial emulator-5584 -AvdName Example_Resizable -Resizable
```

The optional `-Resizable` switch selects 1920×1200 at 240 dpi, then 1080×2400 with the default density. It requires an AVD that supports those display modes and leaves the emulator at phone size. Omit the switch to test an emulator's current configuration. The script builds both variants, runs lint and JVM tests, installs the debug app and test APK only on the specified emulator, and checks the video surface using PixelCopy. See `app/build/reports/emulator` for instrumented results.

To check the error UI of an already installed test build, run the following on a disposable emulator. Choose `-Variant release` for a locally signed, minified release test copy. The script serves HTTP 403 responses on the host loopback address, waits through automatic retries and verifies which controls appear. It does not install an APK.

```powershell
.\tools\check-error-ui.ps1 -Serial emulator-5584 -AvdName Example_Resizable -Variant debug
```

### TV checks and Play preparation

Install the Google TV API 36 x86_64 image in the SDK. The TV starter uses a private emulator directory under `build/tv`. Wait for the boot property to return `1` before running the tests.

```powershell
.\tools\start-tv.ps1
& "$env:ANDROID_HOME\platform-tools\adb.exe" -s emulator-5586 shell getprop sys.boot_completed
.\tools\check-android.ps1 -Serial emulator-5586 -AvdName CMedia_TV -ReportName googleTV
.\gradlew.bat :app:bundleRelease
.\tools\prepare-play-art.ps1
.\tools\capture-play-preview.ps1 -Serial emulator-5586 -AvdName CMedia_TV -Form tv
.\tools\capture-play-preview.ps1 -Serial emulator-5584 -AvdName Example_Resizable -Form phone
```

The capture script restarts the debug app on the named test emulator. It exports the home screen and the built-in picture demo as 24-bit PNGs. For tablet screenshots, select the tablet display mode and use `-Form tablet` in the mobile command. The form parameter labels the images and leaves the display mode alone.

The test script verifies the emulator name and serial. It grants local network permission on API 37+ test emulators. Its media server runs on loopback. Tests check device XML, SOAP, folder traversal, direct URLs, playback, controls, lifecycle and all eight CRT effects. The TV branch sends remote keys. Mobile branches dispatch multi-touch events. No real media server is needed. Check discovery on actual hardware separately.

For the separate SMB integration suite, use PowerShell 7.6 on Windows with a named, disposable Android Studio AVD. Extract [SMBLibrary 1.5.8.1](https://www.nuget.org/packages/SMBLibrary/1.5.8.1) outside the repo. Pass the extracted `lib/netstandard2.0/SMBLibrary.dll` path as shown. This test dependency is checked by SHA-256 and stays outside the app. Run one emulator at a time. The fixture defaults to SMB2. Add the optional `-Smb3` flag to enable SMB3 and check that the negotiated dialect is SMB3.

```powershell
pwsh -NoProfile -File .\tools\smb-test\Run.ps1 -Serial emulator-5586 -AvdName CMedia_TV -SmbLibrary <path-to-SMBLibrary.dll>
```

The script serves the bundled demo from memory on host loopback port 24455 with a fresh test password. Tests reach it via the emulator alias 10.0.2.2. They check rejected login, byte ranges, a long idle period, playback, seeking and Back. The server stops on exit. The extra test sources are included only with the test script’s Gradle init file. Rebuild the ordinary test APK before running the general suite.

The bundle at `app/build/outputs/bundle/release/app-release.aab` is unsigned. Draft store graphics are in `build/play-preview`. Use `-Launcher` only to regenerate the checked-in banner densities. See [the internal test plan](PLAY-TEST.md) before any signing or upload.

The demo is original procedural artwork. To reproduce it in a fresh output directory, run `node <path-to-repo>/tools/create-demo.mjs` with Node.js 22 and FFmpeg with VP9 and WebP support. The generator writes relative to the current directory and refuses to overwrite existing media. The two output files are already checked in.
