# syntax=docker/dockerfile:1
# viscodb: PostgreSQL 16 for ViscoSuite instances of both editions, on the same Ubuntu as viscobase,
# without gosu, running as uid 999 from the start. Spec: viscoFoundry
# docs/superpowers/specs/2026-12-04-database-image-design.md.

# The apt.postgresql.org signing key, checked against its fingerprint. curl and gnupg stay here.
FROM ubuntu:24.04@sha256:168a88cc61bdd95c8f871e3903d4e0a525e340c2b28a70dadd6d1503ecc7c391 AS key
ARG PGDG_FINGERPRINT=B97B0AFCAA1A47F044F244A07FCC7D46ACCC4CF8
RUN apt-get update \
 && DEBIAN_FRONTEND=noninteractive apt-get install -y --no-install-recommends ca-certificates curl gnupg \
 && curl -fsSL https://www.postgresql.org/media/keys/ACCC4CF8.asc -o /tmp/pgdg.asc \
 && test "$(gpg --show-keys --with-colons /tmp/pgdg.asc | awk -F: '/^fpr/{print $10; exit}')" = "$PGDG_FINGERPRINT" \
 && gpg --dearmor -o /pgdg.gpg /tmp/pgdg.asc

FROM ubuntu:24.04@sha256:168a88cc61bdd95c8f871e3903d4e0a525e340c2b28a70dadd6d1503ecc7c391
ENV PG_MAJOR=16
# Fixed ids before any package, so the data of existing instances (uid 999) stays theirs.
RUN groupadd -r postgres --gid=999 \
 && useradd -r -g postgres --uid=999 --home-dir=/var/lib/postgresql --shell=/bin/bash postgres
COPY --from=key /pgdg.gpg /usr/share/keyrings/pgdg.gpg
RUN apt-get update \
 && DEBIAN_FRONTEND=noninteractive apt-get install -y --no-install-recommends ca-certificates locales \
 && echo "deb [signed-by=/usr/share/keyrings/pgdg.gpg] https://apt.postgresql.org/pub/repos/apt noble-pgdg main $PG_MAJOR" > /etc/apt/sources.list.d/pgdg.list \
 && apt-get update \
 && DEBIAN_FRONTEND=noninteractive apt-get install -y --no-install-recommends postgresql-common \
 && sed -ri 's/#(create_main_cluster) .*$/\1 = false/' /etc/postgresql-common/createcluster.conf \
 && DEBIAN_FRONTEND=noninteractive apt-get install -y --no-install-recommends "postgresql-$PG_MAJOR" \
 && DEBIAN_FRONTEND=noninteractive apt-get upgrade -y \
 && rm -rf /var/lib/apt/lists/* \
 && localedef -i en_US -c -f UTF-8 -A /usr/share/locale/locale.alias en_US.UTF-8 \
 && find / -xdev -type f -perm /6000 -exec chmod a-s {} + \
 && sed -ri "s!^#?(listen_addresses)\s*=\s*\S+.*!\1 = '*'!" /usr/share/postgresql/$PG_MAJOR/postgresql.conf.sample \
 && grep -q "^listen_addresses = '\*'" /usr/share/postgresql/$PG_MAJOR/postgresql.conf.sample \
 && mkdir -p /var/lib/postgresql/data /var/run/postgresql /docker-entrypoint-initdb.d \
 && chown -R postgres:postgres /var/lib/postgresql /var/run/postgresql \
 && chmod 3777 /var/run/postgresql \
 && chmod 1777 /var/lib/postgresql/data
ENV PATH=/usr/lib/postgresql/16/bin:$PATH LANG=en_US.utf8 PGDATA=/var/lib/postgresql/data
COPY --chmod=755 docker-entrypoint.sh viscodb-entrypoint.sh viscodb-collation-check.sh /usr/local/bin/
COPY LICENSE.docker-library-postgres SOURCE /usr/share/doc/viscodb/
USER 999:999
ENTRYPOINT ["viscodb-entrypoint.sh"]
STOPSIGNAL SIGINT
EXPOSE 5432
CMD ["postgres"]
