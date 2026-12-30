# viscodb

PostgreSQL 16 for the suite stack of ViscoSuite instances of both editions: Ubuntu 24.04 (the same
base as viscobase), PostgreSQL from apt.postgresql.org, running as uid 999 from the start, without
gosu. Same environment, init folder and port as the official `postgres:16` image.

On a data directory made with another C library version (the official image is Debian), the first
start reindexes every database whose collation version changed and logs one `viscodb:` line per
database; later starts do nothing. Going back to the official image needs one manual
`REINDEX DATABASE` and `ALTER DATABASE ... REFRESH COLLATION VERSION` per database.

A fresh volume must belong to uid 999 before the first start (the ViscoFoundry portal runs a
CHOWN-only init container for that). `docker-entrypoint.sh` is copied unchanged from the official
image, see `SOURCE`.

Local build and check: `docker build -t viscodb:dev viscodb/ && sh scripts/ci/smoke-viscodb.sh viscodb:dev`
