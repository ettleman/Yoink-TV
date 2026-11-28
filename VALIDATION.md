# TV build verification — 0.7.1

## Channel replacement audit (0.7.1)

An audit of over 400 publicly listed candidate URLs on 28 November 2026 checked the existing Sky/TNT/CBS/beIN entries plus additional candidate indexes. HTTP 200 did not count as success: probes followed playlists and checked bounded actual media samples. URLs containing exposed provider accounts were discarded. The opt-in native audit then tested actual decoded video/audio on the physical TCL.

Seventeen alternatives across eleven logical channels passed at least 12 seconds after decoded picture/audio began, with ongoing frame advancement: Sky Sports Premier League (two links), Action, F1, Cricket, Golf, Racing, Tennis; TNT Sports 1; beIN SPORTS XTRA and XTRA en Español; NBC Sports NOW. See `channels/verification.json` for hashes, timestamps, candidate indexes and startup measurements. An initial test-only null-stats error on Action was corrected and the focused Action/F1 retry passed; this was not classified as a bad channel.

The app now loads a curated supplement first, has an identical bundled fallback and groups equivalent links by real channel/country. It never substitutes a different regional Sky/TNT feed or a free companion channel under a premium channel's name. A successful link is preferred as the representative after checking. Each Play still probes the source afresh.

A compatibility bug rejected any HLS `EXT-X-MEDIA` URI, including optional subtitle renditions. Only separate audio/video renditions are now rejected; optional subtitles do not prevent muxed picture/audio playing. A unit regression covers this and bounded variant selection up to 1080p / 6 Mb/s; preflight follows the same selected variant that the relay plays. Fifteen unit tests and Android lint pass. The final signed build also passed SportsTest and HlsRelayTest together on the TV (29.511 seconds), covering same-game switching, backup/cancellation and sustained decoded output through sequence jumps. External subtitle playlists are not currently relayed; embedded captions remain. Encrypted/fMP4/byte-range HLS limitations are unchanged.

No usable replacement was verified for Sky Main Event/Football, TNT 2–4, CBS Sports Network/Golazo or premium beIN channels. CBS official Golazo/HQ URLs returned HTTP 403 on the TV. These gaps remain explicit, and free XTRA/NOW services are not presented as equivalent premium coverage. Native decoding tests and short samples cannot guarantee future availability, channel identity or match-length stability; regular-app checks are reported separately when observed. On the final 0.7.1 regular app, Sky Premier League, TNT 1, Sky Action/F1, beIN XTRA and NBC Sports NOW opened with advancing playback clocks and audio tracks. The TCL screen-capture path omitted native hardware video; the user directly confirmed picture and sound for Sky Premier League on the actual television. Screenshots are not used as visual identity proof for the other feeds.

## Previous Sports navigation and expanded football (0.7.0)

Sports now uses a compact horizontal match row with a fixed control deck and no vertical page scrolling. WebKit checks cover complete card visibility, independent horizontal movement, D-pad Left/Right between cards, Up to fixed filters/Down back to the remembered card, live Watch Now, ticking countdowns, league/team selection, country groups and unrestricted channel browsing. Portrait 320×690, 390×844, 430×932 and landscape 852×393 pass, including active phone playback controls. Existing TV navigation and phone remote regressions pass.

The public schedule service was queried for every configured league on 28 November 2026: all 16 returned club lists, totalling 272 entries before cross-league deduplication. These cover England's top five men's divisions and Women's Super League, Scotland's four divisions, Cymru Premier, Northern Irish Premiership, La Liga, Bundesliga, Serie A and Ligue 1. Team schedules retain all-competition fixtures.

The physical-TV SportsTest passed on the signed 0.7.0 build (12.416 seconds), including real D-pad Menu → another same-game channel with full-window playback retained, current-variant selection, mini-player backup recovery, unrestricted standalone channel play, country/variant grouping, the non-video Sky error, same-channel alternate-stream selection and responsive cancellation. The three PlayerUxTest and two PhoneRemoteTest cases also passed together on the TV (49.209 seconds). Fourteen unit tests, Android lint and both signed builds pass. Additional club aliases cover common European and lower-league programme names such as Bayern München/PSG and QPR/West Brom, while still requiring both opponents. Empty-schedule actions and complete compact cards are verified to fit without vertical clipping.

