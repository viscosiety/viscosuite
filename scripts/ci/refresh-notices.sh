#!/bin/sh
# refresh-notices.sh: main's licence list. Runs in notices:push, after notices:main built the list from main
# (scripts/third-party-notices.sh) and kept it as its artifact; copies that list over THIRD-PARTY-NOTICES.md and
# commits it to main when it changed ("[skip ci]": no pre-release for it).
#   NOTICES_FILE            the built list (default viscorunner/target/THIRD-PARTY-NOTICES.md)
#   AUTO_RELEASE_DRY_RUN=1  commit locally, push nothing
# A refused push: when main moved during the build, it is left alone and the next nightly run tries again (exit 0);
# when main did not move, the push was refused for another reason, most likely the token (exit 1).
set -eu
here=$(dirname "$0")
. "$here/lib/release.sh"

notices="${NOTICES_FILE:-viscorunner/target/THIRD-PARTY-NOTICES.md}"
[ -f "$notices" ] || { echo "refresh-notices: no licence list at $notices; notices:main builds it" >&2; exit 1; }
cp "$notices" THIRD-PARTY-NOTICES.md
if git diff --quiet -- THIRD-PARTY-NOTICES.md; then echo "refresh-notices: the licence list is up to date"; exit 0; fi
built=$(git rev-parse HEAD)
rel_identity
git commit -q -m "Update the licence list [skip ci]" -m "Auto-release: yes" -- THIRD-PARTY-NOTICES.md
if [ "${AUTO_RELEASE_DRY_RUN:-}" = 1 ]; then echo "refresh-notices: dry run: would push the new licence list to main"; exit 0; fi
if rel_push "HEAD:refs/heads/main"; then
  echo "refresh-notices: pushed the new licence list to main"
  exit 0
fi
remote=$(rel_remote)
heads=$(git ls-remote "$remote" refs/heads/main) \
  || { echo "refresh-notices: push refused, and main could not be read on $remote" >&2; exit 1; }
if [ "$(printf '%s' "$heads" | cut -f1)" = "$built" ]; then
  echo "refresh-notices: push refused and main did not move: check the token" >&2
  exit 1
fi
echo "refresh-notices: could not push to main (it moved during the build); the next nightly run tries again"
