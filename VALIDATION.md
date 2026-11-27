# TV build verification — 0.4.2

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

The source-provider race returns healthy matches promptly while slow providers continue warming the cache. Network resolution no longer holds the transfer lock needed by Stop. VLC uses a smaller network cache; regular TV playback retains its existing surface path, while cast video uses a rotatable texture.

Tests use generated H.264/AAC colour bars/tone. The 8 GiB suffix is virtual, not stored in full on either device. Instrumentation alone allows its private LAN torrent web-seed; production retains libtorrent's SSRF protection. No Mac is needed at runtime.

Not exhaustively tested: a physical iPhone/Lens browser or Apple's complete Photos pairing/sending flow, every codec, film-length transfers, every TCL remote variation and TV sleep/power management. The first user attempt occurred after instrumentation returned the TV to its launcher, stopping the receiver. Yoink was reopened and AirPlay enabled again; Bonjour confirmed the broadcast. The iPhone then discovered the receiver. Pairing-code display was corrected to appear immediately on both TV and paired phone and remain visible across discovery reconnects. TV accessibility verified the visible code; native logs subsequently confirmed the iPhone client key was registered, mirroring started and video/audio decoders received the session. The user subsequently confirmed that Photos casting works. Browser-selected video casting needs that page to remain active. Original downloaded files retain their audio; unsupported iOS codecs/containers may need a player such as VLC. Browser background/lock behavior and download resumption also depend on its download manager.

Known Fire OS launcher limitation: new artwork is packaged, but the TCL Home/Apps rows have retained an older cached image. Visible thumbnail refresh remains unverified.