Sky checks found upstream failures: some links return HTTP 403/404, and one Main Event entry returns an HTML page rather than media. Channel selection now reports those causes and tries equivalent links of the same logical channel/country. This is not a claim that every Sky service can play without a valid accessible provider feed.

## Previous Sports and homepage verification (0.6.0)

Tested on 28 November 2026 on the physical TCL_32V5D-UK / Fire OS 14 / ARMv7. Home says **Watch anything.** on TV and the paired phone. Sports prioritises Premier League fixtures, with Live now/Today/Next 7 days and a persistent club picker. Team schedules include all competitions.

Passed: 13 unit tests and Android lint; WebKit TV and phone regressions; Sports UI at 320×690, 390×844, 430×932 and 852×393, including four-tab containment, independent filter scrolling, action-button containment, team preference, cross-competition fixtures, channel drawer, refresh and cancellation.

Eight native cases passed together: SportsTest (1), SourceRecoveryTest (1), PlayerUxTest (3), PhoneRemoteTest (2) and HomeQrTest (1). The generated sports fixture verified actual Select-to-play with native picture/audio, exact opponent/guide matching, rejection of another opponent, guide-ID quality normalization, XML declaration rejection, automatic backup while retaining mini-player state, no film-history pollution and cancellation without late playback. Existing movie-source recovery, six player controls and QR/pairing regressions passed. The final signed build repeated SportsTest successfully (9.493 seconds); a separate fresh PhoneMediaTest invocation passed all three download/casting/AirPlay cases (36.38 seconds).

Real schedule requests on the TV returned 20 current clubs, three Premier League fixtures for the day and 30 Arsenal fixtures including the Champions League. Warm requests took about 0.7 seconds in this sample. The loaded directory contained 356 channel links and 1,437 relevant guide programmes. Two of the three daily fixtures had guide matches; one had none. This is a dated sample of guide coverage, not proof of live match coverage. One optional guide was unavailable, and the other guide remained usable.

Video checks read bounded samples and do not download the complete programme. Public feed availability, programme accuracy, commentary languages and regional access vary. ESPN’s public schedule endpoints are undocumented. Coverage of most or every match is not promised.

The first external HLS preview exposed a LibVLC adaptive-playlist assertion when a public feed jumped segment numbers. Supported HLS MPEG-TS feeds now use a loopback-only relay: 512 KiB RAM pipe, 16 KiB copy buffer, bounded playlist/segment reads, validated timing and redirects, no video disk writes. The relay resolves changing media URLs and ends failed input cleanly for native backup selection. Encrypted, separate-track, fragmented-MP4 and byte-range HLS are excluded from this path. Two playlist unit tests cover URL resolution, sequence gaps, malformed/zero/nonfinite timing and protected input. A new native HlsRelayTest maintained decoded picture/audio for 12 seconds through deliberately jumping sequence numbers without creating video files; SportsTest passed alongside it.

The same external ESPN HLS feed then played on the final build through the relay for a 30-second sample, with visible video, advancing playback time and a Spanish audio track, without the earlier abort. This was a channel preview before kickoff, not verification that the scheduled football match subsequently aired.

## Previous catalogue buffering investigation (0.5.0)

Measured on the physical TCL on 27 November 2026. The active catalogue episode was approximately 3.79 GB / 62.55 minutes (about 8.1 Mb/s average). Its sparse source supplied only 1.4–2.9 Mb/s during the sample; no fixed buffer can sustain that deficit. The previous 32 MiB implementation also removed/re-added the active torrent at every window boundary, discarding connected peers and waiting for deletion before fetching more.

