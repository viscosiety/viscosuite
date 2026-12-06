#!/bin/sh
# auto-release.sh: releases this release branch when a release is due (viscoFoundry
# docs/superpowers/specs/2026-12-06-viscosuite-automatic-releases-design.md). Runs in release:auto, after `test`.
#   AUTO_RELEASE=weekly     release when anything that ships changed since the line's last tag (release:dispatch sets it)
#   otherwise (a push)      release when the Frank!Framework pin changed since the last tag, or the line has no tag yet
#   NOTICES_FILE            the licence list `test` built from this commit (default viscorunner/target/THIRD-PARTY-NOTICES.md)
#   AUTO_RELEASE_DRY_RUN=1  everything except the push
#   RELEASE_DATE            the date of the changelog section (default: today, UTC)
# A release: commit "Release M.m.p" (CHANGELOG.md + THIRD-PARTY-NOTICES.md), tag vM.m.p on it, commit
# "Next snapshot M.m.(p+1)-SNAPSHOT [skip ci]", one atomic push (scripts/ci/lib/release.sh, rel_push). The tag
# pipeline publishes the release. Exit 0 = released, or nothing due (one line says which); 1 = a problem.
set -eu
here=$(dirname "$0")
. "$here/lib/release.sh"
fail() { echo "auto-release: $*" >&2; exit 1; }
say() { echo "auto-release: $*"; }

branch="${CI_COMMIT_BRANCH:-}"
line=$(rel_prop release-line.properties visco.line)
[ "$branch" = "release/$line" ] || fail "branch '$branch' is not release/$line (release-line.properties)"
version=$(rel_pom_base pom.xml)
[ -n "$version" ] || fail "pom.xml has no A.B.C-SNAPSHOT version"
mode="${AUTO_RELEASE:-push}"

if git rev-parse -q --verify "refs/tags/v$version" >/dev/null; then say "v$version exists; nothing to do"; exit 0; fi

last=$(rel_last_tag "$line")
ff=$(rel_ff_pin)
ff_last=""
reason=""
if [ -z "$last" ]; then
  reason="first release of line $line"
else
  rel_version_gt "$version" "$last" || fail "pom.xml is at $version-SNAPSHOT, which is not after v$last"
  ff_last=$(rel_ff_pin "v$last")
  if [ "$ff" != "$ff_last" ]; then
    reason="Frank!Framework $ff_last -> $ff"
  elif [ "$mode" = weekly ] && rel_has_changes "v$last" "$line"; then
    reason="changes since v$last"
  fi
fi
if [ -z "$reason" ]; then
  if [ "$mode" = weekly ]; then say "no change since v$last; nothing to release"
  else say "no Frank!Framework change since v$last; other changes wait for the weekly release"; fi
  exit 0
fi

notices="${NOTICES_FILE:-viscorunner/target/THIRD-PARTY-NOTICES.md}"
[ -f "$notices" ] || fail "no licence list at $notices; the test job builds it"

tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
: > "$tmp/short"
: > "$tmp/titles"
if [ -z "$last" ]; then
  echo "First release of ViscoSuite $line, built on Frank!Framework $ff." >> "$tmp/short"
else
  [ "$ff" = "$ff_last" ] || echo "Built on Frank!Framework $ff (was $ff_last)." >> "$tmp/short"
  if rel_has_changes "v$last" "$line" ignore-ff; then
    echo "Library updates and fixes, listed under Changed." >> "$tmp/short"
  fi
  [ -s "$tmp/short" ] || echo "Maintenance release." >> "$tmp/short"
  rel_merged_titles "v$last" > "$tmp/titles"
fi

date="${RELEASE_DATE:-$(date -u +%Y-%m-%d)}"
rel_changelog CHANGELOG.md "$version" "$date" "$tmp/short" "$tmp/titles" > "$tmp/CHANGELOG.md"
cp "$tmp/CHANGELOG.md" CHANGELOG.md
cp "$notices" THIRD-PARTY-NOTICES.md
CI_COMMIT_TAG="v$version" sh "$here/check-changelog.sh" >/dev/null || fail "the generated changelog section does not pass check-changelog.sh"

rel_identity
git add CHANGELOG.md THIRD-PARTY-NOTICES.md
git commit -q -m "Release $version" -m "$reason" -m "Auto-release: yes"
git tag -a "v$version" -m "ViscoSuite $version"

next=$(rel_next_patch "$version")
git ls-files '*pom.xml' | while IFS= read -r f; do
  sed "s|<version>$version-SNAPSHOT</version>|<version>$next-SNAPSHOT</version>|g" "$f" > "$tmp/pom" && cp "$tmp/pom" "$f"
done
[ "$(rel_pom_base pom.xml)" = "$next" ] || fail "could not move the poms to $next-SNAPSHOT"
git commit -q -am "Next snapshot $next-SNAPSHOT [skip ci]" -m "Auto-release: yes"

if [ "${AUTO_RELEASE_DRY_RUN:-}" = 1 ]; then
  say "dry run: would push $branch and v$version ($reason)"
  exit 0
fi
rel_push "HEAD:refs/heads/$branch" "refs/tags/v$version" || fail "push refused (did $branch move meanwhile?); the next run tries again"
say "released $version ($reason)"
