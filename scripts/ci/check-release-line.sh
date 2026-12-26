#!/bin/sh
# check-release-line.sh [properties] [pom]: the version numbers of this branch follow its release line
# (viscoFoundry docs/ops/release-numbering.md). The same file lives in viscoSuite and viscoForge: change both.
#   release-line.properties  visco.line=M.m (this branch's line), frank.line=A.B (the Frank!Framework minor it is built on)
#   always       the pom's base version (A.B.C of A.B.C-SNAPSHOT) starts with visco.line.,
#                frankframework.version starts with frank.line.: every pom.xml under the repository root (the
#                directory of the given pom; target/, node_modules/, .git/ and .m2/ skipped) that sets it to a
#                literal value must use the same value (a value starting with ${ is a reference and is skipped),
#                on a branch release/X.Y (or a merge request into one) visco.line is X.Y
#   release tags vA.B.C everywhere; vA.B.C.R (R >= 2, an add-on-only revision) only in a project whose pom sets
#                viscosuite.version (an add-on such as viscoForge). The tag starts with visco.line.
#   on release/* and on a release tag
#                frankframework.version is a Frank!Framework release (A.B.C), or exactly the one build that
#                release-line.properties names (frank.build=A.B.C-<yyyyMMdd>.<sha9>, our own build of a commit of
#                upstream's release branch): fixes that have no upstream release yet. Any other build is refused.
#                When upstream releases A.B.C, move to it by hand and remove frank.build: Maven orders the build
#                AFTER A.B.C, so Renovate does not propose it.
#   a pom with viscosuite.version (an add-on)
#                the ViscoSuite version (SUITE_VERSION of the pipeline, else the pom's) starts with visco.line.;
#                on a release tag the pom's value is not compared (it is the pin of other builds), but
#                SUITE_VERSION, when the pipeline sets it, is the tag's A.B.C
#                vA.B.C    the add-on's release list A.B.C is already published in its own package registry (only
#                          ViscoSuite's tag makes it; a hand-made three-part tag is refused)
#                vA.B.C.R  ViscoSuite A.B.C is published (its public registry, no token), the git tag vA.B.C exists,
#                          and R is exactly one more than the highest revision tag vA.B.C.<n> other than this one
#                          (revision 1 is the plain vA.B.C). Counted from git tags, not from the add-on's registry,
#                          whose package clean-up deletes old releases. The job must fetch tags
#                          (GIT_FETCH_EXTRA_FLAGS: --prune --quiet --tags, or GIT_DEPTH: "0").
# Registry reads (an add-on's release tags only): ViscoSuite's packages without a token at $VISCOSUITE_PACKAGES
# (default: the public viscosuite project's Maven registry); the add-on's own at $CI_API_V4_URL/projects/$CI_PROJECT_ID
# with $CI_JOB_TOKEN, through a 0600 curl config (never on a command line, never sent to ViscoSuite's registry).
# The release list is $ADDON_RELEASE_PACKAGE (group/artifact) version <v>, file <artifact>-<v>.json. "Published" =
# that file answers 200 or a redirect (redirects are not followed). Any other answer stops the check.
# Exit 0 = fine, 1 = a problem (one line on stderr naming the file and the value expected). Run from the repository root.
set -eu
props="${1:-release-line.properties}"
pom="${2:-pom.xml}"
fail() { echo "check-release-line: $*" >&2; exit 1; }

# http_status <url> [job token]: the status of one GET without following redirects; 000 when nothing answered.
http_status() {
  if [ -n "${2:-}" ]; then
    _cfg=$(mktemp) || fail "cannot create a temp file"
    chmod 600 "$_cfg"
    printf 'header = "JOB-TOKEN: %s"\n' "$2" > "$_cfg"
    _st=$(curl --silent --max-time 20 --output /dev/null --write-out '%{http_code}' --config "$_cfg" "$1") || _st=000
    rm -f "$_cfg"
  else
    _st=$(curl --silent --max-time 20 --output /dev/null --write-out '%{http_code}' "$1") || _st=000
  fi
  printf '%s\n' "$_st"
}

# is_published <url> <job token or empty> <what>: 0 published, 1 not published; stops on any other answer.
is_published() {
  _st=$(http_status "$1" "$2")
  case "$_st" in
    200|301|302|303|307|308) return 0 ;;
    404) return 1 ;;
    *) fail "cannot read $3 (HTTP $_st for $1)" ;;
  esac
}

suite_release_url() { # <version>
  _base="${VISCOSUITE_PACKAGES:-https://git.viscosiety.com/api/v4/projects/public-applications%2Fviscosuite/packages/maven}"
  printf '%s/com/visco/viscosuite-release/%s/viscosuite-release-%s.json\n' "$_base" "$1" "$1"
}

add_on_url() { # <version>
  printf '%s/projects/%s/packages/maven/%s/%s/%s-%s.json\n' \
    "$CI_API_V4_URL" "$CI_PROJECT_ID" "$ADDON_RELEASE_PACKAGE" "$1" "${ADDON_RELEASE_PACKAGE##*/}" "$1"
}

add_on_env() {
  [ -n "${ADDON_RELEASE_PACKAGE:-}" ] \
    || fail "ADDON_RELEASE_PACKAGE is not set; an add-on's tag pipeline names its release list package (group/artifact)"
  case "$ADDON_RELEASE_PACKAGE" in */?*) ;; *) fail "ADDON_RELEASE_PACKAGE is group/artifact, got '$ADDON_RELEASE_PACKAGE'" ;; esac
  [ -n "${CI_API_V4_URL:-}" ] && [ -n "${CI_PROJECT_ID:-}" ] && [ -n "${CI_JOB_TOKEN:-}" ] \
    || fail "an add-on's release tag is checked in CI only (CI_API_V4_URL, CI_PROJECT_ID and CI_JOB_TOKEN are needed)"
}

