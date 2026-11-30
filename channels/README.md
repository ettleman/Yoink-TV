# Checked channel alternatives

`football.m3u` is a small curated supplement to the existing community directories. The application loads it first and includes an identical bundled fallback. Entries use the actual channel and broadcast-country identity; a foreign Sky/TNT channel or beIN XTRA is never relabelled as a UK/premium equivalent. Equivalent links are grouped under the same guide ID and checked again on Play.

Checked on the physical TCL_32V5D-UK / Fire OS 14 on 28 November 2026:

| Service | Broadcast country | Native result |
| --- | --- | --- |
| Sky Sports Premier League | UK | Two alternate links decoded video/audio |
| Sky Sports Action, F1, Cricket, Golf, Racing, Tennis | UK | Video/audio decoded |
| TNT Sports 1 | UK | Video/audio decoded |
| beIN SPORTS XTRA | US | Five distribution links decoded video/audio |
| beIN SPORTS XTRA en Español | US | Two distribution links decoded video/audio |
| NBC Sports NOW | US | Video/audio decoded |

The per-link hashes, candidate indexes, date and measured startup times are in `verification.json`. Each successful native check required at least 12 seconds after first decoded picture/audio, more than ten displayed pictures, and continued frame advancement. These are short checks, not promises of match-length availability, distribution rights or regional access.

In the 28 November sweep, no usable replacement was verified for Sky Sports Main Event/Football, TNT Sports 2–4, CBS Sports Network/Golazo, or the main subscription beIN services. See the 30 November follow-up below for two additions. Current candidates returned access denied, missing/non-video responses or unavailable endpoints. CBS's official Golazo/HQ live URLs also returned HTTP 403 on the tested TV/network. These services must not be reported as working. Exposed provider-account URLs were discarded, not distributed. beIN XTRA and NBC Sports NOW are distinct services and do not replace premium match coverage.

For a new candidate, verify the exact channel and country, reject account credentials, probe bounded media bytes, then run the opt-in `PublicChannelAuditTest` on the device with an explicit `channelAuditUrl`. Its JSON endpoint supplies a single `playlist` URL. The test writes only names/hashes/results to `channel-audit.json` in the app's external test directory. Ordinary fixture tests skip it. Keep any diagnostic connection details outside the repository, and remove generated test files afterward.

Update both `channels/football.m3u` and `app/src/main/assets/sports-football.m3u` together. Do not add a link simply because its web request returns HTTP 200; HTML error pages, stationary slates, wrong channels and different regional services are not replacements.

The user additionally confirmed picture and sound for the Sky Premier League replacement in the regular 0.7.1 app. The TCL screen-capture path omits hardware video, so black screenshots are not classified as failed decoding, nor as visual identity proof.


## International expansion (0.8.0)

A separate public-directory sweep tested 125 global feed candidates. Forty-one returned a recognisable media sample. Twenty-three selected MPEG-TS candidates were tested on the physical TCL; nineteen passed the same decoded video/audio and 12-second frame-advancement check. Four were omitted after failing the longer native check. The nineteen new alternatives include Portuguese DAZN 3/ESPN, Spanish ESPN/TNT/Sky Mexico feeds, Georgian Setanta, Slovak Arena/Canal+ and other regional services. These are their directory identities, not replacements labelled as the UK services. Country and listed languages are recorded per link in `verification.json` and shown by the app.

The curated list now has 36 stream alternatives. Language metadata comes from the public channel/feed directory, not speech recognition; it can differ from the selected audio track. The hardware video capture limitation remains, and short decoding tests do not establish exact programme identity or match-length reliability.

A separately dated full-schedule audit is recorded in `coverage-2026-11-28.json`. It separates exact match listings, reachable media samples and native channel checks. A broadcaster listing alone does not establish usable coverage; future fixtures are never counted as successfully watched matches. Public-directory coverage does not support a 99% match-success claim.


## Forum and public-list follow-up (0.8.1, 30 November)

The follow-up read 86 public source files and checked 456 distinct root addresses (465 URL/header variants). Forum and Reddit suggestions were leads, not evidence of working playback. Of 34 sample-positive or retried candidates rechecked on 30 November, 28 still returned recognisable media; most were duplicate links, existing alternatives or mislabelled services. The sanitized counts, native results and exclusions are in `research-2026-11-30.json`.

Two links were added, bringing the supplement to 38:

- **Sky Sports Main Event (UK):** the first native attempt timed out. A second attempt displayed 3,024 frames and decoded audio for at least 60 seconds. A bounded visual sample showed Ref Watch, consistent with the separately dated Main Event listing at 11:00. The sample was a shared Sky Sports News simulcast; this does not establish future match-length availability or every future programme's identity.
- **beIN SPORTS 1 (feed unconfirmed):** branding was visible in bounded samples on both 28 and 30 November. The native test displayed 1,724 frames and decoded audio for at least 60 seconds. Spoken language and regional feed could not be confirmed, so both remain unconfirmed. This entry has a distinct guide identity and appears under Country unknown; it is available through Channels but deliberately does not claim automatic fixture coverage.

The previously curated Sky Premier League and Action links also passed 60-second rechecks. They are not new channels. A Sky Sports+ candidate decoded successfully but is omitted because its exact channel identity could not be corroborated. A source labelled beIN Spanish actually displayed ESPN 2; other purported premium beIN links resolved to beIN XTRA. These were not added as premium replacements.

No usable Fubo Canada, Sky Sports Football, TNT Sports 2–4, CBS Sports Network or CBS Golazo replacement was verified on this TV/network. US Fubo candidates do not establish Canadian Premier League coverage. The checked Fubo candidates were unavailable or used an unsupported encrypted format. Account/session links and DRM-key entries were excluded. A working sample is not evidence of a 99% match-success rate.

Exact compact UK XMLTV labels (`SkySpMainEvHD`, `SkySpActionHD`, `SkySpPLHD`, `SkySpFballHD`) now resolve to their corresponding UK identities. The aliases remain country scoped and do not merge regional or language feeds.

For a longer opt-in native check, pass `channelAuditSeconds=60` (allowed range 12–120). Inspect each result's `working` field: an overall successful audit test means the audit completed, not that all candidate channels worked.
