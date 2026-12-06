#!/bin/sh
# add-on-list.sh <dir> <version> [<url base>]: the components list of the example add-on (examples/add-on,
# docs/add-ons.md) in the fetcher's format, on stdout. <dir> holds example-add-on-web.zip and
# example-add-on-overlay.zip (the module's build output); <url base> is where the fetcher will find them
# (default file://<dir>). The war becomes the context /example-add-on, the overlay lands in /runtime.
set -eu
dir="${1:?usage: add-on-list.sh <dir> <version> [<url base>]}"
version="${2:?usage: add-on-list.sh <dir> <version> [<url base>]}"
fail() { echo "add-on-list: $*" >&2; exit 1; }
case "$version" in ''|*[!A-Za-z0-9._-]*) fail "version is [A-Za-z0-9._-]+, got '$version'" ;; esac
for f in example-add-on-web.zip example-add-on-overlay.zip; do
  [ -f "$dir/$f" ] || fail "$dir/$f not found; build examples/add-on first"
done
base="${3:-file://$(cd "$dir" && pwd)}"
sha_of() {
  if command -v sha256sum >/dev/null 2>&1; then _o=$(sha256sum "$1") || return 1
  else _o=$(shasum -a 256 "$1") || return 1; fi
  [ -n "$_o" ] || return 1
  printf '%s\n' "${_o%% *}"
}
web_sha=$(sha_of "$dir/example-add-on-web.zip")
ov_sha=$(sha_of "$dir/example-add-on-overlay.zip")
echo "release example-$version"
echo "example-web war $version $base/example-add-on-web.zip $web_sha example-add-on"
echo "example-overlay overlay $version $base/example-add-on-overlay.zip $ov_sha overlay/runtime"
