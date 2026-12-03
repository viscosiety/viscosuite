#!/bin/sh
# Writes (or with --check, compares) THIRD-PARTY-NOTICES.md from the built artifacts.
# Run from the repository root after:
#   ./mvnw install -pl viscolink,packs/health,viscostore && ./mvnw package -pl viscorunner
set -eu
mode=""
case "${1:-}" in
  "") ;;
  --check) mode="--check" ;;
  *) echo "third-party-notices: unknown argument $1" >&2; exit 2 ;;
esac
[ $# -le 1 ] || { echo "third-party-notices: unknown argument $2" >&2; exit 2; }

one() { # one <glob> : prints the single match or fails
  set -- $1
  if [ ! -e "$1" ]; then echo "third-party-notices: no $GLOB; build first" >&2; exit 1; fi
  if [ $# -gt 1 ]; then echo "third-party-notices: more than one $GLOB: $*" >&2; exit 1; fi
  echo "$1"
}
GLOB='viscolink/target/viscolink-*.war';                     runtime=$(one "$GLOB")
GLOB='viscostore/target/viscostore.war';                     store=$(one "$GLOB")
GLOB='packs/health/target/viscolink-pack-health-*-overlay.zip'; pack=$(one "$GLOB")
GLOB='viscorunner/target/viscorunner-*.jar';                 shared=$(one "$GLOB")
GLOB='viscorunner/target/drivers';                           drivers=$(one "$GLOB")

repo="${MAVEN_REPO:-}"
if [ -z "$repo" ]; then
  repo=$(printf '%s\n' "${MAVEN_OPTS:-}" | sed -n 's/.*-Dmaven\.repo\.local=\([^ ]*\).*/\1/p')
fi
[ -n "$repo" ] || repo="$HOME/.m2/repository"

exec java scripts/ThirdPartyNotices.java --repo "$repo" --legal legal --out THIRD-PARTY-NOTICES.md $mode \
  "Runtime (runtime.war)=$runtime" \
  "Runtime: shared library=$shared" \
  "Runtime: JDBC drivers=$drivers" \
  "FHIR store (fhir-store.war)=$store" \
  "Healthcare pack (overlay)=$pack"
