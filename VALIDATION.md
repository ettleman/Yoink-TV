# Initial TV build verification

Tested 27 November 2026 with an Android 14 / API 34 ARM64 emulator at 1920 × 1080. This is not a physical TCL television test.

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

Not verified on physical hardware: TCL remote/keyboard quirks, HDMI/TV audio output, hardware decoder choices, prolonged downloads and TV sleep/power management. App state is independent from the desktop edition. See README for the feature scope of this first TV build.

Local network fixture settings exist only inside the instrumentation test. The release app retains libtorrent's private-address web-seed protection. Its runtime has no connection to the test computer or desktop Yoink.
