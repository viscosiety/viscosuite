# scripts/ci/lib/release.sh: helpers of the automatic releases, sourced by auto-release.sh, dispatch-releases.sh,
# new-line.sh and refresh-notices.sh. Design: viscoFoundry docs/superpowers/specs/2026-12-06-viscosuite-automatic-releases-design.md.
# POSIX sh; needs git (and curl for rel_api). Every function runs from the repository root.

# rel_prop <file> <key>: the value of key=value in a properties file
rel_prop() { sed -n "s/^$2=\(.*\)\$/\1/p" "$1" | head -1 | tr -d ' \r'; }

# rel_pom_base <pom>: A.B.C of the first <version>A.B.C-SNAPSHOT</version>
rel_pom_base() { sed -n 's/.*<version>\([0-9][0-9.]*\)-SNAPSHOT<\/version>.*/\1/p' "$1" | head -1; }

# rel_ff_pin [ref]: frankframework.version of the root pom.xml, in the working tree or at ref
rel_ff_pin() {
  if [ -n "${1:-}" ]; then git show "$1:pom.xml"; else cat pom.xml; fi \
    | awk -F'[<>]' '$2 == "frankframework.version" { print $3; exit }'
}

# rel_sort_versions: sorts A.B.C lines on stdin numerically
rel_sort_versions() { sort -t. -k1,1n -k2,2n -k3,3n; }

# rel_last_tag <line>: the newest A.B.C on this line with a tag vA.B.C reachable from HEAD; empty when none
rel_last_tag() {
  git tag --merged HEAD --list "v$1.*" | sed -n 's/^v\([0-9][0-9]*\.[0-9][0-9]*\.[0-9][0-9]*\)$/\1/p' \
    | rel_sort_versions | tail -1
}

# rel_next_patch <A.B.C>: A.B.(C+1)
rel_next_patch() { echo "$1" | awk -F. '{ print $1 "." $2 "." $3 + 1 }'; }

# rel_version_gt <a> <b>: exit 0 when A.B.C a is after b
rel_version_gt() {
  [ "$1" != "$2" ] && [ "$(printf '%s\n%s\n' "$1" "$2" | rel_sort_versions | tail -1)" = "$1" ]
}

# rel_has_changes <last> <version> [ignore-ff]: exit 0 when something that ships changed since tag v<last>, HEAD's poms
# being at <version>-SNAPSHOT. Not counted: the release bookkeeping (CHANGELOG.md, THIRD-PARTY-NOTICES.md, and exactly the
# project version lines of the tag and HEAD: <version>last-SNAPSHOT</version>, <version>last</version> and
# <version>version-SNAPSHOT</version>; a dependency version that happens to start with the line still counts) and what
# does not ship (.gitlab-ci.yml, renovate.json, scripts/, docs/, *.md, tests).
# With ignore-ff the Frank!Framework and Ladybug version lines do not count either.
rel_has_changes() {
  other=$(git diff --name-only "v$1" HEAD -- . \
      ':(exclude).gitlab-ci.yml' ':(exclude)renovate.json' ':(exclude)scripts/*' ':(exclude)docs/*' \
      ':(exclude)*.md' ':(exclude)*/src/test/*' \
    | grep -v 'pom\.xml$' || true)
  [ -z "$other" ] || return 0
  last_esc=$(printf '%s' "$1" | sed 's/\./\\./g')
  version_esc=$(printf '%s' "$2" | sed 's/\./\\./g')
  lines=$(git diff -U0 "v$1" HEAD -- '*pom.xml' | grep -E '^[-+]' | grep -vE '^(\+\+\+|---)' \
    | grep -vE "^[-+][[:space:]]*<version>($last_esc(-SNAPSHOT)?|$version_esc-SNAPSHOT)</version>[[:space:]]*\$" || true)
  if [ "${3:-}" = ignore-ff ]; then
    lines=$(printf '%s\n' "$lines" | grep -vE '<(frankframework|ladybug)\.version>' || true)
  fi
  [ -n "$lines" ]
}

