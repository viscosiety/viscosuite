#!/bin/sh
# home-branch.sh <A.B.C>: the branch of this project that carries release line A.B, printed on stdout.
#   release/A.B   when the project has that branch (a released line)
#   main          when it has not and main's release-line.properties says visco.line=A.B (the first release of a
#                 line, tagged on main before its release branch is cut)
# Anything else exits 1 with one line on stderr. The release pipeline uses it to start the matching add-on release
# on the branch of the same name (viscoFoundry spec 2026-12-06, section 4.2).
# Reads this project's repository through the API WITHOUT a token: the project is public. Needs CI_API_V4_URL,
# CI_PROJECT_ID and curl.
set -eu
v="${1:-}"
fail() { echo "home-branch: $*" >&2; exit 1; }
ab=$(printf '%s\n' "$v" | sed -n 's/^\([0-9][0-9]*\.[0-9][0-9]*\)\.[0-9][0-9]*$/\1/p')
[ -n "$ab" ] || fail "expected A.B.C, got '$v'"
api="${CI_API_V4_URL:?}/projects/${CI_PROJECT_ID:?}/repository"

st=$(curl --silent --max-time 20 --output /dev/null --write-out '%{http_code}' "$api/branches/release%2F$ab") || st=000
case "$st" in
  200) echo "release/$ab"; exit 0 ;;
  404) ;;
  *) fail "cannot read branch release/$ab (HTTP $st)" ;;
esac

tmp=$(mktemp)
trap 'rm -f "$tmp"' EXIT
st=$(curl --silent --max-time 20 --output "$tmp" --write-out '%{http_code}' "$api/files/release-line.properties/raw?ref=main") || st=000
[ "$st" = 200 ] || fail "cannot read main's release-line.properties (HTTP $st)"
main=$(sed -n 's/^visco.line=\(.*\)$/\1/p' "$tmp" | head -1 | tr -d ' \r')
[ "$main" = "$ab" ] || fail "line $ab has no branch release/$ab and main is on line ${main:-?}; create release/$ab before tagging v$v"
echo main
