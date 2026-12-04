#!/bin/sh
# check-release-line.sh [properties] [pom]: the version numbers of this branch follow its release line
# (viscoFoundry docs/ops/release-numbering.md). The same file lives in viscoSuite and viscoForge.
#   release-line.properties  visco.line=M.m (this branch's line), frank.line=A.B (the Frank!Framework minor it is built on)
#   always       the pom's base version (A.B.C of A.B.C-SNAPSHOT) starts with visco.line.,
#                frankframework.version starts with frank.line.,
#                on a branch release/X.Y (or a merge request into one) visco.line is X.Y
#   on release/* and on a vA.B.C tag
#                frankframework.version is a Frank!Framework release (A.B.C), no nightly build
#   a pom with viscosuite.version (viscoForge)
#                the ViscoSuite version (SUITE_VERSION of the pipeline, else the pom's) starts with visco.line.,
#                and on a vA.B.C tag it is exactly A.B.C: both editions carry the same number
# Exit 0 = fine, 1 = a problem (one line on stderr naming the file and the value expected). Run from the repository root.
set -eu
props="${1:-release-line.properties}"
pom="${2:-pom.xml}"
fail() { echo "check-release-line: $*" >&2; exit 1; }
[ -f "$props" ] || fail "$props not found"
[ -f "$pom" ] || fail "$pom not found"

prop() { sed -n "s/^$1=\(.*\)\$/\1/p" "$props" | head -1 | tr -d ' \r'; }
line=$(prop visco.line)
frank=$(prop frank.line)
printf '%s\n' "$line" | grep -Eq '^[0-9]+\.[0-9]+$' || fail "$props: visco.line must be M.m, got '$line'"
printf '%s\n' "$frank" | grep -Eq '^[0-9]+\.[0-9]+$' || fail "$props: frank.line must be A.B, got '$frank'"

pomprop() { awk -F'[<>]' -v k="$1" '$2 == k { print $3; exit }' "$pom"; }
base=$(sed -n 's/.*<version>\([0-9][0-9.]*\)-SNAPSHOT<\/version>.*/\1/p' "$pom" | head -1)
[ -n "$base" ] || fail "$pom has no A.B.C-SNAPSHOT version"
case "$base" in
  "$line".*) ;;
  *) fail "$pom: version ${base}-SNAPSHOT is not on line $line ($props); expected $line.<patch>-SNAPSHOT" ;;
esac

ff=$(pomprop frankframework.version)
[ -n "$ff" ] || fail "$pom has no frankframework.version"
case "$ff" in
  "$frank".*) ;;
  *) fail "$pom: frankframework.version $ff is not on Frank!Framework $frank ($props); expected $frank.<patch>" ;;
esac

branch="${CI_COMMIT_BRANCH:-${CI_MERGE_REQUEST_TARGET_BRANCH_NAME:-}}"
tag=$(printf '%s' "${CI_COMMIT_TAG:-}" | sed -n 's/^v\([0-9][0-9]*\.[0-9][0-9]*\.[0-9][0-9]*\)$/\1/p')
strict=""
case "$branch" in
  release/*)
    want="${branch#release/}"
    [ "$want" = "$line" ] || fail "$props: visco.line is $line, but this is branch $branch; expected visco.line=$want"
    strict=1
    ;;
esac
[ -z "$tag" ] || strict=1
if [ -n "$strict" ]; then
  printf '%s\n' "$ff" | grep -Eq '^[0-9]+\.[0-9]+\.[0-9]+$' \
    || fail "$pom: frankframework.version $ff is not a Frank!Framework release; a release branch and a release tag build on a released Frank!Framework (A.B.C)"
fi
if [ -n "$tag" ]; then
  case "$tag" in
    "$line".*) ;;
    *) fail "tag ${CI_COMMIT_TAG} is not on line $line ($props)" ;;
  esac
fi

suite_pom=$(pomprop viscosuite.version)
if [ -n "$suite_pom" ]; then
  suite="${SUITE_VERSION:-$suite_pom}"
  case "$suite" in
    "$line".*) ;;
    *) fail "the ViscoSuite version $suite is not on line $line ($props); expected $line.<patch> or $line.0-<pipeline>" ;;
  esac
  if [ -n "$tag" ] && [ "$suite" != "$tag" ]; then
    fail "$pom: viscosuite.version is $suite, but tag ${CI_COMMIT_TAG} releases $tag; both editions carry the same number"
  fi
fi
echo "check-release-line: line $line on Frank!Framework $frank ($ff)"
