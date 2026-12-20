#!/bin/sh
# smoke-viscodb.sh <image>: checks the viscodb image before it is pushed (spec 2026-12-04, section 5).
#   4. the image's user is 999, no setuid/setgid file, PostgreSQL 16.10 or newer, entrypoint copy unchanged
#   1. fresh root-owned volume with lost+found, chowned as the portal's init container does: initdb, init scripts
#   3. psql and pg_dump as uid 2000 (the portal's transfer and rename jobs)
#   2. data made by the official image: same order after the switch, no collation warning, no second reindex
#   5. a server killed with SIGKILL (stale postmaster.pid naming PID 1) starts again
# Named volumes only (a host bind mount is not visible under docker-in-docker). Everything is removed.
set -eu
IMAGE="${1:?usage: smoke-viscodb.sh <image>}"
# Default: the exact image digest viscodb/SOURCE records, i.e. what existing instances' data was made by.
OFFICIAL="${OFFICIAL_POSTGRES:-$(sed -n 's/.* from \(docker\.io\/library\/postgres@sha256:[0-9a-f]*\).*/\1/p' viscodb/SOURCE | head -n1)}"
[ -n "$OFFICIAL" ] || { echo "smoke-viscodb: FAIL: no official image digest in viscodb/SOURCE" >&2; exit 1; }
id=$$
net="vdb-$id"; fresh="vdb-fresh-$id"; old="vdb-old-$id"; init="vdb-init-$id"
cleanup() {
  docker rm -f "vdb-a-$id" "vdb-b-$id" "vdb-c-$id" "vdb-d-$id" >/dev/null 2>&1 || true
  docker volume rm "$fresh" "$old" "$init" >/dev/null 2>&1 || true
  docker network rm "$net" >/dev/null 2>&1 || true
}
trap cleanup EXIT
fail() { echo "smoke-viscodb: FAIL: $*" >&2; exit 1; }
ENV="-e POSTGRES_USER=visco -e POSTGRES_PASSWORD=visco -e POSTGRES_DB=viscostore -e PGDATA=/var/lib/postgresql/data/pgdata"
ready() {
  i=0
  until docker exec "$1" pg_isready -q -h 127.0.0.1 -U visco -d viscostore; do
    i=$((i + 1)); [ "$i" -lt 180 ] || { docker logs "$1" >&2; fail "$1 did not become ready"; }
    sleep 1
  done
}
q() { docker exec "$1" psql -X -U visco -d viscostore -Atc "$2"; }
docker network create "$net" >/dev/null

# 4. image facts
[ "$(docker run --rm --entrypoint id "$IMAGE" -u)" = 999 ] || fail "image user is not 999"
suid=$(docker run --rm --user 0 --entrypoint find "$IMAGE" / -xdev -type f -perm /6000)
[ -z "$suid" ] || fail "setuid/setgid files present"
minor=$(docker run --rm --entrypoint postgres "$IMAGE" --version | sed -n 's/.* 16\.\([0-9][0-9]*\).*/\1/p')
[ "${minor:-0}" -ge 10 ] || fail "PostgreSQL 16.10 or newer needed, got 16.${minor:-?}"
want=$(sed -n 's/^sha256=//p' viscodb/SOURCE)
got=$(docker run --rm --entrypoint sha256sum "$IMAGE" /usr/local/bin/docker-entrypoint.sh | cut -d' ' -f1)
[ "$want" = "$got" ] || fail "docker-entrypoint.sh differs from viscodb/SOURCE"

# 1. fresh root-owned volume with lost+found; the init container's chown, then the server as 999
docker volume create "$fresh" >/dev/null; docker volume create "$init" >/dev/null
docker run --rm --user 0 -v "$fresh:/d" -v "$init:/i" --entrypoint sh "$IMAGE" -c \
  'mkdir /d/lost+found && chmod 755 /d && echo "CREATE DATABASE viscolink;" > /i/init.sql && chmod a+r /i/init.sql && chown 999:999 /d'
