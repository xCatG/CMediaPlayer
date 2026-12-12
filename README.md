# CMediaPlayer

A local-first Android audio and video player with an optional CRT display simulator. Open media through the system document picker or choose CMediaPlayer from another app. No account, ads, analytics or library scan.

![Night train demo](app/src/main/res/drawable-nodpi/night_train.webp)

## Try it

1. Tap **Picture mode** on the home screen to compare presets on the bundled, silent 12-second *Night train* loop. Tap the cover for normal demo playback.
2. Choose **Open media** to play your own file. Tap the player to reveal transport controls, subtitles and **Picture**. The preview stays visible above the settings on narrow screens and beside them on wider landscape screens.
3. Leave **Source** selected to honor the video's aspect ratio. **4:3** and **16:9** stretch the picture to the chosen shape, which can correct incorrectly tagged material. **Done** or Back closes the panel. Back again stops playback and returns to the home screen or the calling app.

The app saves picture preferences and keeps a small HTTP cache. It does not build a playback history. The picker grants access to the selected document. Android may reject raw file paths from another app. Send an ACTION_VIEW intent with a media MIME type, a content URI and a temporary read grant. Existing HTTP and HTTPS playback remains available, including HLS. Prefer HTTPS where available. The app retains HTTP support for local media servers.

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

**Strength** applies when released. At zero it bypasses CRT processing. Flat presets also offer up to 5% corner falloff in linear light. Settings carry over to the next video. To keep faces and circles correctly proportioned, use Source for properly tagged widescreen content even with a classic monitor preset.

### Rendering details

Media3 ExoPlayer feeds video to a native OpenGL ES effect. One shader program reads the current settings at frame boundaries, including Original, which takes a simple texture-sampling path. This avoids a separate screen capture or WebView. It still incurs GPU work. No device latency measurement is implied. For seekable video a paused preset change re-decodes the same position. For non-seekable streams the new settings appear with the next frame.

The flat models approximate a grille, electron beam and surrounding glow with highlight protection. The renderer adapts stripe pitch and scan density to the visible pixels. The pattern is intentionally enlarged on small displays. The model cannot reproduce a tube's physical brightness, exact slit count or sub-frame light decay. Small sources are processed at up to an HD working size. 1920×1080 and 1600×1200 inputs retain their source detail before display fitting. Afterglow adds two source-sized RGBA buffers, about 16 MiB at 1080p. Seeks and timestamp discontinuities reset history.

The effect works on SDR output. HDR output bypasses the CRT stage. Media3 can also tone-map HDR input into SDR. Video processor initialization or rendering failures trigger one attempt at direct playback. Protected content and device-specific decoder support are outside the verified paths.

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

The demo is original procedural artwork. To reproduce it in a fresh output directory, run `node <path-to-repo>/tools/create-demo.mjs` with Node.js 22 and FFmpeg with VP9 and WebP support. The generator writes relative to the current directory and refuses to overwrite existing media. The two output files are already checked in.
