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

# rel_has_changes <tag> <line> [ignore-ff]: exit 0 when something that ships changed since tag. Not counted: the
# release bookkeeping (CHANGELOG.md, THIRD-PARTY-NOTICES.md, the project version lines <version>M.m.p[-SNAPSHOT]</version>
# of this line in the poms) and what does not ship (.gitlab-ci.yml, renovate.json, scripts/, docs/, *.md, tests).
# With ignore-ff the Frank!Framework and Ladybug version lines do not count either.
rel_has_changes() {
  other=$(git diff --name-only "$1" HEAD -- . \
      ':(exclude).gitlab-ci.yml' ':(exclude)renovate.json' ':(exclude)scripts/*' ':(exclude)docs/*' \
      ':(exclude)*.md' ':(exclude)*/src/test/*' \
    | grep -v 'pom\.xml$' || true)
  [ -z "$other" ] || return 0
  esc=$(printf '%s' "$2" | sed 's/\./\\./g')
  lines=$(git diff -U0 "$1" HEAD -- '*pom.xml' | grep -E '^[-+]' | grep -vE '^(\+\+\+|---)' \
    | grep -vE "^[-+][[:space:]]*<version>$esc\.[0-9]+(-SNAPSHOT)?</version>[[:space:]]*\$" || true)
  if [ "${3:-}" = ignore-ff ]; then
    lines=$(printf '%s\n' "$lines" | grep -vE '<(frankframework|ladybug)\.version>' || true)
  fi
  [ -n "$lines" ]
}

# rel_merged_titles <tag>: the title of each merge request merged into this branch since tag, oldest first
# (GitLab's merge commit has the title as the first line of its body).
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

# rel_push <refspec>...: one atomic push: to RELEASE_PUSH_URL (tests), else to this project as the release token.
# The token reaches git through GIT_ASKPASS, never through the URL or the command line.
rel_push() {
  if [ -n "${RELEASE_PUSH_URL:-}" ]; then git push -q --atomic "$RELEASE_PUSH_URL" "$@"; return; fi
  if [ -z "${SUITE_RELEASE_TOKEN:-}" ]; then
    echo "SUITE_RELEASE_TOKEN is not set (a protected variable: only protected branches and their schedules get it)" >&2
    return 1
  fi
  ask=$(mktemp)
  printf '#!/bin/sh\nprintf "%%s\\n" "$SUITE_RELEASE_TOKEN"\n' > "$ask"
  chmod 700 "$ask"
  if GIT_ASKPASS="$ask" git push -q --atomic "https://oauth2@${CI_SERVER_HOST}/${CI_PROJECT_PATH}.git" "$@"; then rc=0; else rc=$?; fi
  rm -f "$ask"
  return $rc
}

# rel_api <method> <path> [json]: the GitLab API of this project as the release token (path starts with /).
# RELEASE_API_DRY_RUN=1 prints "would <method> <path> <json>" instead.
rel_api() {
  if [ "${RELEASE_API_DRY_RUN:-}" = 1 ]; then echo "would $1 $2 ${3:-}"; return 0; fi
  if [ -z "${SUITE_RELEASE_TOKEN:-}" ]; then
    echo "SUITE_RELEASE_TOKEN is not set (a protected variable: only protected branches and their schedules get it)" >&2
    return 1
  fi
  if [ -n "${3:-}" ]; then
    curl -fsS --request "$1" --header "PRIVATE-TOKEN: $SUITE_RELEASE_TOKEN" --header "Content-Type: application/json" \
      --data "$3" "${CI_API_V4_URL}/projects/${CI_PROJECT_ID}$2"
  else
    curl -fsS --request "$1" --header "PRIVATE-TOKEN: $SUITE_RELEASE_TOKEN" "${CI_API_V4_URL}/projects/${CI_PROJECT_ID}$2"
  fi
}

# rel_supported_lines: release branch names on stdin -> the lines M.m (M >= 2) of the two newest, oldest first.
# Exactly release/<digits>.<digits>; release/2.0.0-prep and other names are not lines.
rel_supported_lines() {
  sed -n 's#^release/\([0-9][0-9]*\.[0-9][0-9]*\)$#\1#p' | awk -F. '$1 >= 2' | sort -t. -k1,1n -k2,2n | tail -2
}
