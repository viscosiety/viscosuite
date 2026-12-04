#!/usr/bin/env bash
# viscodb's entrypoint: the one-time collation check on an existing data directory, then the
# official docker-entrypoint.sh unchanged (it never calls gosu when started as non-root).
set -Eeuo pipefail
if [ "${1:-}" = postgres ] && [ -s "${PGDATA:?}/PG_VERSION" ]; then
  viscodb-collation-check.sh
fi
exec docker-entrypoint.sh "$@"
