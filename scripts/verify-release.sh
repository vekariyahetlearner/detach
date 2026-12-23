#!/usr/bin/env bash
# Check a signed Detach APK before publishing it or after downloading it.
set -euo pipefail
apk=${1:?Usage: verify-release.sh path/to/Detach.apk}
sdk=${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}
if [[ -z "$sdk" ]]; then
  sdk=$(sed -n 's/^sdk.dir=//p' "$(dirname "$0")/../local.properties")
fi
bt=$(ls -d "$sdk"/build-tools/* | sort -V | tail -1)
fail() { echo "Release check failed: $*" >&2; exit 1; }

# Public signing certificate of the GitHub release, starting with v0.6.2.
expected=9a5a877f8d008d76387a5088a80285c72ed06b52dfb21de7f59f080328a8ca80
certs=$("$bt/apksigner" verify --min-sdk-version 28 --print-certs "$apk")
actual=$(sed -n 's/^Signer #[0-9]* certificate SHA-256 digest: //p' <<<"$certs")
[[ "$actual" == "$expected" ]] || fail "signing certificate differs from the public release"
"$bt/zipalign" -c -P 16 4 "$apk"
info=$("$bt/aapt2" dump badging "$apk")
[[ "$info" == "package: name='io.github.detach' "* ]] || fail "wrong package"
grep -Exq "(minSdkVersion|sdkVersion):'28'" <<<"$info" || fail "minimum Android version changed"
if grep -Eq 'application-debuggable|application-testOnly|^native-code:|^uses-split:|^package: .* split=' <<<"$info"; then
  fail "expected a standalone release with no ABI restrictions"
fi
permissions=$("$bt/aapt2" dump permissions "$apk")
[[ "$permissions" != *android.permission.INTERNET* ]] || fail "unexpected internet permission"
head -1 <<<"$info"
echo "Verified release signature, alignment, package and permissions."
