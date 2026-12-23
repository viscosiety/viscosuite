#!/bin/sh
# check-frankdoc.sh <viscolink war>: the war's Frank!Framework must serve its configuration schema.
# A running instance answers /runtime/iaf/frankdoc/xml/xsd/FrankConfig.xsd from frankframework-core's
# META-INF/resources; editors and assistants check configurations against it. A Frank!Framework build
# without Frank!Doc (public-applications/frankframework-ci, profile attachFrankDoc) compiles, starts and
# passes every other test, and answers 404 there; release 2.0.5 shipped such a jar.
# Runner caches can hold different jars of one version, so every job that builds the war checks its own.
# Refused although the registry's jar is right? Clear the Maven proxy's copy and the project's runner caches.
set -eu
fail() { echo "check-frankdoc: $*" >&2; exit 1; }
[ "$#" -eq 1 ] || fail "expected one war, got $#: $*"
war="$1"
[ -f "$war" ] || fail "no war at $war"
schema=META-INF/resources/iaf/frankdoc/xml/xsd/FrankConfig.xsd

tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
unzip -q -j "$war" 'WEB-INF/lib/frankframework-core-*.jar' -d "$tmp" 2>/dev/null || fail "no frankframework-core jar in $war"
set -- "$tmp"/frankframework-core-*.jar
[ "$#" -eq 1 ] || fail "$# frankframework-core jars in $war"
core=$(basename "$1")
# Not every unzip fails for a missing entry (BusyBox does not), so the size decides.
unzip -p "$1" "$schema" > "$tmp/schema.xsd" 2>/dev/null || true
[ -s "$tmp/schema.xsd" ] || fail "$core has no $schema: that Frank!Framework was built without Frank!Doc"
grep -q 'name="Configuration"' "$tmp/schema.xsd" || fail "$schema in $core does not define Configuration"
echo "check-frankdoc: $core serves FrankConfig.xsd ($(wc -c < "$tmp/schema.xsd" | tr -d ' ') bytes)"
