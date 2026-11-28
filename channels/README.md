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

No usable replacement was verified for Sky Sports Main Event/Football, TNT Sports 2–4, CBS Sports Network/Golazo, or the main subscription beIN services. Current candidates returned access denied, missing/non-video responses or unavailable endpoints. CBS's official Golazo/HQ live URLs also returned HTTP 403 on the tested TV/network. These services must not be reported as working. Exposed provider-account URLs were discarded, not distributed. beIN XTRA and NBC Sports NOW are distinct services and do not replace premium match coverage.

For a new candidate, verify the exact channel and country, reject account credentials, probe bounded media bytes, then run the opt-in `PublicChannelAuditTest` on the device with an explicit `channelAuditUrl`. Its JSON endpoint supplies a single `playlist` URL. The test writes only names/hashes/results to `channel-audit.json` in the app's external test directory. Ordinary fixture tests skip it. Keep any diagnostic connection details outside the repository, and remove generated test files afterward.

Update both `channels/football.m3u` and `app/src/main/assets/sports-football.m3u` together. Do not add a link simply because its web request returns HTTP 200; HTML error pages, stationary slates, wrong channels and different regional services are not replacements.

The user additionally confirmed picture and sound for the Sky Premier League replacement in the regular 0.7.1 app. The TCL screen-capture path omits hardware video, so black screenshots are not classified as failed decoding, nor as visual identity proof.
