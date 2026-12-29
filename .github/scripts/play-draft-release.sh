#!/usr/bin/env bash
# Sends a release APK and its R8 mapping to Google Play as a draft on the production track.
# Nothing reaches users: someone still reviews and rolls the draft out in the Play Console.
# Usage: PLAY_SERVICE_ACCOUNT_JSON=<key> play-draft-release.sh <apk> <mapping.txt> <versionName> <versionCode> [test]
# With "test" it goes through the same steps on the internal testing track instead, with a draft
# that points at the APK already live in production: nothing is uploaded and no version code is
# used. Discard that draft in the Play Console afterwards.
#
# Calls the Google Play Developer API with openssl, jq and curl (all on the runner), so the
# service account key never passes through a third-party action.
set -euo pipefail

APK=$1
MAPPING=$2
NAME=$3
CODE=$4
MODE=${5:-publish}
PACKAGE=com.appcoins.wallet
API=https://androidpublisher.googleapis.com/androidpublisher/v3/applications/$PACKAGE
UPLOAD=https://androidpublisher.googleapis.com/upload/androidpublisher/v3/applications/$PACKAGE

[ -f "$APK" ] || { echo "::error::no APK at $APK"; exit 1; }
[ -s "$MAPPING" ] || { echo "::error::no mapping at $MAPPING"; exit 1; }

# OAuth token for the service account: a JWT signed with its key, traded at Google's token endpoint.
b64url() { openssl base64 -A | tr '+/' '-_' | tr -d '='; }
now=$(date +%s)
claims=$(jq -cn --arg iss "$(jq -r .client_email <<<"$PLAY_SERVICE_ACCOUNT_JSON")" --argjson now "$now" \
  '{iss: $iss, scope: "https://www.googleapis.com/auth/androidpublisher",
    aud: "https://oauth2.googleapis.com/token", iat: $now, exp: ($now + 900)}')
jwt="$(printf '{"alg":"RS256","typ":"JWT"}' | b64url).$(printf '%s' "$claims" | b64url)"
sig=$(printf '%s' "$jwt" | openssl dgst -sha256 -sign <(jq -r .private_key <<<"$PLAY_SERVICE_ACCOUNT_JSON") | b64url)
TOKEN=$(curl -sS --fail-with-body https://oauth2.googleapis.com/token \
  -d grant_type=urn:ietf:params:oauth:grant-type:jwt-bearer -d "assertion=$jwt.$sig" | jq -r .access_token)
echo "::add-mask::$TOKEN"

api() { curl -sS --fail-with-body -H "Authorization: Bearer $TOKEN" "$@"; }

# Google rejects a POST without a body length, hence the empty bodies.
EDIT=$(api -X POST -H 'Content-Type: application/json' -d '{}' "$API/edits" | jq -r .id)

TRACK=production
if [ "$MODE" = "test" ]; then
  TRACK=internal
  NAME="Pipeline test - delete me"
  CODE=$(api "$API/edits/$EDIT/tracks/production" | jq -r \
    '[.releases[]? | select(.status == "completed" or .status == "inProgress") | .versionCodes[] | tonumber] | max // empty')
  if [ -z "$CODE" ]; then
    api -X DELETE "$API/edits/$EDIT" > /dev/null
    echo "::error::No live release on production for the test draft to point at."
    exit 1
  fi
else
  # A re-run after a successful upload: the version code is taken, so leave Play as it is.
  apks=$(api "$API/edits/$EDIT/apks")
  taken=$(jq --argjson code "$CODE" 'any(.apks[]?; .versionCode == $code)' <<<"$apks")
  if [ "$taken" = "true" ]; then
    api -X DELETE "$API/edits/$EDIT" > /dev/null
    echo "::notice::Version code $CODE is already on Google Play, nothing uploaded."
    exit 0
  fi
fi

# A new draft next to a staged rollout has been reported to halt that rollout
# (r0adkll/upload-google-play#179), so leave Play alone while one is in progress.
track=$(api "$API/edits/$EDIT/tracks/$TRACK")
if jq -e 'any(.releases[]?; .status == "inProgress")' <<<"$track" > /dev/null; then
  api -X DELETE "$API/edits/$EDIT" > /dev/null
  echo "::warning::A staged rollout is in progress on $TRACK, so no draft was created. Upload $NAME ($CODE) and its mapping by hand once the rollout is complete."
  exit 0
fi

if [ "$MODE" != "test" ]; then
  api -X POST -H 'Content-Type: application/vnd.android.package-archive' --data-binary "@$APK" \
    "$UPLOAD/edits/$EDIT/apks?uploadType=media" > /dev/null
  api -X POST -H 'Content-Type: application/octet-stream' --data-binary "@$MAPPING" \
    "$UPLOAD/edits/$EDIT/apks/$CODE/deobfuscationFiles/proguard?uploadType=media" > /dev/null
fi
# The update sends the track's other releases back unchanged: the API doesn't say what happens to
# the ones left out. An older draft is replaced by this one.
jq --arg track "$TRACK" --arg name "$NAME" --arg code "$CODE" \
  '{track: $track, releases: ([.releases[]? | select(.status != "draft")] + [{name: $name, versionCodes: [$code], status: "draft"}])}' \
  <<<"$track" \
  | api -X PUT -H 'Content-Type: application/json' --data-binary @- "$API/edits/$EDIT/tracks/$TRACK" > /dev/null
# Fail rather than cancel changes that are in Google's review (the default cancels and resubmits them).
api -X POST -d '' "$API/edits/$EDIT:commit?changesInReviewBehavior=ERROR_IF_IN_REVIEW" > /dev/null

if [ "$MODE" = "test" ]; then
  echo "Test run: draft \"$NAME\" created on internal testing, pointing at version code $CODE that is live in production. Nothing was uploaded. Discard the draft in the Play Console (Testing > Internal testing)."
else
  echo "Google Play: draft production release $NAME ($CODE) created with its mapping. Review and roll it out in the Play Console."
fi
