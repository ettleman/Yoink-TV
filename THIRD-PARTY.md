# Dependencies and corresponding source

The TV app's Gradle files pin all direct binary dependencies. No desktop Yoink helpers, credentials, history or source files are embedded.

| Component | Version | Licence | Upstream source |
| --- | --- | --- | --- |
| LibVLC Android | 3.7.8 | LGPL 2.1 or later | https://code.videolan.org/videolan/vlc-android (libvlc Android module), https://code.videolan.org/videolan/vlc |
| libtorrent4j | 2.1.0-39 | MIT | https://github.com/aldenml/libtorrent4j |
| libtorrent | bundled by libtorrent4j | BSD 3-Clause | https://github.com/arvidn/libtorrent |
| youtubedl-android library (URL inspection only) | 0.18.1 | GPL 3.0, upstream bundled component licences | https://github.com/yausername/youtubedl-android/tree/0.18.1 |
| yt-dlp | bundled by youtubedl-android | Unlicense | https://github.com/yt-dlp/yt-dlp, https://github.com/xibr/ytdlp-lazy |
| Python | bundled by youtubedl-android | PSF | https://github.com/python/cpython, upstream BUILD_PYTHON.md |
| OkHttp | 4.12.0 | Apache 2.0 | https://github.com/square/okhttp/tree/parent-4.12.0 |
| jsoup | 1.18.3 | MIT | https://github.com/jhy/jsoup/tree/jsoup-1.18.3 |
| NanoHTTPD | 2.3.1 | BSD 3-Clause | https://github.com/NanoHttpd/nanohttpd/tree/nanohttpd-project-2.3.1 |
| JNA | 5.17.0 | Apache 2.0 (chosen dual-licence option) | https://github.com/java-native-access/jna/tree/5.17.0 |
| ZXing core | 3.5.3 | Apache 2.0 | https://github.com/zxing/zxing/tree/zxing-3.5.3 |
| Android AirPlay Server / UxPlay | v0.0.36 / pinned submodule | GPL 3.0 | https://github.com/jqssun/android-airplay-server/tree/v0.0.36, https://github.com/FDH2/UxPlay |
| libplist / FFmpeg audio decoders | pinned in AIRPLAY-SOURCE.md | LGPL 2.1 or later | corresponding AirPlay source archive |
| OpenSSL / Oboe / LLVM C++ runtime | pinned upstream receiver build | Apache 2.0 / Apache 2.0 with LLVM exceptions | corresponding AirPlay source and upstream build scripts |
| Kotlin / AndroidX | see Gradle dependency report | Apache 2.0 | https://github.com/JetBrains/kotlin, https://android.googlesource.com/platform/frameworks/support |

The release source archive includes the TV application and its Gradle wrapper, exact direct dependency coordinates, tests and build scripts. The youtubedl-android 0.18.1 source archive is included beside the installer, with its native build scripts and component-source instructions. Native library replacements can be supplied through the Gradle dependencies and rebuilt into an APK. Release code is not obfuscated. Rebuilding for personal modification does not require the distributor's private signing key.

Catalogue metadata and artwork come from Cinemeta/MetaHub. Source listings come from the configured providers. No film, TV episode or third-party playlist is included in the installation.

The AirPlay receiver corresponding source, dependency commits, local replacement mechanism and rebuild instructions are documented in [AIRPLAY-SOURCE.md](AIRPLAY-SOURCE.md). The recursive source archive is supplied beside the installer.

## Sports data sources

Fixtures, scores, club names and crests are retrieved at runtime from [ESPN](https://www.espn.com/soccer/) through its public soccer endpoints at `https://site.api.espn.com/apis/site/v2/sports/soccer`. These endpoints are undocumented; no fixture database or artwork is bundled. ESPN and club marks remain their respective owners’ property.

The default channel directory reads runtime listings from [iptv-org](https://github.com/iptv-org/iptv), [Nexonic IPTV](https://github.com/nexonic-technologies/nexonic-iptv) and the [SPxMM3R1 collection and XMLTV guide](https://github.com/SPxMM3R1/lista-m3u). Yoink does not host their streams, include channel media in its installer or guarantee availability or rights in any region. Users may also import their own M3U/XMLTV sources.

The curated alternative list and dated per-link audit are documented in [channels/README.md](channels/README.md). Candidate indexes are recorded in `channels/verification.json`; URLs are not described as broadcaster-approved merely because they are publicly listed.

Sports identity metadata is derived from the [iptv-org public API](https://github.com/iptv-org/api) (Unlicense). The bundled `sports-metadata.json` contains channel identities, aliases and listed audio languages, without media URLs. Its reproducible generator is `scripts/update-sports-metadata.py`. Programme listings are fetched at runtime from source-specific XMLTV, [BroadcastAtlas](https://broadcastatlas.com/) and the [EPG.PW country guides](https://epg.pw/xmltv.html?lang=en); no media is supplied by those guides.