# check_add_on_release: a three-part add-on tag exists only after its release was published from ViscoSuite's tag.
# an add-on's three-part tag job (the only job of that tag's pipeline) runs this path.
check_add_on_release() {
  add_on_env
  is_published "$(add_on_url "$tag")" "$CI_JOB_TOKEN" "this project's package registry" \
    || fail "ViscoForge $tag is made by ViscoSuite's tag; for a ViscoForge-only fix tag v$tag.2"
}

# check_revision: vA.B.C.R builds on the published ViscoSuite A.B.C and follows the highest revision tag of A.B.C.
check_revision() {
  case "$rev" in
    0*) fail "tag $raw_tag: a revision is a number from 2 up, without a leading zero" ;;
    ??????*) fail "tag $raw_tag: revision $rev is too large; a revision is a number from 2 to 99999" ;;
    1) fail "tag $raw_tag: revision 1 is the plain v$tag, made by ViscoSuite's tag; the first ViscoForge-only fix is v$tag.2" ;;
  esac
  is_published "$(suite_release_url "$tag")" "" "ViscoSuite's package registry" \
    || fail "tag $raw_tag: ViscoSuite $tag is not published; a revision builds on a published ViscoSuite release"
  _tags=$(git tag -l "v$tag" "v$tag.*" 2>/dev/null) || fail "cannot read the tags of this repository (git tag -l)"
  printf '%s\n' "$_tags" | grep -qx "v$tag" \
    || fail "tag $raw_tag: there is no tag v$tag (ViscoSuite's tag v$tag makes it; a revision comes after it). If it exists, this job did not fetch tags: set GIT_FETCH_EXTRA_FLAGS to --prune --quiet --tags"
  newest=1
  for _t in $_tags; do
    _r=${_t#v$tag.}
    case "$_r" in ''|*[!0-9]*|0*|??????*) continue ;; esac
    [ "$_t" != "$raw_tag" ] || continue
    if [ "$_r" -gt "$newest" ]; then newest="$_r"; fi
  done
  next=$((newest + 1))
  if [ "$rev" -lt "$next" ]; then
    fail "tag $raw_tag: tag v$tag.$newest already exists; the next revision is v$tag.$next"
  fi
  if [ "$rev" -ne "$next" ]; then
    if [ "$newest" -eq 1 ]; then newest_name="v$tag"; else newest_name="v$tag.$newest"; fi
    fail "tag $raw_tag skips a revision: the highest existing tag is $newest_name; the next revision is v$tag.$next"
  fi
}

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
raw_tag="${CI_COMMIT_TAG:-}"
# tag = A.B.C of vA.B.C or vA.B.C.R; rev = R of a four-part tag. Any other tag is not a release tag.
tag=$(printf '%s' "$raw_tag" | sed -n 's/^v\([0-9][0-9]*\.[0-9][0-9]*\.[0-9][0-9]*\)\(\.[0-9][0-9]*\)\{0,1\}$/\1/p')
rev=$(printf '%s' "$raw_tag" | sed -n 's/^v[0-9][0-9]*\.[0-9][0-9]*\.[0-9][0-9]*\.\([0-9][0-9]*\)$/\1/p')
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
  build=$(prop frank.build)
  if [ -n "$build" ]; then
    printf '%s\n' "$build" | grep -Eq '^[0-9]+\.[0-9]+\.[0-9]+-[0-9]{8}\.[0-9a-f]{9}$' \
      || fail "$props: frank.build must be A.B.C-<yyyyMMdd>.<sha9>, got '$build'"
    [ "$ff" = "$build" ] \
      || fail "$fffile: frankframework.version is $ff, but $props names frank.build=$build; use that build, or remove frank.build"
  fi
  [ -n "$build" ] || printf '%s\n' "$ff" | grep -Eq '^[0-9]+\.[0-9]+\.[0-9]+$' \
    || fail "$fffile: frankframework.version $ff is not a Frank!Framework release; a release branch and a release tag build on a released Frank!Framework (A.B.C)"
fi
if [ -n "$tag" ]; then
  case "$tag" in
    "$line".*) ;;
    *) fail "tag $raw_tag is not on line $line ($props)" ;;
  esac
fi

suite_pom=$(pomprop viscosuite.version)
if [ -z "$suite_pom" ]; then
  [ -z "$rev" ] || fail "tag $raw_tag has four parts; a ViscoSuite release is tagged vA.B.C (vA.B.C.R is an add-on's revision)"
else
  suite="${SUITE_VERSION:-$suite_pom}"
  case "$suite" in
    "$line".*) ;;
    *) fail "the ViscoSuite version $suite is not on line $line ($props); expected $line.<patch> or $line.0-<pipeline>" ;;
  esac
  if [ -n "$tag" ]; then
    if [ -n "${SUITE_VERSION:-}" ] && [ "$SUITE_VERSION" != "$tag" ]; then
      fail "the ViscoSuite version of this pipeline is $SUITE_VERSION, but tag $raw_tag builds on ViscoSuite $tag"
    fi
    if [ -n "$rev" ]; then check_revision; else check_add_on_release; fi
  fi
fi
echo "check-release-line: line $line on Frank!Framework $frank ($ff)"