# rel_merged_titles <tag>: the title of each merge request merged into this branch since tag, oldest first
# (GitLab's merge commit has the title as the first line of its body).
# A fast-forward merge has no merge commit and is not listed (this project merges with merge commits).
rel_merged_titles() {
  git log --first-parent --merges --reverse --format='%H' "$1..HEAD" | while read -r c; do
    git log -1 --format=%b "$c" | sed -n '/[^[:space:]]/{p;q;}'
  done
}

# rel_changelog <file> <version> <date> <short-file> <titles-file>: the changelog with [Unreleased] moved into
# "## [version] — date", on stdout. Text a person wrote under [Unreleased] is kept; when it has no "### In short",
# the lines of short-file become that section above it; when it has no "### Changed", the titles become one.
rel_changelog() {
  awk -v v="$2" -v d="$3" -v sf="$4" -v tf="$5" '
    function section(   i, s, line, has_short, has_changed, first) {
      while (n > 0 && hand[n] ~ /^[[:space:]]*$/) n--
      s = 1; while (s <= n && hand[s] ~ /^[[:space:]]*$/) s++
      for (i = s; i <= n; i++) {
        if (hand[i] ~ /^### In short[[:space:]]*$/) has_short = 1
        if (hand[i] ~ /^### Changed[[:space:]]*$/) has_changed = 1
      }
      print "## [Unreleased]"; print ""
      print "## [" v "] — " d; print ""
      if (!has_short) {
        print "### In short"
        while ((getline line < sf) > 0) print line
        close(sf)
        if (s <= n) print ""
      }
      for (i = s; i <= n; i++) print hand[i]
      if (!has_changed) {
        first = 1
        while ((getline line < tf) > 0) {
          if (line == "") continue
          if (first) { print ""; print "### Changed"; first = 0 }
          print "- " line
        }
        close(tf)
      }
      print ""
    }
    state == 0 && /^## \[Unreleased\]/ { state = 1; next }
    state == 1 && /^## / { section(); state = 2 }
    state == 1 { hand[++n] = $0; next }
    { print }
    END {
      if (state == 1) section()
      if (state == 0) { print "rel_changelog: no ## [Unreleased] section in the changelog" > "/dev/stderr"; exit 1 }
    }
  ' "$1"
}

# rel_identity: the author and committer of the jobs' commits and tags
rel_identity() {
  GIT_AUTHOR_NAME="ViscoSuite release"; GIT_AUTHOR_EMAIL="noreply@viscosiety.com"
  GIT_COMMITTER_NAME="$GIT_AUTHOR_NAME"; GIT_COMMITTER_EMAIL="$GIT_AUTHOR_EMAIL"
  export GIT_AUTHOR_NAME GIT_AUTHOR_EMAIL GIT_COMMITTER_NAME GIT_COMMITTER_EMAIL
}

# rel_remote: where the jobs push and look: RELEASE_PUSH_URL (tests), else origin (the job's own checkout)
rel_remote() { printf '%s\n' "${RELEASE_PUSH_URL:-origin}"; }

# rel_push_url: this project's https address with the user oauth2 and no password, built from CI_SERVER_URL (which
# carries the scheme and any port)
rel_push_url() { printf '%s\n' "${CI_SERVER_URL%%://*}://oauth2@${CI_SERVER_URL#*://}/${CI_PROJECT_PATH}.git"; }

# rel_push <refspec>...: one atomic push: to RELEASE_PUSH_URL (tests), else to this project as the release token.
# The token reaches git through GIT_ASKPASS, never through the URL or the command line; no credential helper and no
# prompt. credential.interactive=true: the runner's checkout sets it to never, and git then skips GIT_ASKPASS too
# ("fatal: unable to get password from user"). REL_PUSH_OPTIONS: push options, separated by spaces (each becomes
# -o <option>, e.g. ci.skip).
rel_push() {
  opts=""
  for o in ${REL_PUSH_OPTIONS:-}; do opts="$opts -o $o"; done
  if [ -n "${RELEASE_PUSH_URL:-}" ]; then git push -q --atomic $opts "$RELEASE_PUSH_URL" "$@"; return; fi
  if [ -z "${SUITE_RELEASE_TOKEN:-}" ]; then
    echo "SUITE_RELEASE_TOKEN is not set (scoped to the environment automatic-release, protected: only the release jobs on protected branches get it)" >&2
    return 1
  fi
  ask=$(mktemp)
  # git may ask for the user name too (seen with git 2.43: after the first refusal it forgets the one in the URL)
  printf '#!/bin/sh\ncase "$1" in Username*) echo oauth2 ;; *) printf "%%s\\n" "$SUITE_RELEASE_TOKEN" ;; esac\n' > "$ask"
  chmod 700 "$ask"
  if GIT_TERMINAL_PROMPT=0 GIT_ASKPASS="$ask" git -c credential.helper= -c credential.interactive=true push -q --atomic $opts "$(rel_push_url)" "$@"; then rc=0; else rc=$?; fi
  rm -f "$ask"
  return $rc
}

# rel_api <method> <path> [json]: the GitLab API of this project as the release token (path starts with /).
# RELEASE_API_DRY_RUN=1 prints "would <method> <path> <json>" instead.
rel_api() {
  if [ "${RELEASE_API_DRY_RUN:-}" = 1 ]; then echo "would $1 $2 ${3:-}"; return 0; fi
  if [ -z "${SUITE_RELEASE_TOKEN:-}" ]; then
    echo "SUITE_RELEASE_TOKEN is not set (scoped to the environment automatic-release, protected: only the release jobs on protected branches get it)" >&2
    return 1
  fi
  if [ -n "${3:-}" ]; then
    curl -fsS --request "$1" --header "PRIVATE-TOKEN: $SUITE_RELEASE_TOKEN" --header "Content-Type: application/json" \
      --data "$3" "${CI_API_V4_URL}/projects/${CI_PROJECT_ID}$2"
  else
    curl -fsS --request "$1" --header "PRIVATE-TOKEN: $SUITE_RELEASE_TOKEN" "${CI_API_V4_URL}/projects/${CI_PROJECT_ID}$2"
  fi
}

# rel_supported_lines: release branch names on stdin -> the two newest lines M.m, oldest first.
# Line 2.0 (December 2026) and everything before it are out of support: nothing is released there any more.
# Exactly release/<digits>.<digits>; release/2.0.0-prep and other names are not lines.
rel_supported_lines() {
  sed -n 's#^release/\([0-9][0-9]*\.[0-9][0-9]*\)$#\1#p' | awk -F. '$1 > 2 || ($1 == 2 && $2 >= 1)' | sort -t. -k1,1n -k2,2n | tail -2
}

# rel_ff_versions: every published Frank!Framework version of our F!F copy, one per line (FF_VERSIONS_FILE in tests).
# The copy's registry is public: no token. Reads page after page (the mirror publishes a build for every upstream
# day, so one page does not reach back to the last minor release); a failed request fails the function.
rel_ff_versions() {
  if [ -n "${FF_VERSIONS_FILE:-}" ]; then cat "$FF_VERSIONS_FILE"; return; fi
  page=1
  while [ "$page" -le 50 ]; do
    json=$(curl -fsS "${CI_API_V4_URL}/projects/${FF_COPY_PROJECT:-public-applications%2Ffrankframework}/packages?package_type=maven&package_name=org/frankframework/frankframework-core&per_page=100&order_by=created_at&sort=desc&page=$page") || return 1
    names=$(printf '%s' "$json" | jq -r '.[].version') || return 1
    [ -n "$names" ] || return 0
    printf '%s\n' "$names"
    page=$((page + 1))
  done
  echo "rel_ff_versions: more than 50 pages of versions; refusing to guess" >&2
  return 1
}

# rel_set_ff <version>: every literal frankframework.version in the repository's poms (${...} references stay), and the
# Frank!Framework jars in the hand-kept library list HealthClasspathIT compares with (their names carry the version).
# A library that comes or goes with the new version still fails that test: a person decides on those.
REL_LIBS=viscorunner/src/test/resources/golden/health-webapp-libs.txt
rel_set_ff() {
  if [ -f "$REL_LIBS" ]; then
    old=$(sed -n 's|.*<frankframework.version>\([^$<][^<]*\)</frankframework.version>.*|\1|p' pom.xml | head -1 | sed 's/\./\\./g')
    sed -E "s/^(frankframework-[a-z-]+|credentialprovider|property-expression-evaluator)-$old\.jar\$/\1-$1.jar/" "$REL_LIBS" > "$REL_LIBS.rel" || return 1
    cat "$REL_LIBS.rel" > "$REL_LIBS" && rm -f "$REL_LIBS.rel"
  fi
  poms=$(git ls-files '*pom.xml')
  while IFS= read -r f; do
    sed "s|<frankframework.version>[^\$<][^<]*</frankframework.version>|<frankframework.version>$1</frankframework.version>|" "$f" > "$f.rel" || return 1
    cat "$f.rel" > "$f" && rm -f "$f.rel"
  done <<POMS
$poms
POMS
}

# rel_set_version <old> <new>: every <version>old</version> in the repository's poms
rel_set_version() {
  esc=$(printf '%s' "$1" | sed 's/\./\\./g')
  poms=$(git ls-files '*pom.xml')
  while IFS= read -r f; do
    sed "s|<version>$esc</version>|<version>$2</version>|g" "$f" > "$f.rel" || return 1
    cat "$f.rel" > "$f" && rm -f "$f.rel"
  done <<POMS
$poms
POMS
}

# rel_next_minor_build <A.B>: Frank!Framework versions on stdin -> the newest master build X.Y.0-yyyyMMdd.<sha> of
# the smallest minor X.Y after A.B; empty when there is none yet
rel_next_minor_build() {
  awk -F'[.-]' -v cur="$1" '
    BEGIN { split(cur, c, ".") }
    $0 ~ /^[0-9]+\.[0-9]+\.0-[0-9][0-9][0-9][0-9][0-9][0-9][0-9][0-9]\.[0-9a-f]+$/ {
      if ($1 + 0 < c[1] + 0 || ($1 + 0 == c[1] + 0 && $2 + 0 <= c[2] + 0)) next
      k = sprintf("%05d%05d", $1, $2)
      if (best == "" || k < best || (k == best && $4 > date)) { best = k; date = $4; v = $0 }
    }
    END { if (v != "") print v }'
}

# rel_next_line <M.m> <A.B> <X.Y>: the ViscoSuite line after M.m when Frank!Framework moves from A.B to X.Y:
# M.(m+1) within one Frank!Framework major, (M+1).0 on a new major
rel_next_line() {
  if [ "${2%%.*}" = "${3%%.*}" ]; then echo "$1" | awk -F. '{ print $1 "." $2 + 1 }'
  else echo "$1" | awk -F. '{ print $1 + 1 ".0" }'; fi
}

# rel_changelog_on_branch <file> <M.m.0>: on stdout, the changelog with [Unreleased]'s text moved under "## [M.m.0]"
# (no date: that release is made on its own branch). Nothing is added when [Unreleased] is empty.
rel_changelog_on_branch() {
  awk -v v="$2" '
    function section(   i, s) {
      while (n > 0 && hand[n] ~ /^[[:space:]]*$/) n--
      s = 1; while (s <= n && hand[s] ~ /^[[:space:]]*$/) s++
      print "## [Unreleased]"; print ""
      if (s <= n) { print "## [" v "]"; print ""; for (i = s; i <= n; i++) print hand[i]; print "" }
    }
    state == 0 && /^## \[Unreleased\]/ { state = 1; next }
    state == 1 && /^## / { section(); state = 2 }
    state == 1 { hand[++n] = $0; next }
    { print }
    END {
      if (state == 1) section()
      if (state == 0) { print "rel_changelog_on_branch: no ## [Unreleased] section" > "/dev/stderr"; exit 1 }
    }
  ' "$1"
}
