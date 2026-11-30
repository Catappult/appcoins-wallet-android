#!/usr/bin/env bash
# Checks that a release APK is the one we mean to publish. Exits non-zero on the first problem.
# Usage: verify-release-apk.sh <apk> <versionName> <versionCode>
set -euo pipefail

APK=$1
EXPECTED_NAME=$2
EXPECTED_CODE=$3
EXPECTED_PACKAGE=com.appcoins.wallet
# SHA-256 of the production signing certificate (CN=Blockchain Distribution Services).
EXPECTED_CERT=b46d2e4a263b41c86f6d1fe490b72796ded4c27f10a5de1e22de1d14985c1a74

SDK=${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Library/Android/sdk}}
BUILD_TOOLS=$(ls -d "$SDK"/build-tools/* | sort -V | tail -1)

fail() { echo "FAIL $(basename "$APK"): $1" >&2; exit 1; }

badging=$("$BUILD_TOOLS/aapt2" dump badging "$APK")
grep -q "^package: name='$EXPECTED_PACKAGE' versionCode='$EXPECTED_CODE' versionName='$EXPECTED_NAME' " <<<"$badging" \
  || fail "expected $EXPECTED_PACKAGE $EXPECTED_NAME ($EXPECTED_CODE), got: $(grep '^package:' <<<"$badging")"
grep -q "application-debuggable" <<<"$badging" && fail "APK is debuggable"

# apksigner words the signer differently across build-tools versions, so match any signer line.
signers=$("$BUILD_TOOLS/apksigner" verify --print-certs "$APK" 2>&1) || fail "apksigner ($BUILD_TOOLS) rejected the APK: $signers"
cert=$(sed -n 's/^.*Signer.*certificate SHA-256 digest: //p' <<<"$signers" | sort -u)
[ "$cert" = "$EXPECTED_CERT" ] || fail "signed with certificate ${cert:-<none>}, expected the production one. apksigner ($BUILD_TOOLS) said: $signers"

# Without this UUID Sentry cannot match crashes to the uploaded R8 mapping.
uuid=$(unzip -p "$APK" assets/sentry-debug-meta.properties 2>/dev/null | sed -n 's/^io\.sentry\.ProguardUuids=//p' || true)
[[ "$uuid" =~ ^[0-9a-f-]{36}$ ]] || fail "no Sentry mapping UUID in the APK"

# Same for Crashlytics: all zeros means the build did not upload its mapping.
crashlytics=$("$BUILD_TOOLS/aapt2" dump resources "$APK" | grep -A1 'crashlytics.mapping_file_id' | grep -o '"[0-9a-f]\{32\}"' | tr -d '"' || true)
[[ "$crashlytics" =~ ^[0-9a-f]{32}$ && "$crashlytics" =~ [1-9a-f] ]] || fail "no Crashlytics mapping ID in the APK (got '${crashlytics}')"

echo "OK $(basename "$APK"): $EXPECTED_NAME ($EXPECTED_CODE), production certificate, Sentry UUID $uuid, Crashlytics mapping $crashlytics"
