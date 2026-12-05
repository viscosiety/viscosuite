#!/bin/sh
# The Maven jobs run in the image built from ci/build-image/Dockerfile, tagged `sha-` plus the first 12
# characters of that file's sha256. This check fails when CI_BUILD_IMAGE_TAG in .gitlab-ci.yml names
# another tag: the jobs would then run in an image that was not built from the file in this commit.
#   sh scripts/ci/check-ci-image.sh           check
#   sh scripts/ci/check-ci-image.sh --print   print the tag the Dockerfile asks for
set -eu
cd "$(dirname "$0")/../.."

if command -v sha256sum >/dev/null 2>&1; then
  sum=$(sha256sum ci/build-image/Dockerfile)
else
  sum=$(shasum -a 256 ci/build-image/Dockerfile)
fi
want="sha-$(printf '%s' "$sum" | cut -c1-12)"

if [ "${1:-}" = "--print" ]; then
  echo "$want"
  exit 0
fi

have=$(sed -n 's/^  CI_BUILD_IMAGE_TAG: *"\([^"]*\)".*/\1/p' .gitlab-ci.yml)
if [ -z "$have" ]; then
  echo "check-ci-image: no CI_BUILD_IMAGE_TAG: \"...\" line found in .gitlab-ci.yml" >&2
  exit 1
fi
if [ "$have" != "$want" ]; then
  echo "check-ci-image: ci/build-image/Dockerfile changed. Set CI_BUILD_IMAGE_TAG in .gitlab-ci.yml to \"$want\" (it is \"$have\")." >&2
  exit 1
fi
echo "check-ci-image: CI_BUILD_IMAGE_TAG matches ci/build-image/Dockerfile ($want)"
