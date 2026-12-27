# Night Train Android UI handoff

The phone, tablet and TV layouts use native Compose and Media3. The 15 Stitch designs guide layout and color. Keep private design exports, screenshots and device logs outside the repository.

## Screen map

- `MainNavigation.kt` and `NetworkScreen.kt` own Home, the document picker entry point, Stream URL and Network. TV starts with Network focused. A TV with a system document picker also offers Open media. Opening Network starts DLNA discovery. Rescan becomes available when the scan finishes.
- `MediaBrowser.kt` presents both DLNA and SMB. Narrow layouts filter by type and wide layouts split mixed folders into two lists. Rows keep their original indices. Search covers loaded entries only. The directory trail retains the query and filter in memory until the user leaves that folder tree.
- `ExoPlayerScreen.kt` and `TransportStyle.kt` keep Media3 transport, tracks, subtitles and gestures. The Compose toolbar reserves room for status messages. With TV controls hidden, Up then Left twice reaches the CRT switch. Preserve explicit restart confirmation on streams where a seamless switch is unavailable.
- `PicturePanel.kt` shows presets and the active controls. Preserve the original RGB samples, in-app logo and launcher artwork. TV retains its simple toggle and mobile retains continuous tuning.
- `SpeedDialog.kt`, `MediaInfoDialog.kt` and `CastScreen.kt` cover speed, diagnostics, benchmark and receiver state. Only eligible DLNA and direct HTTP(S) links can be sent. The receiver has to reach the stream. Local files, the built-in demo and SMB are excluded.
- The mockups' example history and saved servers are omitted. No library history, login persistence, background discovery, receiver volume or remote track selector was added.

## Reproduce verification

Use JDK 17 and the Android SDK from AGENTS.md. Start the two test emulators first. Replace the mobile emulator name and serial if your isolated resizable AVD differs.

```powershell
.\tools\check-android.ps1 -Serial emulator-5586 -AvdName CMedia_TV -ReportName googleTV
.\tools\check-android.ps1 -Serial emulator-5584 -AvdName Phosphor_Resizable -Resizable -ReportName mobile
```

Both scripts run the Gradle build and instrument the named emulators. Inspect `RefreshTest` for filtered selection, paged empty results and Cast reconnection, `NetworkPlaybackTest` for loopback DLNA and phone state restoration, and `PlaybackTest` for TV focus after the transport timeout. The optional SMB fixture in README.md exercises navigation, streaming, seeking, Back and Disconnect. Use the documented pinned DLL on loopback.

## Follow-up

Before distribution, review the UI on real displays, check a live NAS and verify a real Cast receiver with a supported stream. The emulator controls test uses simulated receiver state. A debug-signed minified smoke build does not verify distribution signing or Play installation.