The new reader uses two overlapping native torrent windows, urgent piece deadlines, an in-memory header cache and bounded footer probes. It collects trackers, web seeds and peer addresses before retiring a handle, preserves explicit magnet peers, and releases completed-window connections while retaining readable bytes. Metadata/seek/configuration does not hold a global lock over current-window reads. Status serialization runs once per second rather than for each HTTP copy. TV storage is usually bounded by 72 MiB, with a 128 MiB worst case for unusually large pieces; phone downloads retain one 32 MiB window.

Source ranking now considers seed availability and approximate bitrate, and avoids preferring a huge weak 1080p release over a healthier compact 720p release. Automatically chosen sources may recover after sustained playback stalls by selecting a seeded lighter alternative; manual choices and paused playback are respected. Position and mini-player state survive recovery. No complete media file is retained on TV.

The three-minute generated 720p H.264/AAC test uses a shared 1 MiB/s upstream limit across concurrent requests. Its first physical-TV run reached 170.15 seconds with four live window handovers, actual picture/audio output, a maximum observed clock gap of 255 ms and peak transient storage of 67,110,912 bytes. This exercises continued playback across boundaries, which the older short clip did not. These are controlled fixture results, not a guarantee for every public source, codec or network.

The final release also passed the full sustained test through a native torrent seed peer, with a 1 MiB/s upload cap: 170.15 seconds played, four live handovers, maximum observed clock gap 254 ms and 67,110,912-byte peak stream storage. Its generated test-only seed copy is removed afterward.

A real local torrent seed peer also verified metadata discovery and automatic source replacement at 8 seconds with mini-player state retained. Manual source choices and pauses do not trigger replacement. Stop during a subsequent metadata wait immediately removes the pending replacement and its buffer, without reopening playback.

Home opens with its content scroll position at zero, keeping the complete logo visible without an initial Up press. Home navigation now resets the content scroll position when focus returns to Search/the hero or header. A compact short-screen hero preserves space for the first row. WebKit keypad regression verifies the complete logo on entry and after returning Up; the native Home test verifies the same scroll behavior and scans the fully enlarged QR after its transition finishes. Existing phone viewport checks pass.

Release checks also passed: 7 unit tests, Android lint, both signed installers and matching shared assets/DEX/ARMv7 libraries; physical-TV large-file ranges and backward/forward seeks; all three phone-media cases together (including byte-identical complete phone download/audio, AirPlay hardware rendering, rotation and responsive controls); all three player UX cases; both phone-remote protocol cases. An early invocation used a mismatched source fixture and was discarded; a multi-class casting run also hung, while a fresh run of the entire PhoneMediaTest class passed. No AirPlay implementation changes are included here. The long-play fixture now explicitly clears its own saved position before playback and stops the player before cleaning its history, so repeat runs cannot pass by resuming near the end.

## Previous Home QR verification

Home QR update, tested on the same physical TCL on 27 November 2026:

- QR remains pinned to the top-left corner while Home scrolls; other routes hide it.
- Actual D-pad Left from the Home tab highlights the QR and enlarges its card. Right returns to Home and collapses it. The compact focus target stays fixed while the card expands, keeping navigation geometry stable.
- ZXing decoded the enlarged QR from the real TV screenshot and matched the live phone-controller URL exactly. The QR uses the existing persistent pairing key and refreshes when the LAN address changes.
- Late catalogue results preserve QR focus so scanning is not interrupted.
- Complete TV keypad WebKit regression, all four phone viewports, release builds, unit tests and Android lint pass. Existing runtime verification below remains from 0.4.0/0.4.1.

## Previous playback/casting verification

Tested 27 November 2026 on the physical TCL_32V5D-UK (AFTTIFB900, Fire OS 14 / API 34, ARMv7 apps).

Passed:

