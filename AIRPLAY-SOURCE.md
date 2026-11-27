# Embedded AirPlay receiver

Yoink uses the native receiver and Android video renderer from **jqssun/android-airplay-server v0.0.36**, GPL-3.0, commit `a46cca0a6a1274e9e33c0e750f0f1c1eb1d881ea`:
https://github.com/jqssun/android-airplay-server/tree/v0.0.36

The small Kotlin bridge, discovery and renderer files retain their upstream package for JNI compatibility. Yoink's lifecycle, PIN display, LibVLC HLS playback, controls and rotation live in `AirPlayReceiver.kt` and `MainActivity.kt`.

The build downloads the upstream release APK, checks SHA-256 `b8c7c595ed93f91562feedce92c27800f08f9c84df424f6ac2045e82324cf2a4`, and extracts only `libairplay_native`, `libcrypto`, `liboboe` and the matching C++ runtime for supported ABIs. It does not install or launch the upstream application. The newer C++ runtime is selected for the whole package; release validation checks the packaged digest and the existing torrent/VLC engines together.

## Corresponding source and rebuilding

`AirPlay-v0.0.36-source.tar.gz` is distributed beside Yoink's release installer. It includes the receiver, JNI/audio engine, patches, CMake/Gradle build scripts and the recursively checked-out dependencies, without generated binaries or Git history.

Pinned dependency commits:

- UxPlay: `df67c212a433cf6dda3676dd40c097900d24e645` (GPL-3.0)
- FFmpeg audio decoders: `38b88335f99e76ed89ff3c93f877fdefce736c13` (LGPL-2.1-or-later; ALAC/AAC only, no network or video encoders)
- libplist: `f41b1ea67045e0c09339974d83e389972d84f166` (LGPL-2.1)
- openssl-cmake: `4edd36a8dab5f85a8f92650b5bdf6e0cab13aab8` (build scripts); OpenSSL 3.4.4 is fetched by its supplied build (Apache-2.0)
- Oboe version and other build-tool versions are pinned in the included `gradle/libs.versions.toml` (Apache-2.0).

When building from the source archive, initialise a local Git baseline in its UxPlay directory first, because upstream's repeatable patch task uses `git checkout` before reapplying patches:

```sh
git -C app/src/main/cpp/third_party/UxPlay init
git -C app/src/main/cpp/third_party/UxPlay add .
git -C app/src/main/cpp/third_party/UxPlay -c user.name=Source -c user.email=source@example.invalid commit -m "Unpatched source baseline"
```

Alternatively, clone the exact source recursively (its Git baseline is already present):

```sh
git clone --branch v0.0.36 --depth 1 --recurse-submodules --shallow-submodules https://github.com/jqssun/android-airplay-server.git
```

Install its documented Android SDK/NDK 27.0.12077973, JDK and CMake requirements. Run the supplied upstream Gradle build, which applies its checked-in UxPlay patches before native compilation. A debug APK is sufficient for replacing native libraries in a personal Yoink build:

```sh
./gradlew :app:assembleDebug
```

Set `YOINK_AIRPLAY_APK` to that APK's absolute path when building Yoink. This explicit override uses your rebuilt native libraries rather than requiring the distributor's checksum. No distributor signing key is required; use a personal Android signing key. Replace the copied Kotlin renderer/bridge files as needed alongside native changes. Full licence texts remain in the corresponding source archive and Yoink's bundled notices.

The receiver is advertised only after the paired controller enables AirPlay, and is removed when Yoink leaves the foreground. PIN pairing is enabled. Yoink chooses a fresh four-digit code for each receiver activation, sets it through the native pin property and shows the same code on TV and in the authenticated phone remote. Discovery reconnects do not dismiss it; casting start, cancellation or app exit does. Photos/video casting and screen mirroring are supported; protected commercial video services are not a promised capability. There is no Mac or cloud relay.
