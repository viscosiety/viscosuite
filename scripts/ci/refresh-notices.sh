#!/bin/sh
# refresh-notices.sh: main's licence list. Runs in notices:main after the build and scripts/third-party-notices.sh;
# commits THIRD-PARTY-NOTICES.md to main when it changed ("[skip ci]": no pre-release for it). A main that moved
# during the build is left alone; the next nightly run tries again.
#   AUTO_RELEASE_DRY_RUN=1  commit locally, push nothing
set -eu
here=$(dirname "$0")
. "$here/lib/release.sh"

if git diff --quiet -- THIRD-PARTY-NOTICES.md; then echo "refresh-notices: the licence list is up to date"; exit 0; fi
rel_identity
git commit -q -m "Update the licence list [skip ci]" -m "Auto-release: yes" -- THIRD-PARTY-NOTICES.md
if [ "${AUTO_RELEASE_DRY_RUN:-}" = 1 ]; then echo "refresh-notices: dry run: would push the new licence list to main"; exit 0; fi
if rel_push "HEAD:refs/heads/main"; then
  echo "refresh-notices: pushed the new licence list to main"
else
  echo "refresh-notices: could not push to main (moved during the build?); the next nightly run tries again"
fi
