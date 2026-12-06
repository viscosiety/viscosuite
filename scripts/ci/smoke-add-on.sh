#!/bin/sh
# smoke-add-on.sh <image> <dir>: the example add-on (examples/add-on, docs/add-ons.md) on a just-built viscobase
# image, composed the way the platform composes an instance: the image's own fetcher reads a components list
# (file:// URLs into a volume) into an empty /opt/frank/components, and the runtime places it at start (entrypoint).
# <dir> holds example-add-on-web.zip and example-add-on-overlay.zip.
# A runtime started WITH the servlet's gate rendered (servlet.exampleAddOn.authenticator and .securityRoles, an
# IN_MEMORY login with a throwaway password):
#   - MANIFEST lists example-web and example-overlay
#   - GET /example-add-on/ answers 200 with the page                    (point 1: a war as its own context)
#   - GET /runtime/api-service/example-add-on answers 401 without the login and 200 with it, and the body carries
#     the add-on's property example.addon.greeting                      (points 2, 3, 4: overlay, gate, property)
# A second runtime WITHOUT the gate: the page answers 200 and the servlet never answers 200, also not with the same
# login (the gate is what opens it).
# Runs in docker:viscobase:amd64 after smoke-image.sh. Everything it starts is removed; the password is never printed.
set -eu
IMAGE="${1:?usage: smoke-add-on.sh <image> <dir>}"
DIR="${2:?usage: smoke-add-on.sh <image> <dir>}"
SMOKE_TIMEOUT="${SMOKE_TIMEOUT:-240}"
here=$(cd "$(dirname "$0")" && pwd)
files_vol="addon-files-$$"
comp_vol="addon-components-$$"
list=$(mktemp)
cleanup() {
  docker rm -f addon-files addon-gated addon-ungated >/dev/null 2>&1 || true
  docker volume rm "$files_vol" "$comp_vol" >/dev/null 2>&1 || true
  rm -f "$list"
}
trap cleanup EXIT
fail() { echo "smoke-add-on: $*" >&2; exit 1; }
logs() { echo "smoke-add-on: last log lines of $1:" >&2; docker logs --tail 80 "$1" >&2 || true; }

sh "$here/add-on-list.sh" "$DIR" smoke file:///addon > "$list"
# mktemp makes it 0600; the image user (another uid) reads it from the volume.
chmod 644 "$list"
docker volume create "$files_vol" >/dev/null
docker volume create "$comp_vol" >/dev/null
# The files into a volume: a bind mount of a job path is not visible under docker-in-docker.
docker create --name addon-files -v "$files_vol:/addon" --entrypoint true "$IMAGE" >/dev/null
docker cp "$DIR/example-add-on-web.zip" addon-files:/addon/example-add-on-web.zip
docker cp "$DIR/example-add-on-overlay.zip" addon-files:/addon/example-add-on-overlay.zip
docker cp "$list" addon-files:/addon/add-on.list
docker rm addon-files >/dev/null
# The fetcher as the platform runs it before the runtime (an init container): the image's own script and user,
# into the empty components volume.
# Make the empty volume the image user's, as an emptyDir is for the platform's init container.
docker run --rm --user root -v "$comp_vol:/c" --entrypoint sh "$IMAGE" -c 'chown "$(stat -c %u:%g /opt/frank/components)" /c'
docker run --rm -v "$files_vol:/addon:ro" -v "$comp_vol:/opt/frank/components" \
  --entrypoint /opt/frank/bin/fetch-components "$IMAGE" /addon/add-on.list

env_args="-e dtap.stage=LOC -e configurations.directory.autoLoad=true -e classloader.type=DirectoryClassLoader -e ladybug.jdbc.datasource=jdbc/ladybug \
 -e VISCOLINK_JDBC_DRIVER=org.h2.Driver -e VISCOLINK_JDBC_URL=jdbc:h2:mem:viscolink;DB_CLOSE_DELAY=-1 -e VISCOLINK_JDBC_USERNAME=sa -e VISCOLINK_JDBC_PASSWORD= \
 -e LADYBUG_JDBC_DRIVER=org.h2.Driver -e LADYBUG_JDBC_URL=jdbc:h2:mem:ladybug;DB_CLOSE_DELAY=-1 -e LADYBUG_JDBC_USERNAME=sa -e LADYBUG_JDBC_PASSWORD= \
 -e JAVA_OPTS=-Dspring.profiles.active=ladybug-database"
