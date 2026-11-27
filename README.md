# Yoink for Fire TV

A standalone TV edition. Search, source selection, torrent transfer, web-video downloads, playback and the library run on the television. No Mac, companion server, account or pairing is used.

Tested on the TCL_32V5D-UK running Fire OS 14 (Android API 34). The universal installer contains ARM 32-bit and ARM 64-bit engines, uses a 1080p default and supports Android 9 or later. A smaller ARMv7 installer is available for the tested TCL, which runs 32-bit apps.

![Yoink TV interface](docs/preview.png)

## Included

- Glass Home, Explore, Library, Downloads and Settings screens, with remote focus navigation and matching house, compass and bookmark icons.
- Movie and TV catalogue search, genre/year/sort controls, metadata and cast searches.
- Full-page season and episode cards, future release countdowns, saved episodes, watched markers and continue watching.
- Automatic source ranking, filtering for the selected episode/year, and a right-hand source panel with play/download alternatives.
- On-device DHT/torrent engine, selected-file download, private storage, free-space checks, pause/resume/retry/delete, speed, bytes, peers and ETA.
- Streaming uses a rolling 32 MiB disk buffer rather than reserving space for the whole film. The piece-aware loopback range server waits for missing data, supports seeking in both directions, and deletes the temporary buffer on stop. Explicit downloads still save the selected file and check its full storage requirement.
- Torrent and direct `.torrent` links, web-video inspection and quality selection, native yt-dlp/FFmpeg downloads and M3U live TV playlists.
- Native LibVLC video, audio and captions, fullscreen/mini playback, ten-second skips, remote playback keys, track selection, speed and subtitle timing.
- On-device library and watch progress, local downloaded playback, next-episode autoplay and Home collections.

TV state is independent of the desktop library. This build does not implement the desktop's phone companion server, AirPlay, macOS window controls, arbitrary desktop filesystem downloads, or its full Wikidata filter builder. They are not claimed as tested TV features. Source-provider availability and DRM/login-restricted websites depend on the upstream services.

## Install

Download the signed [Yoink-TV.apk](https://github.com/ettleman/Yoink-TV/releases/latest/download/Yoink-TV.apk). In Fire TV Settings, allow Downloader to install unknown apps, then open that link in Downloader and select Install. Updates use the same application ID and signing key.

For the tested TCL and other ARMv7 devices, [Yoink-TV-armv7.apk](https://github.com/ettleman/Yoink-TV/releases/latest/download/Yoink-TV-armv7.apk) is approximately half the universal installer size. Use the universal installer when the device architecture is unknown. Both use the same signing key and preserve app data when updated.

The stable download address is `https://github.com/ettleman/Yoink-TV/releases/latest/download/Yoink-TV.apk`. It points to the newest published TV installer and can be registered as a numeric Downloader code. Source archives, notices and the installer checksum are available on the [release page](https://github.com/ettleman/Yoink-TV/releases/latest).

## Remote

Use the direction buttons to move and Select to open. Back from fullscreen keeps the video in the mini player. The small play button in the upper right returns to fullscreen. Back closes a drawer or dialog before navigating back. Back on Home opens the quit dialog.

Play/Pause works in either player size. With the fullscreen controls hidden, Left/Right skip ten seconds and Select toggles playback. Menu opens audio/captions/speed settings. In browsing, Menu opens Settings.

## Build

Install JDK 17 or 21, Android command-line tools, Android platform 36 and build tools. Set `ANDROID_HOME` to the SDK directory. Runtime target remains API 34 even though the VLC dependency requires compilation with SDK 36.

```sh
./gradlew :app:assembleDebug :app:testDebugUnitTest :app:lintDebug
./scripts/build-release.sh
```

Set `YOINK_TV_ABIS=armeabi-v7a` for the smaller TCL installer, or leave it unset for both ARM ABIs. `YOINK_TV_BUILD_DIR` and `YOINK_TV_OUTPUT_DIR` can select separate build and output locations.

Release signing material belongs outside this project. The release script creates or reuses a private local signing key and password with restricted permissions. Neither is packaged or uploaded. Back them up securely to preserve update compatibility.

## Verification

`PlaybackSafetyTest` checks byte-range seeking and source matching, including remakes, episode ranges, unhealthy releases and the FHD preference.

`StandalonePlaybackTest` runs inside an Android emulator or test TV. Supply an HTTP `.torrent` fixture URL and optional SHA-256 as instrumentation arguments. It verifies partial-download streaming, range requests, decoded audio reaching the player output, pause, seeking, mini/fullscreen and file integrity. The fixture must be a generated test video or media you have permission to redistribute.

`StreamWindowTest` checks buffer limits across piece sizes. `BoundedStreamingTest` exercises an 8 GiB virtual torrent on a device with less free space: exact range bytes at the beginning, middle, end and backwards, bounded storage, native picture/audio, pause/seek and cleanup. `PlaybackProbeTest` isolates direct native playback. To generate the large fixture without an 8 GiB source file, run `YOINK_TV_FIXTURE_HOST=<LAN-IP> node scripts/serve-large-fixture.mjs <generated-clip.mp4>` and supply its `/fixture.torrent` and `/video.mp4` URLs as `fixtureUrl` and `sourceUrl` instrumentation arguments. `YOINK_TV_TEST_BUILD_TYPE=release` builds instrumentation for a signed release.

For a private LAN fixture, this test process alone disables libtorrent's SSRF restriction on private web-seed addresses. Production builds retain that restriction. This setting is not exposed to the app interface.

The initial fixture is 24 seconds of generated colour bars and a stereo 440 Hz tone, encoded as H.264/AAC. Production builds have no test server or Mac dependency.

## Distribution and source

This TV edition uses GPL-licensed youtubedl-android/FFmpeg components and is distributed under GPL 3.0. The scope is this independent `FireTV` project. The existing macOS project is separate.

Distribute the TV project source, dependency notices and build instructions alongside its APK. Third-party component source locations and versions are recorded in `THIRD-PARTY.md`. Bundled licence texts are under `app/src/main/assets/licenses`.

Fire OS launcher artwork uses a 512-pixel square icon with large central branding and a background matched to its side gutters. Android TV receives a separate 1280 × 720 banner. Fire OS may retain old artwork until a device restart.

Known launcher limitation on the tested TCL: the updated icon is present in the signed APK, but the Fire OS Home/Apps rows continued displaying older cached artwork after update, reinstall with data preserved, and restart. The visible launcher refresh is not verified.
