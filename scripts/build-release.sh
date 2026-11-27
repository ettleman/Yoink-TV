#!/bin/sh
set -eu
task_root=$(CDPATH= cd -- "$(dirname -- "$0")/.." && pwd)
signing_dir="${YOINK_TV_SIGNING_DIR:-$HOME/Library/Application Support/Yoink TV/Signing}"
mkdir -p "$signing_dir"
chmod 700 "$signing_dir"
export YOINK_TV_KEYSTORE="$signing_dir/yoink-tv.jks"
password_file="$signing_dir/password"
if [ ! -f "$password_file" ]; then
    umask 077
    openssl rand -hex 32 > "$password_file"
fi
export YOINK_TV_STORE_PASSWORD="$(cat "$password_file")"
if [ ! -f "$YOINK_TV_KEYSTORE" ]; then
    "${JAVA_HOME:+$JAVA_HOME/bin/}keytool" -genkeypair -keystore "$YOINK_TV_KEYSTORE" -storepass:env YOINK_TV_STORE_PASSWORD -keypass:env YOINK_TV_STORE_PASSWORD -alias yoink-tv -keyalg RSA -keysize 3072 -validity 10000 -dname "CN=Yoink TV" >/dev/null
fi
chmod 600 "$YOINK_TV_KEYSTORE" "$password_file"
cd "$task_root"
export YOINK_TV_BUILD_DIR="${YOINK_TV_BUILD_DIR:-$HOME/.cache/yoink-tv/build}"
./gradlew --project-cache-dir "$YOINK_TV_BUILD_DIR-project-cache" :app:testReleaseUnitTest :app:lintRelease :app:assembleRelease
output_dir="${YOINK_TV_OUTPUT_DIR:-$task_root/../outputs/FireTV}"
mkdir -p "$output_dir"
cp "$YOINK_TV_BUILD_DIR/outputs/apk/release/app-release.apk" "$output_dir/Yoink-TV.apk"
chmod 644 "$output_dir/Yoink-TV.apk"
(cd "$output_dir" && shasum -a 256 Yoink-TV.apk > Yoink-TV.apk.sha256)
echo "Signed installer saved to $output_dir/Yoink-TV.apk"