pw=$(head -c 12 /dev/urandom | od -An -tx1 | tr -d ' \n')
# The gate as the platform renders it for a name in a release list's "servlets", with a local login.
gate="-e application.security.http.transportGuarantee=NONE -e application.security.http.authenticators=addonSmoke \
 -e application.security.http.authenticators.addonSmoke.type=IN_MEMORY \
 -e application.security.http.authenticators.addonSmoke.username=smoke \
 -e application.security.http.authenticators.addonSmoke.password=$pw \
 -e servlet.exampleAddOn.authenticator=addonSmoke -e servlet.exampleAddOn.securityRoles=ExampleCaller"

start() { # <name> [extra environment as one string]
  # shellcheck disable=SC2086
  docker run -d --name "$1" -v "$comp_vol:/opt/frank/components:ro" $env_args ${2:-} "$IMAGE" >/dev/null
}
status() { # <container> <path> [user:password]
  if [ -n "${3:-}" ]; then
    docker exec "$1" curl --silent --output /dev/null --write-out '%{http_code}' -u "$3" "http://localhost:8080$2" || true
  else
    docker exec "$1" curl --silent --output /dev/null --write-out '%{http_code}' "http://localhost:8080$2" || true
  fi
}
wait_200() { # <container> <path> <seconds>
  i=0
  while [ "$i" -lt "$3" ]; do
    [ "$(status "$1" "$2")" = 200 ] && return 0
    if [ "$(docker inspect -f '{{.State.Running}}' "$1" 2>/dev/null)" = false ]; then
      logs "$1"; fail "$1 stopped while waiting for $2"
    fi
    i=$((i + 5)); sleep 5
  done
  logs "$1"; fail "$2 did not answer 200 within $3 s on $1"
}

start addon-gated "$gate"
wait_200 addon-gated /runtime/iaf/api/server/health "$SMOKE_TIMEOUT"
actual=$(docker exec addon-gated sh -c 'sed -n "s/^component=\([^ ]*\) .*/\1/p" /opt/frank/components/MANIFEST | tr "\n" " "' | sed 's/ *$//')
[ "$actual" = "example-web example-overlay" ] || fail "MANIFEST lists '$actual', expected 'example-web example-overlay'"
wait_200 addon-gated /example-add-on/ 60
docker exec addon-gated curl --silent "http://localhost:8080/example-add-on/" | grep -q 'ViscoSuite example add-on' \
  || fail "/example-add-on/ does not serve the example page"
st=$(status addon-gated /runtime/api-service/example-add-on)
[ "$st" = 401 ] || { logs addon-gated; fail "the servlet answered $st without a login, expected 401"; }
st=$(status addon-gated /runtime/api-service/example-add-on "smoke:$pw")
[ "$st" = 200 ] || { logs addon-gated; fail "the servlet answered $st with its gate and login, expected 200"; }
docker exec addon-gated curl --silent -u "smoke:$pw" "http://localhost:8080/runtime/api-service/example-add-on" \
  | grep -qF '"greeting":"hello from the example add-on"' \
  || fail "the servlet does not answer the add-on's property example.addon.greeting"
docker rm -f addon-gated >/dev/null

start addon-ungated
wait_200 addon-ungated /runtime/iaf/api/server/health "$SMOKE_TIMEOUT"
wait_200 addon-ungated /example-add-on/ 60
st=$(status addon-ungated /runtime/api-service/example-add-on "smoke:$pw")
case "$st" in
  401|403) ;;
  200) fail "the servlet answered 200 without its gate; an add-on servlet opens only with its servlet.<name>.* settings" ;;
  *) logs addon-ungated; fail "the servlet answered $st without its gate, expected 401 or 403" ;;
esac
echo "smoke-add-on: $IMAGE OK (war, overlay, servlet gate, property)"
