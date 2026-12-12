# CMediaPlayer 2.1 internal test plan

This plan covers internal testing only. No Google Play listing, key or test track has been created for this build.

## Before the first upload

1. Confirm the developer account and whether `com.cattailsw.mediaplayer` is already registered or has a previous signing identity. Preserve the existing package for updates. Check that version code 3 is unused. The current minimum is Android 9. On older TVs, check the Android version in About.
2. Choose the upload key together and keep the keystore, passwords and backup outside Git. Configure [Play App Signing](https://developer.android.com/studio/publish/app-signing) for the intended app. Build a signed bundle from the reviewed commit and verify the signature before upload. The local release bundle is unsigned. The debug APK uses a development key. A Play build signed with a different key cannot replace it in place. Avoid removing any installation without first protecting user data and getting approval.
3. Review the listing drafts and [asset requirements](https://support.google.com/googleplay/android-developer/answer/9866151?hl=en). Run `tools/prepare-play-art.ps1` for the 512×512 icon, 1024×500 graphic and 1280×720 TV banner. Use actual app screenshots of the demo. No personal filenames, addresses or server names should appear. The launcher banner in the package is a separate resource.
4. Review privacy, app access, content rating, audience and data safety declarations against the exact release and its dependencies. Draft facts for review appear below. Use the [Android TV distribution checklist](https://developer.android.com/training/tv/publishing/distribute) for the TV form factor, listing, TV screenshot, banner, opt-in and quality review.
5. With explicit authorization, use [Play Console internal testing](https://support.google.com/googleplay/android-developer/answer/9845334?hl=en) with the intended test accounts. Check the Play device catalog for TV eligibility. Opt in with the same Google account used on the TV and verify install from Play. Do not promote beyond internal testing.

## Draft store copy

**CMediaPlayer**

Play videos from your device or home media server with optional CRT effects.

Watch your own videos on Android phones, tablets and TV. Browse a DLNA server or an SMB shared folder on your home network, enter a direct stream URL or try the built-in Night train demo. On phones and tablets you can also pick local media, pinch to zoom and swipe to seek.

Choose the original picture or one of eight CRT simulations. Compare display styles while the video plays, adjust playback speed, or use the remote to skip ahead and back. Playback depends on the source and the device’s supported formats. No account required.

## Privacy review notes

The app uses a document grant for local playback. It stores picture preferences locally. Android may keep the current media URI for task restoration. For SMB the app keeps sign-in details only in memory. The selected server receives authentication and requests for folder listings and file data. SMB transport encryption is not guaranteed. The app binds the session to the selected network and saves no SMB file location for restoration. The HTTP client uses up to 20 MiB for a cache. The app has no developer-operated media service, analytics or advertising SDK. Network traffic includes the selected stream and its resources, and user-initiated searches for DLNA media servers. Replied-to servers can receive device-description and directory requests. Unencrypted HTTP and DLNA traffic may be visible on a local network. Do not include credentials in media links. On [Android 17](https://developer.android.com/privacy-and-security/local-network-permission) a local network prompt can be shown for the library or a local stream. Review any external media service’s practices separately.

## On-device acceptance

- 4K Google TV device and display. Confirm launcher placement, D-pad-only navigation, legibility, sleep and resume, subtitles, audio/video sync and comfort with CRT modes. Start with Original and Source, then try FD Trinitron on SDR content. Compare motion and dropped frames at 1080p and 4K. HDR output bypasses the effects.
- Older Android TV. Check Android version, launcher, native decoder availability and Original first. Look for dropped frames, excessive heat and memory pressure with Afterglow.
- SMB. With a test account on the intended NAS, check a direct share path, wrong credentials, read access, a long seek in a large file, pause, network change and disconnect. Verify that a failed login never falls back to guest. Test guest access separately if the server provides it.
- Synology or PC. Index a small test folder, open Media servers on the same LAN, browse multiple folders and play a long recording. Verify seeking near the end, large libraries, error recovery and Back returning to the same selection. Check manual description URL entry if multicast is filtered.
- Mobile. Confirm real pinch, pan, Fit, seeking and local picker behavior. Check playback with a permission denial. The automated network fixture uses a small silent VP9 clip and cannot prove physical panel brightness, LAN discovery, NAS compatibility, real audio or 4K performance.