- Nine native device tests on 0.4.0, with all three PhoneMediaTest cases repeated on 0.4.1 and the pairing-code regression repeated after its fix: PhoneMediaTest (3), BoundedStreamingTest (1), PlayerUxTest (3), PhoneRemoteTest (2). Six unit tests and Android lint pass; both signed installers compile.
- Phone download of a generated 8 GiB torrent while TV playback of a separate bounded stream remains active. Exact binary ranges at the beginning, 70 MiB, the end, backwards, and across the 32 MiB window boundary. Disk use stays within the 32 MiB phone window plus the metadata/header allowance. HEAD/206, MIME, original filename, attachment headers, invalid capabilities and cleanup pass. End-of-file probes do not falsely report 100% downloaded. A complete small H.264/AAC download is byte-identical to the original; starting the next download automatically clears the completed queue entry.
- Selected phone video is pulled in 512 KiB chunks through RAM, with actual native video and audio output, seek, pause, stop, decoded resolution badge and rotation. On the final generated LAN fixture, playback reached the test threshold in 2.16 seconds; the pause request completed in 18 ms. These are fixture measurements, not promises for arbitrary sources or networks.
- Embedded AirPlay native libraries load on ARMv7; actual AirPlay server-info requests return a property list. The receiver is discoverable as **Yoink TV** from macOS Bonjour over the home network. The separate H.264 hardware mirror decoder and GL display render generated colour bars on the TCL. AirPlay playback/rate/stop callbacks reach VLC. Photos rotate through 0/90/180/270 degrees and stop correctly.
- A pause race during initial saved-position seeking was found and fixed. Playback intent is retained across late Playing events, and native playback is checked to remain paused.
- Existing TV keypad behavior: default Play focus, catalogue/card/scroll restoration, all six player icons, forward/reverse 2×/4×/8× scans, captions chooser, Back cancellation, Minimise/Stop, buffer cleanup and completion/autoplay events.
- Existing source matching/range/window tests and 8 GiB native picture/audio, forward/backward seeking and cleanup regression pass.
- Paired remote rejects missing/incorrect credentials, foreign Origin, unsupported actions and full-file TV download requests. Private arbitrary-file endpoints remain absent. QR decodes from the actual TV image. Legacy media cleanup preserves the existing library, settings and progress. Generated test history is removed.
- WebKit phone UI at 320 × 690, 390 × 844, 430 × 932 portrait and 852 × 393 landscape: search, browsing, TV transport, future-episode countdowns, sources, saved pairing, AirPlay instructions, photo selection/rotation and the quality → download → actual binary browser-file flow. No page-level horizontal overflow; filters scroll independently.
- Shared ARMv7 native libraries, DEX and assets are byte-identical between the tested ARMv7 and universal APKs. Existing release signer and package identity are retained.

The source-provider race returns healthy matches promptly while slow providers continue warming the cache. Network resolution no longer holds the transfer lock needed by Stop. VLC previously used a smaller network cache; catalogue streaming now uses a 3.5-second playback cache alongside its read-ahead windows; regular TV playback retains its existing surface path, while cast video uses a rotatable texture.

Tests use generated H.264/AAC colour bars/tone. The 8 GiB suffix is virtual, not stored in full on either device. Instrumentation alone allows its private LAN torrent web-seed; production retains libtorrent's SSRF protection. No Mac is needed at runtime.

Not exhaustively tested: a physical iPhone/Lens browser or Apple's complete Photos pairing/sending flow, every codec, film-length transfers, every TCL remote variation and TV sleep/power management. The first user attempt occurred after instrumentation returned the TV to its launcher, stopping the receiver. Yoink was reopened and AirPlay enabled again; Bonjour confirmed the broadcast. The iPhone then discovered the receiver. Pairing-code display was corrected to appear immediately on both TV and paired phone and remain visible across discovery reconnects. TV accessibility verified the visible code; native logs subsequently confirmed the iPhone client key was registered, mirroring started and video/audio decoders received the session. The user subsequently confirmed that Photos casting works. Browser-selected video casting needs that page to remain active. Original downloaded files retain their audio; unsupported iOS codecs/containers may need a player such as VLC. Browser background/lock behavior and download resumption also depend on its download manager.

Known Fire OS launcher limitation: new artwork is packaged, but the TCL Home/Apps rows have retained an older cached image. Visible thumbnail refresh remains unverified.
