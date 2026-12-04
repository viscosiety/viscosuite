#!/bin/sh
# write-release-bom.sh <version>: fills viscorunner/release/viscosuite-release.template.json with this
# pipeline's facts and uploads it as com.visco:viscosuite-release:<version> (one JSON file) to the
# project's Maven registry. Runs in the release job (image docker:27 + curl + jq) after the manifests:
#   SHA_*            the sha256 of the published files (package_files[].file_sha256, or, when the API has
#                    none as on GitLab 19.4, of the file as downloaded), so the BOM pins what the registry
#                    really serves, not what we uploaded
#   BASE_DIGEST      the multi-arch manifest digest of viscobase:<version> (container registry API)
#   POSTGRES_IMAGE   $CI_REGISTRY_IMAGE/viscodb; POSTGRES_DIGEST its multi-arch manifest digest of :<version>
# Then proves anonymous pull (a public project; the Standard edition fetches without a token): one
# package file is fetched WITHOUT a token and must answer 200 with the pinned sha256.
# Last, CHANGELOG.md is uploaded beside the BOM as viscosuite-release-<version>-notes.md (the release notes
# the ViscoFoundry portal shows) and read back without a token.
set -eu
VERSION="${1:?usage: write-release-bom.sh <version>}"
API="${CI_API_V4_URL:?}/projects/${CI_PROJECT_ID:?}"
out="viscorunner/target/viscosuite-release-${VERSION}.json"
mkdir -p "$(dirname "$out")"
. "$(dirname "$0")/lib/packages.sh"
token_cfg_init

api() { curl --fail --silent --show-error --config "$_VF_TOKEN_CFG" "$@"; }

SHA_STORE=$(published_sha com/visco/viscostore "viscostore-${VERSION}.war") || { echo "write-release-bom: cannot read the viscostore package" >&2; exit 1; }
SHA_PACK_HEALTH=$(published_sha com/visco/viscolink-pack-health "viscolink-pack-health-${VERSION}-overlay.zip") || { echo "write-release-bom: cannot read the pack-health package" >&2; exit 1; }
[ -n "$SHA_STORE" ] && [ -n "$SHA_PACK_HEALTH" ] || { echo "write-release-bom: a package file sha256 is missing" >&2; exit 1; }

BASE_IMAGE="${CI_REGISTRY_IMAGE:?}/viscobase"
repo_id=$(api "$API/registry/repositories" | jq -r '.[] | select(.name == "viscobase") | .id')
BASE_DIGEST=$(api "$API/registry/repositories/$repo_id/tags/$VERSION" | jq -r '.digest')
case "$BASE_DIGEST" in sha256:*) ;; *) echo "write-release-bom: no digest for viscobase:$VERSION" >&2; exit 1 ;; esac
POSTGRES_IMAGE="${CI_REGISTRY_IMAGE:?}/viscodb"
db_repo_id=$(api "$API/registry/repositories" | jq -r '.[] | select(.name == "viscodb") | .id')
POSTGRES_DIGEST=$(api "$API/registry/repositories/$db_repo_id/tags/$VERSION" | jq -r '.digest')
case "$POSTGRES_DIGEST" in sha256:*) ;; *) echo "write-release-bom: no digest for viscodb:$VERSION" >&2; exit 1 ;; esac

jq --arg v "$VERSION" --arg img "$BASE_IMAGE" --arg bd "$BASE_DIGEST" --arg ss "$SHA_STORE" --arg sp "$SHA_PACK_HEALTH" --arg pd "$POSTGRES_DIGEST" --arg pi "$POSTGRES_IMAGE" '
  walk(if type == "string" then
         gsub("\\$\\{VERSION\\}"; $v) | gsub("\\$\\{BASE_IMAGE\\}"; $img) | gsub("\\$\\{BASE_DIGEST\\}"; $bd)
         | gsub("\\$\\{SHA_STORE\\}"; $ss) | gsub("\\$\\{SHA_PACK_HEALTH\\}"; $sp) | gsub("\\$\\{POSTGRES_DIGEST\\}"; $pd)
         | gsub("\\$\\{POSTGRES_IMAGE\\}"; $pi)
       else . end)' viscorunner/release/viscosuite-release.template.json > "$out"
