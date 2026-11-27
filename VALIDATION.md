# TV build verification

Tested 27 November 2026 on a physical TCL_32V5D-UK (AFTTIFB900, Fire OS 14 / API 34, ARMv7 app environment) and an Android 14 / API 34 ARM64 emulator at 1920 × 1080.

Passed:

- Release Kotlin/Android compilation, release unit tests and Android lint (no errors).
- Source-selection safety tests for the selected episode, episode ranges, season packs, movie years, unhealthy sources, FHD ranking and byte-range parsing.
- Native torrent download of a generated 24-second H.264/AAC stereo test clip, with exact SHA-256 match against the original.
- Instrumented slow web-seed download, with playback starting before completion through the piece-aware loopback server.
- HTTP 206 response and exact 1,024-byte response for a 0–1,023 range request.
- Native video playback, selected audio track, decoded audio samples and non-zero played audio buffers.
- Pause, seek to 15 seconds, continued playback, mini player and full-window restoration.
- Exact SHA-256 of the completed streamed file.
- Native yt-dlp inspection and download of a direct MP4 URL, completion reporting and exact file-integrity match.
- Live catalogue browse/search, movie details and a four-season TV detail page with large episode cards.
- Future-release countdown and no page-level horizontal overflow at the tested TV viewport.
- Multi-provider source search. The Pirate Bay and Kickass responded during testing. YTS returned no matches for the test query. 1337x returned HTTP 403, which was reported in the sources panel.
- Release installer signature verification, API 34 target and both ARM ABIs.

Physical TCL streaming checks passed:

- Signed ARMv7 release installed over the existing app without clearing app data.
- An 8 GiB virtual torrent played with native video and audio output counters advancing, despite the TV having less than 1 GiB free.
- Exact HTTP range bytes at zero, 70 MiB, the end of the 8 GiB file, and backwards to 2 MiB.
- Native transient piece storage stayed within the 32 MiB window plus a 4 MiB allowance for metadata/headers. No saved film file was created.
- Pause, seek to 15 seconds and continued playback.
- Stop removed the stream row and transient buffer directory.
- Direct generated MP4 playback independently passed picture/audio and seeking.
- The saved-download regression still passed on the ARM64 emulator, including complete-file integrity and audio.

Not exhaustively verified: every TCL remote/keyboard variation, subjective speaker output, all media codecs, prolonged film-length sessions and TV sleep/power management. App state is independent from the desktop edition. See README for the feature scope of this first TV build.

Local network fixture settings exist only inside the instrumentation test. The release app retains libtorrent's private-address web-seed protection. Its runtime has no connection to the test computer or desktop Yoink.

Fire OS launcher artwork uses a 512-pixel square icon with large central branding and a background matched to its side gutters. Android TV receives a separate 1280 × 720 banner. Fire OS may retain old artwork until a device restart.

Known launcher limitation on the tested TCL: the updated icon is present in the signed APK, but the Fire OS Home/Apps rows continued displaying older cached artwork after update, reinstall with data preserved, and restart. The visible launcher refresh is not verified.
