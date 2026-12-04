#!/bin/sh
# check-release-line.sh [properties] [pom]: the version numbers of this branch follow its release line
# (viscoFoundry docs/ops/release-numbering.md). The same file lives in viscoSuite and viscoForge.
#   release-line.properties  visco.line=M.m (this branch's line), frank.line=A.B (the Frank!Framework minor it is built on)
#   always       the pom's base version (A.B.C of A.B.C-SNAPSHOT) starts with visco.line.,
#                frankframework.version starts with frank.line.: every pom.xml under the repository root (the
#                directory of the given pom; target/, node_modules/, .git/ and .m2/ skipped) that sets it to a
#                literal value must use the same value (a value starting with ${ is a reference and is skipped),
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

# Every pom of the repository: the given one first, then the others in path order. A module pom can set its own
# frankframework.version (viscoSuite's root pom is an aggregator; viscolink and packs/health decide the build).
root=$(dirname "$pom")
tab=$(printf '\t')
ffs=$( { printf '%s\n' "$pom"
  find "$root" \( -name target -o -name node_modules -o -name .git -o -name .m2 \) -prune -o -name pom.xml -type f -print \
    | sort | while IFS= read -r f; do [ "$f" = "$root/$(basename "$pom")" ] || printf '%s\n' "$f"; done
} | while IFS= read -r f; do
  awk -F'[<>]' -v f="$f" -v t="$tab" '$2 == "frankframework.version" && $3 !~ /^\$\{/ { print f t $3 }' "$f"
done )
[ -n "$ffs" ] || fail "no pom.xml under $root sets frankframework.version"
fffile=$(printf '%s\n' "$ffs" | awk -F"$tab" 'NR == 1 { print $1 }')
ff=$(printf '%s\n' "$ffs" | awk -F"$tab" 'NR == 1 { print $2 }')
other=$(printf '%s\n' "$ffs" | awk -F"$tab" -v v="$ff" '$2 != v { print $1 " has " $2; exit }')
[ -z "$other" ] || fail "frankframework.version differs: $fffile has $ff, $other; every pom must build on the same Frank!Framework"
case "$ff" in
  "$frank".*) ;;
  *) fail "$fffile: frankframework.version $ff is not on Frank!Framework $frank ($props); expected $frank.<patch>" ;;
esac

branch="${CI_COMMIT_BRANCH:-${CI_MERGE_REQUEST_TARGET_BRANCH_NAME:-}}"
tag=$(printf '%s' "${CI_COMMIT_TAG:-}" | sed -n 's/^v\([0-9][0-9]*\.[0-9][0-9]*\.[0-9][0-9]*\)$/\1/p')
strict=""
# Only a branch exactly release/<digits>.<digits> is a release line; release/2.0.0-prep or release/foo is ordinary.
case "$branch" in
  release/*)
    want="${branch#release/}"
    if printf '%s\n' "$want" | grep -Eq '^[0-9]+\.[0-9]+$'; then
      [ "$want" = "$line" ] || fail "$props: visco.line is $line, but this is branch $branch; expected visco.line=$want"
      strict=1
    fi
    ;;
esac
[ -z "$tag" ] || strict=1
if [ -n "$strict" ]; then
  printf '%s\n' "$ff" | grep -Eq '^[0-9]+\.[0-9]+\.[0-9]+$' \
    || fail "$fffile: frankframework.version $ff is not a Frank!Framework release; a release branch and a release tag build on a released Frank!Framework (A.B.C)"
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
