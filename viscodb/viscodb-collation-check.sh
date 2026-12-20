#!/usr/bin/env bash
# viscodb: one-time collation check (spec 2026-12-04-database-image-design.md, section 4).
# Runs before the real server when a data directory exists. For every database whose recorded
# collation version differs from the operating system's, reindex it and record the new version.
# template0 accepts no connections: only its recorded version is refreshed. A database that records
# no version at all (template0 in the official image: NULL) is skipped; Postgres refuses to refresh it.
set -Eeuo pipefail
user="${POSTGRES_USER:-postgres}"
sock="$(mktemp -d)"
trap 'echo "viscodb: collation check failed; the server was not started" >&2' ERR
# A server killed before it finished shutting down (SIGKILL, OOM, a node crash, a shutdown past the
# grace period) leaves postmaster.pid behind, usually naming PID 1. In this container PID 1 is the
# entrypoint script, never a postmaster, so pg_ctl would refuse to start for ever. The official image
# does not have this problem: there postgres is PID 1 itself and takes its own PID as stale. Remove a
# lock that names PID 1, this script, or no running process; Postgres then does its normal recovery.
lock="${PGDATA:?}/postmaster.pid"
if [ -f "$lock" ]; then
  pid=$(head -n 1 "$lock" | tr -dc '0-9')
  if [ -z "$pid" ] || [ "$pid" = 1 ] || [ "$pid" = "$$" ] || ! kill -0 "$pid" 2>/dev/null; then
    rm -f "$lock"
    echo "viscodb: removed a stale postmaster.pid (PID ${pid:-none}) left by an unclean shutdown"
  fi
fi
if ! pg_ctl -D "${PGDATA:?}" -w -t 600 -l "$sock/check.log" \
    -o "-c listen_addresses='' -c unix_socket_directories='$sock'" start >/dev/null; then
  echo "viscodb: collation check could not start a temporary server:" >&2
  cat "$sock/check.log" >&2
  exit 1
fi
trap 'pg_ctl -D "$PGDATA" -m fast -w stop >/dev/null' EXIT
psql_() { psql -X -v ON_ERROR_STOP=1 -h "$sock" -U "$user" -Atq "$@"; }
# Capture first: a failure inside a process substitution would not stop the script.
rows=$(psql_ -d postgres -c "select datname, datcollversion, pg_database_collation_actual_version(oid) from pg_database where datcollversion is not null and datcollversion <> pg_database_collation_actual_version(oid) order by datname")
while IFS='|' read -r db old new; do
  [ -n "$db" ] || continue
  t0=$(date +%s)
  if [ "$db" != template0 ]; then
    reindexdb -q -h "$sock" -U "$user" -d "$db"
  fi
  printf 'ALTER DATABASE :"db" REFRESH COLLATION VERSION;\n' | psql_ -d postgres -v db="$db" >/dev/null
  echo "viscodb: $db collation $old -> $new, reindexed in $(( $(date +%s) - t0 )) s"
done <<< "$rows"
