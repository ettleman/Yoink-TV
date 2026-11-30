# Yoink for Fire TV

A standalone, streaming-only TV edition. Search, source selection, playback and the library run on the television. No Mac or account is required. An optional phone browser can control the TV over the same local network.

Tested on the TCL_32V5D-UK running Fire OS 14 (Android API 34, ARMv7 apps). Android 9 or later is supported. The universal installer includes ARM 32-bit and ARM 64-bit engines; the smaller ARMv7 installer suits the tested TCL.

![Yoink TV interface](docs/preview.png)

## Included

- Glass Home, Explore, Sports and Library screens with remote focus navigation and matching house, compass and bookmark icons.
- Football Sports: a fixed control deck and compact horizontal match rail, Live now/Today/Next 7 days, with remembered league and club pickers for its fixtures across all competitions. Guide-matched channels are checked before Watch; unavailable automatic feeds can switch to a checked alternative. The paired phone has the same schedule and team controls.
- Movie and TV search, genre/year/sort filters, metadata, saved titles, episode saves, watched markers and continue watching.
- Full-page season/episode cards, release countdowns, automatic source ranking, and a right-hand panel for alternative sources.
- On-device DHT/torrent streaming with two overlapping 32 MiB windows: the next fills while the current window remains playable. Container probes have a separate bounded allowance within each window. Typical disk limit is 72 MiB, at most 128 MiB for unusually large torrent pieces; stopping clears it. Keep at least 140 MiB free. No full media file is retained.
- Magnet/direct `.torrent` links, direct video streaming, metadata-only yt-dlp link inspection and M3U live TV playlists. Pages requiring separate audio/video files to be merged cannot be saved or merged on this device; choose a directly playable source.
- Native LibVLC picture, audio, captions, full-window/mini playback, ten-second skips, tracks, speed, subtitle timing and next-episode autoplay.
- Phone downloads save the original film/episode file directly to the phone through a separate rolling 32 MiB window, with real byte progress, rate/ETA, original filename, binary attachment and resumable HTTP ranges. No complete file is stored on the TV. One phone download may run alongside one TV stream.
- Cast selected phone photos/videos without saving a full copy on TV. The paired remote can also enable a PIN-protected **Yoink TV** AirPlay receiver for Photos → Share → AirPlay and Control Centre mirroring. Rotate photos/video in 90° steps from the phone; cast video also offers Rotate in the TV Menu.
- Source ranking balances resolution, availability and estimated bitrate. Automatically selected sources that remain stalled can switch to a lighter seeded alternative, preserving position and mini-player state; manually chosen sources are respected.
- A brief top-right badge shows the actual decoded video dimensions. Healthy source matches return promptly while slower providers continue filling the cache.
- A minimal local phone remote: scan the QR code, search/browse on the phone, select Play on TV, and pause/resume/seek/stop. Video remains on the TV.

There are no TV download controls, TV offline queue or full-file TV download engine. Phone downloads are an explicit destination on the paired phone interface. Upgrading to 0.2.0 removes legacy saved media and transient files to reclaim space, as requested by the owner. Saved title bookmarks, settings and watch progress remain intact.

TV state is independent of desktop Yoink. macOS window controls, the desktop phone companion, and the full Wikidata filter builder are outside this TV edition. Source-provider availability and DRM/login-restricted pages depend on their services.

## Install