grep -q '\${' "$out" && { echo "write-release-bom: unfilled placeholder in $out" >&2; grep -n '\${' "$out" >&2; exit 1; }

url="$API/packages/maven/com/visco/viscosuite-release/$VERSION/viscosuite-release-$VERSION.json"
# idempotent: a re-run of the release pipeline finds the BOM already there (same bytes: skip, other bytes: stop)
bom_have=$(published_sha com/visco/viscosuite-release "viscosuite-release-$VERSION.json") || { echo "write-release-bom: cannot ask the registry about the BOM" >&2; exit 1; }
case $(upload_decision "$bom_have" "$(sha256sum "$out" | cut -d' ' -f1)") in
  skip) echo "write-release-bom: $url already published with the same sha256, skipping the upload" ;;
  conflict) echo "write-release-bom: viscosuite-release-$VERSION.json is already published with another content; delete it first" >&2; exit 1 ;;
  *)
    curl --fail --silent --show-error --config "$_VF_TOKEN_CFG" --upload-file "$out" "$url" > /dev/null
    echo "write-release-bom: uploaded $url" ;;
esac

# Anonymous pull proof (no token at all).
anon="$API/packages/maven/com/visco/viscostore/$VERSION/viscostore-$VERSION.war"
tmp=$(mktemp)
curl --fail --silent --show-error --location --output "$tmp" "$anon" || { echo "write-release-bom: anonymous pull of $anon failed: enable 'allow anyone to pull' on the package registry" >&2; exit 1; }
got=$(sha256sum "$tmp" | cut -d' ' -f1); rm -f "$tmp"
[ "$got" = "$SHA_STORE" ] || { echo "write-release-bom: anonymous pull served sha256 $got, the registry reports $SHA_STORE" >&2; exit 1; }
echo "write-release-bom: anonymous pull OK ($anon)"

# The release notes: the changelog as it is at this commit, beside the BOM.
notes_name="viscosuite-release-$VERSION-notes.md"
notes="viscorunner/target/$notes_name"
cp CHANGELOG.md "$notes"
upload_file_once com/visco/viscosuite-release "$notes_name" "$notes" || exit 1
tmp=$(mktemp)
curl --fail --silent --show-error --location --output "$tmp" "$API/packages/maven/com/visco/viscosuite-release/$VERSION/$notes_name" \
  || { rm -f "$tmp"; echo "write-release-bom: anonymous read of $notes_name failed" >&2; exit 1; }
cmp -s "$tmp" "$notes" || { rm -f "$tmp"; echo "write-release-bom: $notes_name reads back with other bytes" >&2; exit 1; }
rm -f "$tmp"
echo "write-release-bom: release notes published ($notes_name)"

# The third-party list as it is at this commit, beside the BOM (Foundry spec 2026-12-03 §4.5).
tpn_name="viscosuite-release-$VERSION-third-party-notices.md"
tpn="viscorunner/target/$tpn_name"
cp THIRD-PARTY-NOTICES.md "$tpn"
upload_file_once com/visco/viscosuite-release "$tpn_name" "$tpn" || exit 1
tmp=$(mktemp)
curl --fail --silent --show-error --location --output "$tmp" "$API/packages/maven/com/visco/viscosuite-release/$VERSION/$tpn_name" \
  || { rm -f "$tmp"; echo "write-release-bom: anonymous read of $tpn_name failed" >&2; exit 1; }
cmp -s "$tmp" "$tpn" || { rm -f "$tmp"; echo "write-release-bom: $tpn_name reads back with other bytes" >&2; exit 1; }
rm -f "$tmp"
echo "write-release-bom: third-party notices published ($tpn_name)"
cat "$out"
