#!/bin/sh
# new-line.sh: the next release line. Runs on main (release:new-line, nightly and weekly schedules).
# When our F!F copy has a release of the Frank!Framework minor main is built for (release-line.properties frank.line):
#   1. cut release/<visco.line> from main on the newest release of that minor and push it; its pipeline makes the
#      line's first release (auto-release.sh, push mode);
#   2. propose main's move to the next line as a merge request (branch auto/next-line-<line>): release-line.properties,
#      the poms' -SNAPSHOT version, the newest F!F master build of the next minor, [Unreleased] moved under the
#      released version. A person merges it: it moves the bleeding edge onto new F!F code.
# Each step is skipped when its branch exists on the remote; a local branch of that name (left by an earlier run whose
# push was refused) is replaced. The proposal's branch is pushed with ci.skip: its merge request pipeline runs when a
# person starts it. Its merge request is opened only when that branch never had one: a merge request a person closed
# is not opened again. Env: FF_VERSIONS_FILE (tests), NEW_LINE_MRS_FILE (the branch's merge requests, any state, as
# JSON; tests), NEW_LINE_DRY_RUN=1 (no push, no merge request), RELEASE_PUSH_URL / RELEASE_API_DRY_RUN (tests).
set -eu
[ "${AUTO_RELEASE_DRY_RUN:-}" != 1 ] || NEW_LINE_DRY_RUN=1
here=$(dirname "$0")
. "$here/lib/release.sh"
fail() { echo "new-line: $*" >&2; exit 1; }
say() { echo "new-line: $*"; }

line=$(rel_prop release-line.properties visco.line)
frank=$(rel_prop release-line.properties frank.line)
versions=$(rel_ff_versions) || fail "could not read the Frank!Framework versions of our F!F copy"
esc=$(printf '%s' "$frank" | sed 's/\./\\./g')
release=$(printf '%s\n' "$versions" | grep -E "^$esc\.[0-9]+\$" | rel_sort_versions | tail -1 || true)
if [ -z "$release" ]; then say "no Frank!Framework $frank release yet; main stays the bleeding edge of line $line"; exit 0; fi

rel_identity
start=$(git rev-parse HEAD)
remote=$(rel_remote)
exists() {
  found=$(git ls-remote --heads "$remote" "$1") || fail "could not read the branches of $remote"
  [ -n "$found" ]
}
# push <branch> [push options]
push() {
  if [ "${NEW_LINE_DRY_RUN:-}" = 1 ]; then say "dry run: would push $1"; return; fi
  REL_PUSH_OPTIONS="${2:-}"
  rel_push "HEAD:refs/heads/$1" || fail "could not push $1"
  REL_PUSH_OPTIONS=""
}

[ "$(rel_pom_base pom.xml)" = "$line.0" ] || fail "main's poms are not at $line.0-SNAPSHOT"

# 1. the release line
if exists "release/$line"; then
  say "release/$line exists already"
else
  git checkout -q -B "release/$line" "$start"
  rel_set_ff "$release"
  # main may be on that release already (moved by hand): then nothing changes, and the commit only marks the start
  git commit -q --allow-empty -am "Start release line $line on Frank!Framework $release" -m "Auto-release: yes"
  CI_COMMIT_BRANCH="release/$line" sh "$here/check-release-line.sh" >/dev/null || fail "release/$line does not pass check-release-line.sh"
  push "release/$line"
  say "started release/$line on Frank!Framework $release; its pipeline makes release $line.0"
fi

# 2. main's next line
next_ff=$(printf '%s\n' "$versions" | rel_next_minor_build "$frank")
if [ -z "$next_ff" ]; then say "no master build of the Frank!Framework minor after $frank yet; main's move waits"; exit 0; fi
next_frank=$(echo "$next_ff" | awk -F. '{ print $1 "." $2 }')
next=$(rel_next_line "$line" "$frank" "$next_frank")
mr="auto/next-line-$next"
title="Move main to line $next (Frank!Framework $next_ff)"
body="Release line $line started on Frank!Framework $release (branch release/$line). This moves main, the bleeding edge, to line $next on the newest Frank!Framework $next_frank master build. Made by scripts/ci/new-line.sh. Its push skipped CI: run the merge request pipeline (Pipelines, Run pipeline) and check it before merging."
open_mr() {
  json=$(jq -n --arg s "$mr" --arg b "$body" --arg t "$title" '{source_branch: $s, target_branch: "main", title: $t, description: $b, remove_source_branch: true}')
  if [ "${NEW_LINE_DRY_RUN:-}" = 1 ]; then say "dry run: would open a merge request: $title"; exit 0; fi
  rel_api POST "/merge_requests" "$json" || fail "could not open the merge request for $mr"
  say "opened a merge request: $title"
}
if exists "$mr"; then
  # the branch may be there while its merge request failed to open: look, and open it when the branch never had one.
  # state=all: a merge request a person closed counts, so it is not opened again every night.
  if [ -n "${NEW_LINE_MRS_FILE:-}" ]; then mrs=$(cat "$NEW_LINE_MRS_FILE") || fail "could not read $NEW_LINE_MRS_FILE"
  else mrs=$(rel_api GET "/merge_requests?source_branch=$mr&state=all") || fail "could not list the merge requests of $mr"; fi
  count=$(printf '%s' "$mrs" | jq 'length') || fail "could not read the merge requests of $mr"
  if [ "$count" -gt 0 ]; then say "$mr exists already (it has a merge request, open or closed)"; exit 0; fi
  say "$mr exists already, without a merge request"
  open_mr
  exit 0
fi
git checkout -q -B "$mr" "$start"
# the two values change; comment lines of release-line.properties stay
awk -v l="$next" -v fr="$next_frank" '/^visco\.line=/ { print "visco.line=" l; next } /^frank\.line=/ { print "frank.line=" fr; next } { print }' \
  release-line.properties > release-line.properties.new && cat release-line.properties.new > release-line.properties && rm -f release-line.properties.new
rel_set_version "$line.0-SNAPSHOT" "$next.0-SNAPSHOT"
rel_set_ff "$next_ff"
rel_changelog_on_branch CHANGELOG.md "$line.0" > CHANGELOG.md.new && cat CHANGELOG.md.new > CHANGELOG.md && rm -f CHANGELOG.md.new
git commit -q -am "Move main to line $next (Frank!Framework $next_ff)" -m "Auto-release: yes"
CI_COMMIT_BRANCH=main sh "$here/check-release-line.sh" >/dev/null || fail "$mr does not pass check-release-line.sh"
sh "$here/check-changelog.sh" >/dev/null || fail "$mr does not pass check-changelog.sh"
push "$mr" ci.skip
open_mr
