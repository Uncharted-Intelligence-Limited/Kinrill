#!/usr/bin/env bash
set -euo pipefail

if [[ $# -ne 1 ]]; then
  printf 'Usage: %s ANDROID_DEVICE_SERIAL\n' "$0" >&2
  exit 2
fi

serial=$1
sdk_dir=${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}
if [[ ! -x "$sdk_dir/platform-tools/adb" || -z "$sdk_dir" ]]; then
  printf 'Set ANDROID_HOME to an Android SDK with Platform-Tools installed.\n' >&2
  exit 2
fi
adb="$sdk_dir/platform-tools/adb"
if [[ $("$adb" -s "$serial" get-state) != device ]]; then
  printf 'Select an online device from adb devices.\n' >&2
  exit 2
fi

revision=d444aff0c72dadd0f5c442ea2bc3559b62916e01
source_url=https://github.com/solana-mobile/mock-mwa-wallet.git
source_dir=$(mktemp -d "${TMPDIR:-/tmp}/kinrill-mock-wallet.XXXXXXXX")
trap 'rm -rf -- "$source_dir"' EXIT

git -C "$source_dir" init -q
git -C "$source_dir" fetch --depth 1 "$source_url" "$revision"
git -C "$source_dir" checkout --quiet --detach FETCH_HEAD
test "$(git -C "$source_dir" rev-parse HEAD)" = "$revision"
printf 'sdk.dir=%s\n' "$sdk_dir" > "$source_dir/local.properties"
(
  cd "$source_dir"
  ./gradlew :app:assembleDebug
)
"$adb" -s "$serial" install -r "$source_dir/app/build/outputs/apk/debug/app-debug.apk"
printf 'Installed Solana Mobile Mock MWA Wallet (%s) on %s.\n' "$revision" "$serial"
