#!/bin/sh
# dispatch-releases.sh: the weekly releases. Starts a pipeline with AUTO_RELEASE=weekly on each supported release
# branch (the two newest lines from 2.0 up); there release:auto runs after `test` and releases when the branch changed.
#   DISPATCH_BRANCHES_FILE  read the branch names from this file instead of the API (tests)
#   AUTO_RELEASE_DRY_RUN=1  passed on: the branch pipelines release nothing, they say what they would do
set -eu
here=$(dirname "$0")
. "$here/lib/release.sh"

if [ -n "${DISPATCH_BRANCHES_FILE:-}" ]; then
  branches=$(cat "$DISPATCH_BRANCHES_FILE")
else
  resp=$(rel_api GET "/repository/branches?search=%5Erelease%2F&per_page=100")
  branches=$(printf '%s' "$resp" | jq -r '.[].name')
fi
lines=$(printf '%s\n' "$branches" | rel_supported_lines)
[ -n "$lines" ] || { echo "dispatch-releases: no release branch from 2.0 up"; exit 0; }
for l in $lines; do
  if [ "${AUTO_RELEASE_DRY_RUN:-}" = 1 ]; then
    vars='[{"key":"AUTO_RELEASE","value":"weekly"},{"key":"AUTO_RELEASE_DRY_RUN","value":"1"}]'
  else
    vars='[{"key":"AUTO_RELEASE","value":"weekly"}]'
  fi
  # GitLab answers with the whole pipeline: the log gets its number only
  out=$(rel_api POST "/pipeline" "{\"ref\":\"release/$l\",\"variables\":$vars}")
  case "$out" in
    "would "*) echo "$out"; echo "dispatch-releases: started the weekly release pipeline of release/$l" ;;
    *) echo "dispatch-releases: started the weekly release pipeline of release/$l (pipeline $(printf '%s' "$out" | jq -r '.id // "number unknown"'))" ;;
  esac
done
