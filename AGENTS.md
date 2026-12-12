# CMediaPlayer development

- The Android project lives at the repository root. Use JDK 17, Gradle wrapper 9.9.4 and SDK 37.2 with Build Tools 37.0.0. AGP 9.5.3 provides built-in Kotlin. Keep the Compose compiler plugin and align all Media3 artifacts through gradle/libs.versions.toml. The Compose dependencies require a minor API beyond plain android-37.
- Run `.\gradlew.bat build :app:assembleDebugAndroidTest` from the root. Use the explicit emulator command in README.md for playback tests. Avoid untargeted connected tests when a phone is attached.
- MainActivity handles document grants, external VIEW intents and lifecycle. ExoHolderVM owns a player across recreation. MainViewModel persists only display preferences. No sample network URLs, analytics, broad storage access or logging of incoming media URLs.
- CrtEffect.kt and app/src/main/assets/crt_*.glsl are native Media3 effects. Keep a single effect graph per SDR player. Publish immutable settings to the GL thread and reset the two private Afterglow buffers on discontinuities. Changing the whole graph during paused playback can wait on queued frames.
- Media3 1.11.1 suppresses videoSize events in its effects pipeline. Use decoded videoFormat and shader raster dimensions. A same-millisecond seek is a no-op. PixelCopy must wait for an actual rendered frame. Media3 fits the picture into the surface buffer even in FILL mode, so forced ratios require a source-aspect buffer and a destination-aspect view.
- When relocating versioned launcher resources, check both debug and release. If incremental linking reports missing mipmap XML while the source exists, compare the two merged_res directories. Rebuild just the stale merge with `.\gradlew.bat :app:mergeDebugResources --rerun`.
- Old launcher bitmaps are retained under artwork/legacy. Demo generation is optional and documented in README.md. Treat the checked-in media as source files.
- Keep the checkout standalone. Do not push or deploy without current authorization.