# shellcheck disable=SC2086
docker run -d --name "vdb-a-$id" --network "$net" $ENV -v "$fresh:/var/lib/postgresql/data" \
  -v "$init:/docker-entrypoint-initdb.d:ro" "$IMAGE" >/dev/null
ready "vdb-a-$id"
q "vdb-a-$id" "select 1 from pg_database where datname='viscolink'" | grep -q 1 || fail "init script did not run"
[ "$(docker exec "vdb-a-$id" awk '/^Uid:/{print $2}' /proc/1/status)" = 999 ] || fail "server does not run as 999"

# 3. clients as uid 2000
docker run --rm --network "$net" --user 2000:2000 -e PGPASSWORD=visco --entrypoint sh "$IMAGE" -c \
  "psql -X -h vdb-a-$id -U visco -d viscostore -Atc 'select 1' >/dev/null && pg_dump -h vdb-a-$id -U visco -d viscostore --schema-only >/dev/null" \
  || fail "psql/pg_dump as uid 2000"
docker rm -f "vdb-a-$id" >/dev/null

# 2. data made by the official image
docker volume create "$old" >/dev/null
# shellcheck disable=SC2086
docker run -d --name "vdb-b-$id" $ENV -v "$old:/var/lib/postgresql/data" "$OFFICIAL" >/dev/null
ready "vdb-b-$id"
docker exec "vdb-b-$id" psql -X -U visco -d viscostore -qAt \
  -c "create table t(id serial primary key, name text)" \
  -c "insert into t(name) select md5(g::text)||' Ünï-'||g from generate_series(1,20000) g" \
  -c "insert into t(name) values ('éclair'),('Zebra'),('zebra'),('a-b'),('ab'),('a b'),('Ærø'),('ß'),('ss')" \
  -c "create index t_name on t(name)"
before=$(q "vdb-b-$id" "select md5(string_agg(name, '|' order by name)) from t")
docker stop "vdb-b-$id" >/dev/null; docker rm "vdb-b-$id" >/dev/null
# shellcheck disable=SC2086
docker run -d --name "vdb-c-$id" $ENV -v "$old:/var/lib/postgresql/data" "$IMAGE" >/dev/null
ready "vdb-c-$id"
after=$(q "vdb-c-$id" "select md5(string_agg(name, '|' order by name)) from t")
[ "$before" = "$after" ] || fail "sort order changed after the switch"
if docker exec "vdb-c-$id" psql -X -U visco -d viscostore -Atc "select 1" 2>&1 | grep -q "collation version mismatch"; then
  fail "collation warning still there after the first start"
fi
first=$(docker logs "vdb-c-$id" 2>&1 | grep -c '^viscodb: ' || true)
docker restart "vdb-c-$id" >/dev/null
ready "vdb-c-$id"
total=$(docker logs "vdb-c-$id" 2>&1 | grep -c '^viscodb: ' || true)
[ "$total" = "$first" ] || fail "second start reindexed again ($first then $total lines)"

# 5. killed half-way: SIGKILL leaves postmaster.pid with PID 1; the next start must recover
docker kill -s KILL "vdb-c-$id" >/dev/null
docker run --rm --user 0 -v "$old:/d" --entrypoint sh "$IMAGE" -c 'head -n 1 /d/pgdata/postmaster.pid' | grep -qx 1 \
  || fail "SIGKILL left no postmaster.pid naming PID 1 (test does not reproduce the case)"
docker start "vdb-c-$id" >/dev/null
ready "vdb-c-$id"
docker logs "vdb-c-$id" 2>&1 | grep -q '^viscodb: removed a stale postmaster.pid' || fail "stale lock not reported"
[ "$(q "vdb-c-$id" "select count(*) from t")" -gt 0 ] || fail "data gone after the kill"
echo "smoke-viscodb: OK ($first database(s) reindexed on the first start)"
