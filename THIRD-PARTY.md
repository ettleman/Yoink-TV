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
