# TV build verification — 0.3.0

Tested 27 November 2026 on the physical TCL_32V5D-UK (AFTTIFB900, Fire OS 14 / API 34, ARMv7 apps).

Passed:

- TV keypad fixture tests: movie Play selected on entry; two Select presses from a catalogue card to playback; catalogue/card/scroll restoration; first search result; stable Save toggle focus; first source Play; selected picker; next unwatched episode; season selection; cancellation during source connection.
- Autoplay fixtures: next episode, season boundary, active episode focus after returning from playback, preference disabled, future episode boundary, and cancellation while resolving the next title.
- Physical TCL: all three PlayerUxTest cases passed. Real catalogue navigation selected Play with no arrow presses and restored the originating title on Back. The six icons, focus order, all forward/reverse scan speeds, direct captions, Back cancellation, default Minimise, Stop with buffer cleanup and natural completion/autoplay-event delivery passed. A lifecycle callback into a released player was found during testing and fixed.
- Phone browser regression checks remain green in all four tested portrait/landscape viewports.

- Release Kotlin/Android compilation, six unit tests and Android lint with no errors.
- Full-file torrent/web media download paths and FFmpeg dependency removed; download requests rejected before source retrieval. No download actions remain in movie/episode/source/link/library views.
- Native streaming of an 8 GiB virtual torrent with less than 1 GiB free on the device. Exact range bytes at zero, 70 MiB, the end and backwards to 2 MiB. Transient storage stayed within the 32 MiB window plus metadata/header allowance. No saved media file was created.
- Native picture/audio output counters, pause, seeking and continued playback. Stop removed the stream and buffer directory.
- Actual LAN controller: missing/incorrect pairing credentials rejected; foreign Origin and unsupported actions rejected; film/private-file endpoints absent.
- Paired HTTP requests started native TV playback of a generated MP4; pause, seek, resume and stop reached the real player.
- QR decoded from the physical TV screenshot and matched the controller address/key.
- Legacy saved media removed while existing favorites and watch progress remained identical.
- WebKit phone UI: 320 × 690, 390 × 844, 430 × 932 portrait and 852 × 393 landscape. Search, browse, Play on TV, pause/seek/stop, disabled future episodes/countdowns, source drawer and remembered pairing passed. No page-level horizontal overflow; filter strips scroll independently; no phone video/audio elements or download actions.

Native tests use generated H.264/AAC colour bars/tone. The 8 GiB suffix is generated virtually rather than stored in full on either device. Instrumentation alone allows its private LAN web-seed; production keeps libtorrent's SSRF restriction. No Mac is needed at runtime.

Not exhaustively tested: physical iPhone/Lens browser behavior, every codec, prolonged film-length sessions, every TCL remote variation and TV sleep/power management. The phone controller requires devices to reach each other over the home network. Web pages requiring merged separate tracks need an alternative directly playable source.

Known Fire OS launcher limitation: the new artwork is packaged, but the TCL Home/Apps rows continue showing an older cached image. Visible thumbnail refresh remains unverified.
