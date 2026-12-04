# The image the Maven jobs of .gitlab-ci.yml run in: Maven and Java 25, plus the tools those jobs
# used to install at the start of every run (about half a minute each, and a download from
# deb.nodesource.com that could fail a job).
#   Node 22 + pnpm   the UI builds
#   unzip            the fetcher's script tests
#   curl, jq         publish.sh's registry lookups
#
# Built by the ci-image jobs, only when this folder changes, as
#   $CI_REGISTRY_IMAGE/ci-build:sha-<first 12 characters of this file's sha256>
# That tag is CI_BUILD_IMAGE_TAG in .gitlab-ci.yml. After any change to this file run
#   sh scripts/ci/check-ci-image.sh --print
# and put the printed value there (the `test` job fails until the two agree).
FROM maven:3.9-eclipse-temurin-25

RUN apt-get update \
 && apt-get install -y --no-install-recommends curl ca-certificates unzip jq \
 && curl -fsSL https://deb.nodesource.com/setup_22.x | bash - \
 && apt-get install -y --no-install-recommends nodejs \
 && rm -rf /var/lib/apt/lists/*

# pnpm is unpacked into the image (COREPACK_HOME), so a job never downloads it.
ENV COREPACK_HOME=/opt/corepack
RUN corepack enable \
 && corepack prepare pnpm@9.14.2 --activate \
 && pnpm --version