Open the signed [Yoink-TV.apk](https://github.com/ettleman/Yoink-TV/releases/latest/download/Yoink-TV.apk) in Downloader and select Install after allowing Downloader to install unknown apps. Updates use the same application ID and signing key.

For the tested TCL or another ARMv7 device, use [Yoink-TV-armv7.apk](https://github.com/ettleman/Yoink-TV/releases/latest/download/Yoink-TV-armv7.apk), approximately 53 MiB. Use the universal installer when architecture is unknown. The stable universal URL remains `https://github.com/ettleman/Yoink-TV/releases/latest/download/Yoink-TV.apk`; it can be registered with a numeric Downloader code. Source archives, notices and SHA-256 files accompany the [release](https://github.com/ettleman/Yoink-TV/releases/latest).

## Phone remote

1. On Home, scan the QR fixed at the top left. Move focus left from the Home tab to enlarge it; moving away shrinks it. It stays pinned while scrolling and is hidden on other tabs. Select it for connection help. The top-right phone icon and Settings → Use your phone remain available elsewhere.
2. Connect the phone to the same home network and scan the QR code using its camera.
3. Browse/search in the phone browser and choose Play on TV. Playback controls appear while the TV is playing.

No phone app, account, cloud service or Mac is used. The browser remembers its pairing; bookmark the remote page to reopen it while Yoink is running. If the TV's local IP changes, scan the code again. Guest Wi-Fi/client isolation can prevent devices reaching each other.

The controller binds to the TV's private IPv4 address on port 8787 while its Yoink activity exists. It requires the secret carried by the QR fragment for every API call, validates Host and Origin, rejects cross-origin control, and exposes an explicit action allowlist. The QR fragment is removed after pairing and retained in browser storage. The controller serves bundled assets, authenticated commands, bounded casting chunks and explicitly prepared phone downloads. Download links have separate random per-file capabilities; they never expose arbitrary private files. Phone video ranges are pulled in chunks of at most 512 KiB and photos are reduced to screen-sized images. Stopping the activity closes the server. HTTP is local-network transport; use a trusted home network.

To cast, tap the casting icon in the phone header. Choose a photo/video, or enable AirPlay and select **Yoink TV** from Photos → Share → AirPlay. Enter the code shown on the television or in the paired remote; use it when iPhone calls this an AirPlay password. The rotation button appears while casting. Keep the browser page open while casting a selected video; AirPlay handles its own connection.

To download, open a film or episode options and select **Download to this device**, choose a preferred quality, then **Save to this device** when ready. The browser handles the final download into Files. The remote reports bytes sent, rate and ETA; it does not claim that a file has been saved merely because bytes were sent. Original audio is preserved; MKV or unsupported audio codecs may need a player such as VLC on iPhone. Locking/backgrounding a browser may pause its transfer; range requests and the prepared link permit resuming, subject to that browser's download manager. A finished download automatically makes room for the next one. An idle prepared link expires after 30 minutes. No TV copy is retained.

[AirPlay source and rebuilding](AIRPLAY-SOURCE.md) describes the embedded open-source receiver.

## TV remote

Direction buttons move; Select opens or plays. Back during full-window playback offers Minimise or Stop stream; Minimise is selected first. Back again dismisses the choice and keeps watching. Stop stream also clears the temporary buffer. The play icon at the top right returns to full-window playback. Back closes a panel/dialog before navigating back; Back on Home offers Quit.

Play/Pause works in either player size. With player controls hidden, Left/Right skip ten seconds and Select toggles playback. The six icon controls are Rewind, Play/Pause, Fast forward, Captions, Mini player and Close. Rewind/forward cycle through 2×, 4× and 8× scanning; Play resumes normal playback. These are bounded, seek-based scan speeds, including reverse, rather than a download or negative decoder rate. Menu retains audio tracks, playback speed, subtitle timing and source switching. On an episode card, Menu opens its options.

Movie details select Play automatically. Series select Continue or the next unwatched episode; search/filter results select their first title. Back restores the catalogue card and scroll position. Dialogs focus the current choice or primary action; closing them restores the opener. The next released episode autoplays by default, including across seasons. Future episodes are not skipped; the preference remains in Settings.

## Sports

Open **Sports** for a single horizontal row of compact match cards, with the league/team selectors, Channels button and filter pills always visible. There is no vertical page scrolling. On a TV remote, Left/Right move by match; Up returns to the filters and Down restores the match. Match cards are approximately half their previous area. Phone portrait and landscape use the same control deck, including compact playback controls.

Premier League remains the default. Other options are Championship, League One, League Two, National League, all four Scottish divisions, Cymru Premier, Northern Irish Premiership, Women's Super League, La Liga, Bundesliga, Serie A and Ligue 1. **Choose a team** searches the current clubs across those leagues and remembers the club/league; its schedule includes cups and European competitions. Dates and rosters are fetched dynamically.

Upcoming fixtures show a ticking countdown to kickoff. Unconfirmed times are labelled; an elapsed countdown alone never marks a match live. Current live fixtures are highlighted, placed first and offer a single **Watch Now** action that checks available guide-matched feeds. In the full-window player, press **Menu** for a compact same-game channel chooser. It highlights the current logical channel, including when an alternate stream link is playing, and keeps the existing video playing while checking a replacement. **Playback settings** remains available in that menu.

**Channels** is independent of fixture times and lists every available logical channel, grouped by broadcast country from playlist/guide metadata. Unknown countries are labelled rather than inferred from server location. Individual channel Play is never gated by kickoff. Equivalent stream links for the same channel/country are tried as alternatives. Errors distinguish denied access, offline URLs, non-video webpages and unsupported formats; an explicit retry can recheck a previously failed link. The phone player also offers Channels for a match.
Schedules and club crests come from ESPN’s public endpoints. These endpoints are undocumented and may change. A small [TV-checked alternative list](channels/README.md), community M3U collections and XMLTV programme guides supply channel listings; no account or schedule API key is required. Automatic match selection requires both clubs and the scheduled programme time (excluding replays/highlights), or an exact linear-channel listing for that fixture and broadcast country. Generic services such as Paramount+, Sky+, DAZN and Peacock do not identify a playable linear feed. General league rights and channel names alone never confirm coverage. Other channels remain available for manual checks, labelled **programme unconfirmed**. Imported sports playlists can include an optional XMLTV guide URL.

Optional subtitle renditions no longer block otherwise muxed video/audio HLS. Embedded captions remain available; separate WebVTT rendition playlists are not relayed. Master playlists prefer an available variant up to 1080p / 6 Mb/s instead of always choosing the first, often low-resolution variant.

Watch checks a small bounded sample of actual video and validates segment timing before opening the native player. Supported HLS MPEG-TS channels pass through a 512 KiB RAM pipe, which avoids the video engine’s adaptive-playlist crash when public feeds jump segment numbers. Playlist refreshes resolve changing media URLs; stalled input ends cleanly for backup switching. Encrypted HLS, separate audio/video tracks, fragmented-MP4 HLS and byte-range HLS are currently excluded from automatic checks. Automatic playback can try up to three guide-matched backups after a failure; selecting a particular channel respects that choice. Live sports do not alter film/episode watch progress. No complete sports video is saved; schedule/playlist metadata on disk is capped at 12 MiB.

International matching also uses BroadcastAtlas and available GB/FR/DE/ZA/PH/BR/CA/NZ XMLTV guides. Country guides are streamed through a bounded XML parser, retaining only available channel identities. Exact country-scoped display-name aliases map numeric guide IDs. Decompressed input is capped at 48 MiB; compressed input at 8 MiB; retained programme text at 4 MiB per guide. Filtered guide caches refresh after four hours within the existing 12 MiB total metadata cap. Guides warm away from navigation. A changed channel set invalidates the filtered guide cache.

Channel choices, native same-game menus and the startup resolution badge show listed audio languages. Named language/region feeds remain distinct; only known quality/provider suffixes are normalized. Unknown languages are explicit. The compact identity/language asset comes from the public iptv-org API, contains no media URLs and can be regenerated with `python3 scripts/update-sports-metadata.py`. Automatic preflight interleaves logical channels so many bad URLs for one service cannot exclude all overseas alternatives.

Public feeds, guides, regional restrictions and languages vary. A working video sample or programme listing does not guarantee that a particular match will remain available, and this does not provide guaranteed coverage of most or every match. The channel panel shows unavailable sources and offers Refresh.

## Build

Install JDK 17 or 21, Android command-line tools and platform 36/build tools. Set `ANDROID_HOME`. Runtime target is API 34; VLC requires compile SDK 36.

```sh
./gradlew :app:assembleDebug :app:testDebugUnitTest :app:lintDebug
./scripts/build-release.sh
```

Set `YOINK_TV_ABIS=armeabi-v7a` for the smaller TCL installer; leave it unset for both ABIs. `YOINK_TV_BUILD_DIR` and `YOINK_TV_OUTPUT_DIR` select separate build/output directories. Keep signing material outside the project and back it up securely for update compatibility. Neither private key nor password is packaged or uploaded.

## Verification

The 0.8.1 channel follow-up adds Main Event and a separately labelled beIN Sports 1 feed after one-minute native checks, plus exact compact Sky guide aliases. See [channel verification and limitations](channels/README.md); the beIN region/language is unconfirmed and Main Event was intermittent during testing.

`PlaybackSafetyTest` checks source matching and HTTP ranges. `StreamWindowTest` checks piece-window bounds. `BoundedStreamingTest` exercises an 8 GiB generated torrent with less free device space: exact ranges near the beginning/middle/end, backward reads, bounded storage, native picture/audio, pause/seek and cleanup.

`SustainedStreamingTest` plays a generated three-minute 720p H.264/AAC clip through a shared 1 MiB/s rate limit, asserting bounded storage, actual video/audio output and multiple live window handovers without sustained stalls. Run `YOINK_TV_FIXTURE_HOST=<LAN-IP> node scripts/serve-paced-fixture.mjs <180-second-clip.mp4>` and pass `/paced.torrent` as `pacedFixtureUrl`. For a native torrent peer instead of the HTTP web seed, also pass `seedVideoUrl` pointing to an unrestricted copy of that same generated clip. Instrumentation alone creates and removes its local seed copy; the production player still uses only bounded windows. `SourceRecoveryTest` uses a real on-device torrent seed peer to exercise automatic replacement, saved position, mini-player state and manual/pause safeguards.

`PlayerUxTest` exercises the actual TCL keypad: six icon controls, focus order, forward/reverse scan speeds, captions, Back cancellation, Minimise/Stop with buffer cleanup, natural-ending completion/event delivery, and Play being selected on opening a real catalogue title. It intercepts the Play activation during catalogue testing instead of retrieving real film sources.

`PhoneRemoteTest` checks authorization, foreign-origin/unsupported-action rejection, disabled downloads, private-file isolation, HTTP-driven native play/pause/seek/stop, QR decoding from the real TV screen, and legacy-file removal without losing library data.

Supply generated test media using `YOINK_TV_FIXTURE_HOST=<LAN-IP> node scripts/serve-large-fixture.mjs <clip.mp4>`, then pass its `/fixture.torrent` and `/video.mp4` as `fixtureUrl` and `sourceUrl`. For `SportsTest` use `/clip.mp4` as `sourceUrl`. `PhoneMediaTest` needs `/video.mp4` for its virtual large-file range comparisons and uses `/clip.mp4` internally for casting. Set `YOINK_TV_TEST_BUILD_TYPE=release` to instrument a signed release. Private LAN web-seed access is enabled in instrumentation only; production retains libtorrent's SSRF protection.

For phone layout and interaction checks, run `npm install` in `scripts`, `npx playwright install webkit`, and `npm run check-phone-remote`. It uses generated catalogue fixtures and checks 320/390/430-pixel portrait layouts and 852-pixel landscape, search, TV play/transport, future episodes, source panels, pairing persistence and horizontal containment. Test artifacts default to `/tmp/yoink-phone-remote-tests`.

Run `npm run check-tv-navigation` in `scripts` for the desktop TV WebView layout and keypad fixture tests, including autoplay across seasons, cancellation, and returning Home fully to the top so the complete logo is visible.

`npm run check-sports` checks TV Watch focus, team selection across competitions, remembered preferences, sources, cancellation, recovery and all four phone sizes. `SportsMatchTest` checks club aliases, replay/time rejection and date parsing. `HlsPlaylistTest` checks playlist timing and sequence gaps; `HlsRelayTest` plays generated HLS with sequence jumps through native picture/audio without writing video to disk. `node scripts/serve-sports-hls.mjs <generated-HLS-directory>` supplies its `hlsFixtureUrl` at `/master.m3u8`. `SportsTest` exercises generated schedule/guide data and actual native video/audio, backup switching, mini-player preservation and cancellation on the physical TV. Pass `/clip.mp4` (the small generated clip) as its `sourceUrl`, never the virtual 8 GiB `/video.mp4`.

`python3 scripts/collect-sports-schedule.py --date YYYY-MM-DD --output /tmp/schedule.json` collects all 16 configured leagues for seven days. Serve it locally and pass its URL as `sportsAuditUrl` to the opt-in `GlobalSportsAuditTest`. The on-TV report separates per-fixture listings from reachable video samples; it never reports a future fixture as a played match. The language and numeric-ID/parser regressions also check that foreign services, countries and audio feeds remain distinct.

See [VALIDATION.md](VALIDATION.md) for results and limits.

## Distribution and source

This independent TV project uses the GPL-licensed youtubedl-android library and is distributed under GPL 3.0. FFmpeg and the media-downloading module have been removed. Keep application source, build instructions and dependency notices alongside the APK. Exact dependencies and upstream source locations are in [THIRD-PARTY.md](THIRD-PARTY.md); licence texts ship in `app/src/main/assets/licenses`.

Known Fire OS launcher limitation: the APK includes corrected artwork, but the tested TCL Home/Apps rows have retained older cached thumbnails through updates and restarts. A visible refresh is not claimed as verified.
