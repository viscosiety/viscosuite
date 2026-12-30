# Changelog

All notable changes to ViscoSuite are documented here. The format follows
[Keep a Changelog](https://keepachangelog.com). Versions up to 1.x followed
[semantic versioning](https://semver.org); from 2.0.0 on the first two numbers follow
the Frank!Framework minor the release is built on (README, "Version numbers").

## [Unreleased]

## [2.1.3] — 2026-12-31

### In short
- No changes to ViscoSuite itself. The images are built again, with the Ubuntu security updates of this day.
- Released together with ViscoSuite Pro 2.1.3, whose ViscoControl console no longer lists demo flows that are not on
  the instance.

## [2.1.2] — 2026-12-30

### In short
- No changes to ViscoSuite itself. The images are built again, with the Ubuntu security updates of this day.
- Released together with ViscoSuite Pro 2.1.2, which fixes the ViscoControl console.

## [2.1.1] — 2026-12-30

### In short
- The landing page says "Integration platform" on every instance, also with the healthcare pack. The ViscoLink
  card then names HL7v2 and FHIR, and no longer mentions a clinical data repository that may not be there.

### Changed
- Landing page: one neutral tagline, whatever pack is installed (2.1)
- CI: add-on project path from a variable, CONTROL_ names (release/2.1)

## [2.1.0] — 2026-12-28

### In short
- The landing page calls the commercial console ViscoControl (its new name). The addresses, the settings and
  the console itself are unchanged.
- A servlet under `/api-service/` whose required role is not configured (unset or blank) stays closed and
  requires the neutral placeholder role `tenant:UNCONFIGURED` (was `viscoforge-tenant:UNCONFIGURED`). A role
  ending in `:UNCONFIGURED` is now refused whoever holds it, also when it was written into the setting by
  hand; the log says which of the two it was. A configured role works as before, whatever it is called.
- The landing page reads the console's name from the key `control` in a deployment's own `brand.json`. The
  old key `forge` is still read when `control` is absent or empty, so an existing brand keeps showing its
  own name.
- The release check both repositories share (`scripts/ci/check-release-line.sh`) calls the add-on ViscoSuite Pro in
  its two refusals. The old addresses under `/viscoforge` keep working, and a test now holds those rules in place.
- The runtime runs on the release Frank!Framework 10.4.0 (was a development build of 25 November). It confines
  file access to a filesystem's `root` itself, always. The switch
  `application.security.filesystem.allowPathsOutsideRoot` no longer exists: a configuration that used it to reach
  outside its root needs a root that covers the paths it uses.
- Generating SQL from an uploaded Liquibase script in the Frank!Console now needs the role `IbisTester`
  (Frank!Framework 10.4). `IbisAdmin` or `IbisDataAdmin` alone is no longer enough.
- ViscoStore runs on Spring Boot 4.0.11, which fixes a critical weakness (CVE-2026-59414, authorization bypass).
  The runtime gets the same fix through Frank!Framework 10.4.0.
- The database image starts again after it was killed half-way through shutting down. Before, such a
  database stayed in a restart loop until the leftover lock file was removed by hand.
- A release now also releases ViscoForge with the same number, and is only done when that worked. A page for
  add-on builders, `docs/add-ons.md`, lists what an add-on may use; a small open example add-on shows each point
  and is checked on every build.
- ViscoStore runs on HAPI FHIR 9.0.1 (was 8.12.1), which brings Spring Framework 7, Spring Boot 4 and
  Hibernate 7. This removes two critical weaknesses in the web framework (CVE-2026-47884, CVE-2026-47890)
  that had no fix on the older line. An existing ViscoStore database needs no migration: it is used as it
  is. The healthcare pack inside the runtime moves to HAPI FHIR 9.0.1 too, so store and pack stay on one
  version.
- The suite stack's database runs a new image, `viscodb` (PostgreSQL 16 on Ubuntu 24.04, without gosu, as an
  ordinary user from the start). The first start on an existing database reindexes it once. Going back to an
  older release afterwards needs a manual reindex. The release list's `postgres` entry points at it instead of
  Docker Hub's `postgres:16`.
- `THIRD-PARTY-NOTICES.md` lists every third-party library each component ships, with its licence, the
  licence texts and the NOTICE files the libraries carry. It is generated from the built artifacts
  (`sh scripts/third-party-notices.sh`), checked in CI, shipped in the images at
  `/opt/frank/THIRD-PARTY-NOTICES.md` (with `LICENSE` and `NOTICE`) and published beside each release.
- ViscoStore runs on newer versions of its JSON library (Jackson 2.21.7 and 3.1.7). They fix four weaknesses
  (CVE-2026-89407, CVE-2026-89425, CVE-2026-91776, CVE-2026-91777) that let a signed-in caller slow down or
  stop the store with a crafted JSON request.
- ViscoStore no longer starts its MCP server (the FHIR API as tools for AI clients) by default. Nothing in
  ViscoSuite uses it, and the library behind it has a known weakness (CVE-2026-35568). The endpoint was
  always behind the store's login. To keep using it, start the runner with `SPRING_AI_MCP_SERVER_ENABLED=true`.
- The images no longer start Java with `-XX:-UseBASE64Intrinsics`. That flag was the stopgap for
  CVE-2026-114938 ("Java4Shell"); the base image carries Java 25.0.5.1, which has the fix, since 1.3.1.
- A header key is now compared in constant time, so the time a refusal takes no longer depends on how much of the key matched.
- A header-key login for an API group no longer needs a username: a secret that holds only the key works.
  The caller is named after the secret's username, else the login's `username` setting, else `api-key`.
- All REST endpoints of an instance (without endpoint groups) can be behind one key in a request header:
  give `ApiListenerServlet` an `IN_MEMORY` login with `apiKeyHeader`, as for a group. Now covered by a test.
- Instances can start with OIDC enabled for both the console and API endpoint groups. Each group keeps its own login callback URL.
- The images no longer serve anything without a login. They run on stage `LOC`, which on its own
  switches web security off: the Frank!Console, its APIs, Ladybug and Larva answered anyone who could
  reach the port, and Larva could be made to write any file and run any class without signing in.
  Web security and the console's CSRF protection are now always on (stage `LOC` and Larva's file save
  stay). An image started without a login answers 401 to everyone. The compose files give one local
  user whose password must be set as `VISCO_ADMIN_PASSWORD` in `.env`; without it they refuse to
  start. A runtime that configures its own login, as the hosted platform does, is not affected.
- Runs on a Frank!Framework 10.4 development build (upstream `master` at `5e30e4cbe`, 25 November
  2026) instead of the 10.3.0 release, to get today's upstream fixes: environment variables listed in
  `properties.hide` are hidden on the console's environment page, a configurable JDBC pool wait limit
  (`transactionmanager.jdbc.connection.maxWait`, default 30 s; ViscoSuite already set the same limit),
  a keystore that can be configured once for all senders, the HTTP sender's shared-session timeout,
  parameters of a `SenderPipe` reaching a wrapped sender, downloading, deleting and resending several
  messages at once in a message store, and Tomcat 11.0.29 libraries. It is not a published
  Frank!Framework version: a mirror of Frank!Framework master on Viscosiety's GitLab builds it from that
  commit and publishes it in its package registry. This build carries the Frank!Doc again: the console's
  Frank!Doc page and `/iaf/frankdoc/xml/xsd/FrankConfig.xsd` answer (the `aad5ad9fb` build had neither).
  Its configuration schema lists only the elements of the Frank!Framework modules the runtime ships, so
  elements of CMIS, nn-specials and batch (55 in all), which never loaded here, are no longer offered.
  An earlier build of master (`5c3a3c474`) broke every configuration reload (#12031: console,
  configurations API, ViscoFoundry's draft switch); this build carries the upstream fix (#12106), and
  ViscoSuite's temporary workaround for it is gone again.
- From Frank!Framework 10.4: `FileViewer.permission.rules` matches whole path elements (a rule for
  `/opt/logs` no longer also covers `/opt/logs-old`).
- The images run on Tomcat 11.0.29 with Java 25.0.5.1 (`tomcat:11.0.29-jre25-temurin-noble`; was
  `tomcat:11.0.14-jre25`, Java 25.0.1). A scan of the old base image reported 9 critical and 10 high
  Tomcat vulnerabilities, all fixed in 11.0.25 or earlier; the new one reports no critical or high
  finding at all (Trivy, 26 November 2026). Same Ubuntu 24.04 as before. Java 25.0.5.1 also carries the
  fix for CVE-2026-114938 (Base64 intrinsics); the `-XX:-UseBASE64Intrinsics` start option stays for now
  and can go in a later release.
- Fixes for weaknesses the nightly scan reported in libraries and system packages with a fixed version
  available: in the images `tar`, `libexpat1`, `libzstd1`, `login`, `passwd` (CVE-2026-150246), `libc6` and
  `libc-bin` (CVE-2026-148716) are upgraded to Ubuntu's fixed versions; the runtime
  ships OpenTelemetry API 1.67.0 (was 1.44.1) and JGit 7.1.1 (was 7.1.0); the store ships OpenTelemetry API
  1.67.0, Log4j API 2.25.5, Angus Mail 2.0.4 and OGNL 3.4.17; the healthcare pack ships OGNL 3.4.17. The OGNL
  update needs Thymeleaf 3.1.7 (was 3.1.5) in the store and the pack.

### Added
- `docs/add-ons.md` and `examples/add-on/` (a war with one page, an overlay jar with one gated servlet, one property),
  checked by `scripts/ci/smoke-add-on.sh` on the `viscobase` image.
- CI: on a release tag `vA.B.C`, `prepare:viscoforge-release` and `trigger:viscoforge-release` start the ViscoForge
  release `A.B.C` on the branch that carries the line and wait for it (`strategy: depend`).
- `scripts/ci/check-release-line.sh` refuses a four-part tag in ViscoSuite and checks an add-on's release tags:
  `vA.B.C` only once that release is published, `vA.B.C.R` only as the next revision of a published ViscoSuite release.
- **Breaking change for endpoint groups:** one API servlet now owns all groups. Replace
  `visco.api.groups` and `servlet.api-<name>.*` before upgrading. The release capability is
  `groupedApi` and the pack feature is `grouped-api`. See [migration and configuration](docs/api-groups.md).
- `DraftRefSwitchIT`: the real runtime loads a configuration from git with `GitClassLoader`, switches to a
  draft branch and back through `/api-service/configurations/ref`, and reloads onto a new commit of main,
  each step checked by the configuration's own answer. It runs in the merge-request `test` job and in
  `integration-test`, which publishing waits on: a build on which ViscoFoundry's drafts do not load is
  never published.

### Security
- `application.security.http.authentication=true` and `csrf.enabled=true` in the images'
  `catalina.properties` (`viscorunner/src/scripts/catalinaAdditional.properties`); pinned by
  `LocWebSecurityTest`.
- Base image `tomcat:11.0.29-jre25-temurin-noble` in `viscorunner/Dockerfile` and
  `viscorunner/Dockerfile.viscostore` (pinned by `DockerfileContractTest`). The image's default
  `conf/server.xml` is unchanged since 11.0.14, so the pinned copy with the context-failure listener
  needed no re-sync.
- ViscoStore's `SecurityConfig` matches its paths with `PathPatternRequestMatcher` (Spring Security 7
  removed `AntPathRequestMatcher`); same paths, same rules. The names in `spring.autoconfigure.exclude`
  follow Spring Boot 4's packages (an old name is ignored without a message). Covered by the existing
  `CorsSecurityIT`, `CorsOptInIT`, `FmlCompileSecurityIT` and `TesterPathSecurityIT`.
- ViscoStore's tester UI carries HAPI FHIR 9's tester fixes: values from the server's capability
  statement and from request parameters are HTML-escaped, and a page link must be an http(s) URL.
- Known, unchanged in behaviour but now logged by HAPI FHIR 9 at start: the package loader accepts
  any package URL ("Allowing all"; HAPI 9 added an allow-list, none is configured) and the validator's
  SSRF protection is off. Both are reachable only with the store's login.
- `viscorunner/Dockerfile` and `Dockerfile.viscostore` run `apt-get install --only-upgrade tar libexpat1 libzstd1
  login passwd libc6 libc-bin` after the tools (the newest `tomcat:11.0.30-jre25-temurin-noble` still carries the old versions; drop it once
  the base does). Dependency pins: `io.opentelemetry:opentelemetry-api` 1.67.0 and `org.eclipse.jgit` 7.1.1 in
  `viscolink/pom.xml` and, `provided`, in `packs/health/pom.xml`; `org.thymeleaf:thymeleaf` 3.1.7.RELEASE in
  `packs/health/pom.xml`; in `viscostore/pom.xml` `opentelemetry-bom` 1.67.0, `org.eclipse.angus:jakarta.mail`
  2.0.4, `log4j_to_slf4j_version` 2.25.5 and `thymeleaf-version` 3.1.7.RELEASE. OGNL 3.4 with Thymeleaf 3.1.5
  fails with `NoSuchMethodError OgnlContext.<init>`, so OGNL follows Thymeleaf 3.1.7 instead of being pinned.

### Changed
- Frank!Framework `10.4.0-20261125.5e30e4cbe` -> `10.4.0`, Ladybug `4.1-20261105.111401` -> `4.1-20261208.175330`.
  ViscoLink's own copy of `LocalFileSystem` is removed with its build gate and startup check; upstream now confines
  paths itself and `LocalFileSystemRootContainmentTest` guards that. `jakarta.validation-api` 3.1.1 is declared,
  because Frank!Framework now expects the application server to bring it.
- ViscoStore: Spring Boot `4.0.9` -> `4.0.11`, Spring Framework `7.0.10` -> `7.0.12`, over the HAPI 9.0.1 parent's pins.
- Healthcare pack and `hl7util`: HAPI HL7v2 `2.5.1` -> `2.6.0`, the version ViscoForge's healthcare pack already
  runs. From HAPI's notes: copying a message no longer changes its Z segments, and a client socket can be given a
  connect timeout. HAPI's fix for external entities in its XML pre-parser (2.6.1) is not published yet; the pack does
  not use that pre-parser.
- Releases of a release line are made by CI: after a Frank!Framework patch, weekly when the line changed, and the
  first release of a new line when Frank!Framework releases a new minor. `THIRD-PARTY-NOTICES.md` is checked on
  release tags only.
- ViscoStore: HAPI FHIR `8.12.1` → `9.0.0` (Spring Boot 4.0.9, Spring Framework 7.0.10, Spring Security
  7.0.8, Hibernate 7.2.25, FHIR core 6.10.3, Jackson 2.21.8 / 3.1.8), re-synced with
  hapi-fhir-jpaserver-starter `image/v9.0.0-1`; clinical-reasoning `4.13.0` → `4.17.0`, Spring AI
  `1.1.8` → `2.0.2`, HikariCP `5.1.0` → `7.0.2`. The Jackson overrides are gone (the parent manages newer
  versions). Two pins of our own: the PostgreSQL driver stays at 42.7.15, and the embedded Tomcat (tests
  and `java -jar` only) is 11.0.29, because the parent's 11.0.22 does not fit its own Spring Boot.
  The database schema is unchanged: a `pg_dump --schema-only` of a database written by 8.12.1 is
  identical before and after 9.0.0 has started on it and written to it, and 8.12.1 still runs on it
  afterwards. From HAPI's notes: a code from a CodeSystem the store does not hold no longer counts as
  valid; ValueSets expanded before the upgrade keep their stored expansion until
  `$invalidate-expansion`; resources with a `Timing` need `$reindex` for correct date searches.
- Healthcare pack: HAPI FHIR `8.12.1` → `9.0.0` (`hapi.version`), FHIR core `6.9.12` → `6.10.3`. The pack
  marks Jackson 3 (`tools.jackson.core:jackson-databind`) and `jackson-annotations` as provided: HAPI 9
  brings them, and the runtime already ships them. The health class-path golden changes in 24 version
  lines (12 `hapi-fhir-*`, 12 `org.hl7.fhir.*`); no jar added or removed. `FhirValidatorPipe` follows
  HAPI 9's rule that a code from a CodeSystem it does not know is not valid.
- CI: the package and integration-test jobs build with `-DskipTests -DskipITs`; with the HAPI 9 parent
  `-DskipTests` alone no longer skips ViscoStore's integration tests.
- New image `viscodb` (`viscodb/`), built and smoke-tested in CI; the release list's `postgres` entry points at it
  instead of Docker Hub's `postgres:16`.
- Version numbers follow Frank!Framework (README, "Version numbers"): `main` is now 2.1.0, the line on
  Frank!Framework 10.4. CI checks the poms against `release-line.properties`.
- Frank!Framework `10.3.0` → `10.4.0-20261125.5e30e4cbe`, Ladybug `4.1-20261005.165608` →
  `4.1-20261105.111401` (the build that commit uses); `FrankConfig.xsd` refreshed in all three copies;
  the health class-path golden follows the transitive version moves (no jar added or removed).
- `GitClassLoader` no longer overrides `reload()`, which Frank!Framework 10.4 removed: a configuration
  reload now destroys the class loader and builds a new one, whose `afterPropertiesSet()` pulls the clone
  (Frank!Framework 10.4 creates class loaders like Spring beans and dropped
  `configure(IbisContext, String)`). A draft checkout (`/api-service/configurations/ref`) only moves the
  clone; the reload that follows loads it.
- `StubbedRunner` calls `Adapter.processMessage` (10.4 renamed `processMessageDirect`; the message id
  now travels in the session).

### Fixed
- A test call through the platform's gateway (`/api-service/api/*`) delivers each query parameter once. The gateway put
  the query string on its forward, which the container already hands on, so a pipeline received every value twice as a
  list (`[UP-5, UP-5]`) or failed. Direct calls were never affected. Covered by `ServletHeaderKeyIT`.
- **CI: a runtime without the configuration schema is refused.** `scripts/ci/check-frankdoc.sh` stops the test
  job and the publish when the Frank!Framework in the war has no `FrankConfig.xsd` to serve, as in release 2.0.5
  (`/runtime/iaf/frankdoc/xml/xsd/FrankConfig.xsd` answered 404).
- **viscodb after an unclean shutdown.** A server killed before it finished shutting down leaves
  `postmaster.pid` naming PID 1. The collation check's temporary server took PID 1 (the entrypoint script) for
  a running postmaster and refused to start, on every restart. The check now removes a lock file that names
  PID 1, itself or no running process, and logs one line; Postgres then recovers normally. The smoke test
  kills a server with SIGKILL and starts it again.

## [1.3.0] — 2026-11-22

### In short
- File access through the local-directory pipes, senders and listeners now stays inside the `root`
  the configuration gives it. A filename that points outside that folder — an absolute
  path, or one containing `..` — is refused instead of followed. Configurations that keep to their own
  root need no change. A configuration that deliberately reaches outside its root stops working: set
  `-Dapplication.security.filesystem.allowPathsOutsideRoot=true` on the runtime to get the old
  behaviour back, or give the filesystem a root that covers the paths it uses.
- The Frank!Console's **Browse JDBC Table** page no longer returns data. The page still opens, but a
  query answers "Access to table [...] not allowed" for every table. It used to let anyone with the
  admin, tester or data admin role read any table on any configured database, which is more than that
  page is meant for. If you relied on it, query the database directly, or set
  `browseJdbcTable.permission.rules` on the runtime to the tables and roles you actually want
  (format: `table role allow|deny`, separated by `|`).
- A console user with only the read-only observer role no longer sees the runtime's settings,
  environment and system properties in the Frank!Console: the console still loads, with only the few
  settings it needs to show its pages. Such a user can also no longer upload a database changelog to
  generate SQL from it. Users with the admin, tester or data admin role see and do everything as before.

### Removed
- **The `org.frankframework.ladybug.DeploymentSpecificsBeanPostProcessor` copy in viscolink.** It
  carried no ViscoSuite change (only upstream drift) and was never staged into `WEB-INF/classes`, so
  it shadowed nothing at runtime; the framework's own `springIbisTestTool.xml` declares that bean and
  the class now comes from `frankframework-ladybug-debugger`. No behaviour change. See
  `VISCO-OVERRIDES.md`.

### Fixed
- **The launcher integration tests no longer go red when a CI runner is slow** (test-only, no runtime
  change). `Hl7v2ToFhirIT` and `LabEnrichmentIT` waited at most 120s for ViscoStore and 90s for
  ViscoLink. ViscoStore needs ~20s locally but logged `Started Application in 110.783 seconds` on a
  loaded shared runner, so the 120s ceiling had under a second of margin and both tests failed in
  setup, skipping every publish job behind them. The four ceilings now come from one place
  (`ItTimeouts`) and are 5 minutes for ViscoStore and 3 for ViscoLink. Awaitility returns as soon as
  the server answers, so a healthy run is not slower.

### Security
- **The console's Browse JDBC Table endpoint is denied by default** (`browseJdbcTable.permission.rules=`
  in viscolink's `DeploymentSpecifics.properties`). The Frank!Framework ships `* * allow`, which grants
  arbitrary table reads on every configured datasource to any `IbisDataAdmin`, `IbisAdmin` or
  `IbisTester`. Blank is a deliberate deny-all, not an unset value: `BrowseJdbcTable.readAllowed`
  short-circuits on a blank value ("No JDBC table permissions are defined, default deny") before it
  parses any rule, so it does not depend on the rule parser, as an explicit `* * deny` would. The role
  gate is an OR over three roles and ordinary users hold two of them: a ViscoFoundry-managed instance
  grants `IbisAdmin` and `IbisTester` to the single tenant realm role, so every tenant user who is not
  observer-only satisfied it, as did the tenant service account over bearer (where the role-mapping
  file does not apply and the raw realm roles are used). Where `roleMappingFile` is left at its
  default, viscolink's bundled mapping puts all four Ibis roles behind `SCOPE_openid`, which is broader
  still. Nothing in ViscoSuite drives this endpoint (no configuration, test, Larva scenario or console
  script references it), so the page is simply inert now. Override
  `browseJdbcTable.permission.rules` on the runtime to re-open specific tables.
- **A `LocalFileSystem` is confined to its `root`.** The `root` attribute is documented as the boundary
  all folders and files are relative to, but the Frank!Framework 10.3.0 `toFile` does not enforce it: an
  absolute filename skips the root (the `!result.isAbsolute()` guard) and a relative one is resolved
  against the root with no check on the result, so `..` escapes. Because
  `FileSystemActor.determineFilename` falls back to the input message when neither the `filename`
  attribute nor the `filename` parameter is set (and `determineDestination` does the same for move, copy
  and rename), the path is under the control of whoever sends the message: on an unmodified
  `frankframework/frankframework:10.3.0`, an `ApiListener` into a `LocalFileSystemPipe` with
  `root="/opt/frank/sandbox"` read `/etc/passwd`, created files in `/tmp`, overwrote a file outside the
  root and deleted one, all answering HTTP 200. ViscoLink now ships a classpath override of
  `org.frankframework.filesystem.LocalFileSystem` (`WEB-INF/classes` beats `WEB-INF/lib`) that routes
  both return paths of `toFile` through a containment check, comparing real paths when the lexical
  comparison says a path is outside so that a root reached through a symlink still contains its own
  files. Reported as frankframework/frankframework#12074 with PR #12075; that PR is opt-in and ships
  permissive, so ViscoLink makes the safe value the default instead and pins
  `application.security.filesystem.allowPathsOutsideRoot=false` in `DeploymentSpecifics.properties`
  (load-bearing: the F!F release carrying #12075 will ship it as `true`, and that file is loaded after
  `AppConstants.properties`). A `-D` system property still overrides, as the documented escape hatch.
  A `validate`-phase hash gate on the upstream source file fails the build if upstream changes it,
  `com.viscosiety.filesystem.LocalFileSystemOverrideCheck` refuses to start if the override is not the
  class that got loaded, and `VISCO-OVERRIDES.md` (checked in CI) records the removal condition.
- **The observer role is narrowed on two console endpoints** (`ConsoleEndpointRoleFilter`, declared in
  the runtime's `web.xml` on `/iaf/api/*`, so it runs after the console's Spring Security chain has
  authenticated the caller). For a caller without `IbisAdmin`, `IbisTester` or `IbisDataAdmin`:
  `GET /iaf/api/environmentvariables` (which shows the container environment, the system properties and
  every property unmasked) answers only `{"Application Constants":{"Global":{...}}}` with the keys the
  console frontend reads (version, server type, status page, poller interval, custom views, default
  datasource, Larva, schedules, Ladybug echo, Statistics settings); an answer that does not parse, has
  another shape or is larger than 8 MiB becomes an empty `Global`, and no `ETag` of the full answer is
  passed on. `POST /iaf/api/jdbc/liquibase` (changelog upload; in generate-SQL mode Liquibase resolves
  `<sqlFile path>` and `<include file>`, so the answer can carry server files) answers an empty 403.
  Both carry `@AllowAllIbisUserRoles` in the Frank!Framework 10.3 console backend, which no property
  narrows. `GET /iaf/api/jdbc/liquibase` (the changelog download) is unchanged. The old `/viscolink/...`
  paths are covered too (served in place at `/runtime`).

## [1.2.3] — 2026-11-21

### In short
- A REST endpoint that does not say which request parameters it uses now receives none of them,
  instead of all of them. Endpoints that list their parameters, or say they take all of them, work as
  before.

### Changed
- **`allowAllParams` defaults to `false`.** An `ApiListener` (and `TunnelApiListener`) that sets neither
  `allowedParameters` nor `allowAllParams` no longer copies query, form and multipart parameters into the
  session, and the framework's "SECURITY RISK: All path parameters and query parameters will be copied
  into the session" warning is gone for it. Path parameters (`uriPattern="orders/{id}"`) and the
  multipart body part (`multipartBodyName`) still arrive. `allowedParameters="a,b"` and
  `allowAllParams="true"` work as before; a configuration that relied on getting every parameter sets
  `allowAllParams="true"` on that listener. The Frank!Framework (10.3) defaults to `true`;
  `ApiListenerParamsDefault` (`springApiListenerDefaults.xml`) changes that.

## [1.2.2] — 2026-11-18

### In short
- Protection against the Java vulnerability CVE-2026-114938 ("Java4Shell"): every image now starts Java
  with the part that has the flaw switched off. It can only be abused on servers with certain recent
  processors, and no fixed Java 25 is published yet. Base64 encoding and decoding gets a little slower.

### Security
- **`-XX:-UseBASE64Intrinsics` in every image's entrypoint** (runtime images and the store image). The
  flaw is a memory corruption in the JIT's Base64 code on x86-64 processors with AVX-512 VBMI. The flag
  is removed again when the base image moves to Java 25.0.5.1 or newer.

## [1.2.1] — 2026-11-13

### In short
- No change to how a runtime works. The release's component list now also names the servlet of the
  tunnel API, so a platform that sets up logins per servlet from that list knows it exists.

### Fixed
- **The release BOM's `base.servlets` lists `tunnelApi`.** Release 1.2.0 added the servlet but not its name
  in the list. A deployment that renders `servlet.<name>.*` settings for every listed servlet now renders
  them for `tunnelApi` too; decide there which login it gets (see `docs/tunnel-api.md`).

## [1.2.0] — 2026-11-13

### In short
- New: a runtime can serve its REST endpoints over HTTPS on an extra port, with its own certificate and its own
  login, and individual endpoints can be limited to that port. This is meant for callers that reach the runtime
  over a private network path instead of its public address. It is off until a certificate is configured; the
  Tunnel API page of the documentation has the settings.
- A hospital system that sends an HL7v2 message over MLLP again with the same message control id,
  for instance because an acknowledgement got lost, now gets that message processed and acknowledged again.
  Before, the second message was refused and the sender got an empty reply.
- Check two things in your MLLP configurations. If a pipeline used the message id (session key `mid`) as the
  message control id, for instance to fill MSA-2 of the acknowledgement, use `cid` instead (or read MSH-10
  from the message): `mid` is now a new id for every message. And do not use the receiver's
  `checkForDuplicates` on an MLLP receiver: by message id it no longer catches a resend, and by correlation
  id it skips the message without an acknowledgement, so the sender keeps sending it. A pipeline that must
  not process a message twice checks `cid` itself and still answers with an AA acknowledgement.
- When you upgrade: nothing changes if you run the image as it is. If you mounted your own Tomcat configuration
  with a port other than 8080, read the upgrade notes below first.

### Upgrade notes
- **Own `server.xml` with another port.** The image's routing rules now treat every Tomcat port other than 8080 as
  a tunnel port. If you mount your own `server.xml` with another HTTP or HTTPS port, that port answers 404 for
  every request after the upgrade, `/api` included. Serve the runtime on port 8080, or adapt the rewrite rules.
- **A servlet named `tunnelApi`** is now registered in every runtime, at `/tunnel-api/*`. It answers 404 to every
  request that did not arrive on a tunnel port. Do not use the name `tunnelApi` for a servlet of your own.

### Added
- **Tunnel API.** A settings file `/opt/frank/tunnel-api/connectors.properties` opens one HTTPS tunnel port per
  entry (`TunnelPortListener`). The tunnel-side servlet `tunnelApi` is set with `servlet.tunnelApi.authenticator`,
  `servlet.tunnelApi.securityRoles` and `servlet.tunnelApi.transportGuarantee`. The listener type
  `com.viscosiety.tunnel.TunnelApiListener` limits an endpoint to a tunnel port; the public address answers 404
  for it. The pack descriptor reports the feature `tunnel-api`. The image's rewrite rules route by arrival port.
  The settings and their limits are in `docs/tunnel-api.md`.

### Fixed
- **`MllpListener` no longer rejects a resent message control id.** It passed MSH-10 as the technical
  message id, and the Frank!Framework Receiver counts deliveries per message id in its process status
  cache (also after a successful delivery); with `maxRetries` forced to 0 for a listener that cannot
  redeliver, the second message with the same MSH-10 was treated as a redelivery ("has a problematic
  history; aborting processing") and no pipeline ran. Each delivery now gets its own technical id (a UUID,
  session key `mid`) and MSH-10 is the correlation id (session key `cid`, the correlation id in the error
  store and Ladybug). A message without MSH-10 (also when MSH-10 is blank) gets no correlation id;
  session key `cid` then holds the message id. `checkForDuplicates` with
  `checkForDuplicatesMethod=MESSAGEID` no longer matches a resent message.
- **The message control id is cleaned before use.** MSH-10 comes from the sender and reaches logs, the
  session and Ladybug: control characters (CR, LF, ESC, ...) become `?` and it is cut at 199 characters,
  the HL7 v2.7 length of MSH-10.
- **`MllpListener` never answers with an empty frame.** When there is nothing to send back (the pipeline
  returned nothing, or the receiver skipped the message) it logs a warning with the control id, never the
  message, and closes the connection without a reply, as it already did on a pipeline error; a sender then
  retries. A message the receiver skipped as a duplicate (`checkForDuplicates`) gets its own warning.

## [1.1.0] — 2026-11-11

### In short
- The runtime now runs on Java 25. You do not have to change anything; an instance gets it when it moves to
  this release.
- A page of your own that calls the instance's API through the old `/viscolink` address works again when you
  are signed in. Everyone signs in to the runtime once more after the update.
- Image tags ending in `-health` are no longer published; pull the same image by its version or `latest` tag
  instead.
- Each release now comes with release notes that start with a short summary like this one.

### Added
- **`viscobase` knows the ViscoForge console's paths.** The rule set aliases `/viscoforge` to
  `/console` like `/viscolink` → `/runtime` (a 404 on a runtime without the console), the
  landing page shows an "Open console" card when `components.json` lists `console`, and
  `META-INF/viscolink-version.properties` names the Frank!Framework version the core was built
  against, so viscoForge's build can check its own pin (component model M2).
- **Release notes travel with the release.** `CHANGELOG.md` is published as
  `viscosuite-release-<version>-notes.md` beside the release's component list, and each version section
  starts with `### In short`, a plain-language summary. `scripts/ci/check-changelog.sh` checks the headings
  on every pipeline and, on a release tag, that the tagged version has its summary and `[Unreleased]` is empty.

### Changed
- **The images run on Java 25** (`tomcat:11.0.14-jre25`; was `-jre21`, same Tomcat). Frank!Framework
  10.3.0 itself ships and is tested on Java 25. The pipeline builds and tests on JDK 25 too, so the
  tests run on the Java the images run. The artifacts are still compiled for Java 21
  (`maven.compiler.release` unchanged), so they keep running on a Java 21 runtime.
  The Java 25 base image ships no `curl` (the Java 21 one did), so both images install it: the
  component fetcher, the health checks and the image smoke test call it.

### Removed
- **The `-health` image tag aliases** (`<sha>-health`, `latest-health`) of viscorunner and viscolink;
  nothing reads them since the ViscoFoundry portal runs releases (component model M4). The images and
  their `<sha>`, `<version>`, `latest` tags are unchanged.

### Fixed
- **A signed-in page that calls the API by its old `/viscolink` path gets its session again.** Since
  the move to `/runtime` (2026-10-28) the session cookie was scoped to `Path=/runtime`, so a browser
  never sent it to `/viscolink/...`; the rewrite served such a call in place at `/runtime/api/...`
  without a session and the API answered 401 (found live: a configuration's hosted page fetching
  `/viscolink/api/...`). The `/runtime` context now sets its session cookie site-wide (`Path=/`) under
  its own name, `RUNTIMESESSIONID`, so it never travels next to the other webapps' `JSESSIONID`.
  Everyone signed in to the runtime signs in once more after the update. `RuntimeSessionCookieScopeTest`
  runs a real Tomcat with the image's rewrite rules and context settings and a path-aware cookie jar.
- **CI: a tag and a main pipeline on the same commit no longer break each other.** The per-arch
  image intermediates are named `<sha>-<pipeline id>-amd64` / `-arm64` (were `<sha>-amd64`), so one
  pipeline's `cleanup:arch-tags` cannot delete the halves the other is still assembling (the v1.0.0
  tag pipeline lost its amd64 images to the main pipeline's cleanup).
- **`PackVersionTest` follows the pom.** It compared the filtered `pack-version.properties` with a
  literal `1.0.0-SNAPSHOT`; surefire now passes `project.version`, so a version bump does not fail
  the test stage.
- **CI publish fails closed.** `published_sha` lost curl's exit status in a pipeline, so a registry or network
  error read as "not published" and the publish lost the conflict check (the registry still refused a duplicate
  with duplicates off); it now tests each call's own status. In the CI scripts (`scripts/ci/`) the job token
  reaches curl through a 0600 config file, never the command line (`write-release-bom.sh`,
  `cleanup-packages.sh`). Found while building viscoForge's copy of these scripts (component model M2).

## [1.0.0] — 2026-11-04

### In short
- ViscoSuite is delivered as a base runtime plus separately versioned components (the healthcare pack, the
  FHIR store). A release is a fixed, checked set of them, so two installations of one release run exactly
  the same software.
- A platform can now see when a running instance really serves: each configuration reports when it has
  started or closed.
- Hosted pages that you make public no longer ask for a login.

### Added
- **Components and releases.** Every Java component of ViscoSuite is a versioned Maven artifact in
  this project's GitLab package registry: `com.visco:viscolink` (the core WAR and its `classes` jar),
  `com.visco:viscolink-pack-health` (the health pack's overlay zip) and `com.visco:viscostore` (the
  store WAR). Each `main` commit publishes `A.B.C-<pipeline id>`, a tag `vA.B.C` publishes `A.B.C`,
  and a release BOM `com.visco:viscosuite-release:<version>` (JSON) pins every file's sha256, the
  `viscobase` image digest and the Postgres image digest. Old main-commit versions are cleaned up
  (the newest 10 per package stay; releases stay forever).
- **`viscobase`**, a new image: Tomcat + the Frank!Framework webapp at `/runtime` + the component
  fetcher, no pack, no store. `/opt/frank/bin/fetch-components <list>` downloads the components a
  list names (`file://` or registry URLs), verifies every byte against the list's sha256, unpacks
  overlays and writes `/opt/frank/components/MANIFEST`; `place-components` (also run by the
  entrypoint at every start) copies them into Tomcat. The fat images `viscorunner` and `viscolink`
  are `viscobase` plus components fetched at build time; `viscolink:…-core` is `viscobase` itself.
- `GET /api-service/pack` (and ViscoFlow's `/flow-api/pack`) report `release` and `components[]`
  (`id`, `kind`, `version`) from the fetcher's manifest; a runtime without one reports `null` and `[]`.
- Each configuration reports its lifecycle as Kubernetes `Normal` events on the pod
  (`ConfigurationStarted`, `ConfigurationClosed`, `ConfigurationStartFailed`, each naming the
  configuration), and the pack descriptor's `features` gains `lifecycle-events`, so a platform can
  tell when a running instance actually serves. Disable with
  `viscolink.kubernetes.lifecycle-events.enabled=false` (the descriptor keeps reporting the
  feature when the switch is off: it says what the build can do, not whether it is on).

### Changed
- One two-stage `viscorunner/Dockerfile` (`viscobase`, `fat`); the `PACK` and `STORE` build arguments
  are gone, a fat build takes `COMPONENTS_LIST`. The global Tomcat context (`conf/context.xml`)
  declares `jdbc/viscolink`, `jdbc/ladybug` and `jdbc/viscostore` on every image (each created lazily
  at its first lookup; the Frank!Framework never lists a datasource it has not looked up).
- The landing page reads the pack and the release from `components.json` next to it instead of
  words baked at image build; the store-only image shows the core's words.
- Both packs' demo configurations ship in every image under `/opt/frank/demo-configurations/health/`
  and `/opt/frank/demo-configurations/core/` (was: one set at the root, per image).
- The module version (`ViscoLinkModule.IMPLEMENTATION_VERSION`, the core pack's version) follows the
  Maven build instead of a constant.

### Removed
- `viscorunner/conf/context-none.xml` and `context-viscostore.xml` (now one `context.xml`), the pack
  identity files `WEB-INF/pack.properties` (identity lives in `HealthPack.java` / `CorePack.java`),
  the separate `viscolink:-core` image build.

### Fixed
- The release BOM and the publish idempotency check compute a package file's sha256 from the served bytes when the Packages API has none (GitLab 19.4 stores only md5/sha1 for Maven files).
- `HealthClasspathIT` no longer fails on a versioned build: the core WAR's own `viscolink-<version>.jar`
  is compared without its version (CI builds at `A.B.C-<pipeline id>` since the component model M1).
- Hosted pages (`/webcontent/`) follow their own authenticator setting only. The ViscoLink
  tool-page filter counted them as tool pages and demanded the console login on top, so
  `servlet.WebContentServlet.authenticator=NONE` (public pages) still answered 401. With the
  default authenticator nothing changes: the pages stay behind the same login.
- A git-loaded configuration (`GitClassLoader`) no longer answers a resource lookup for a folder
  unless the name ends with `/`, like Frank!Framework's jar class loaders. A request for a hosted
  page folder without the trailing slash (`/webcontent/<config>/<folder>`) therefore never serves
  a listing of the folder's files: today it answers 404; with a Frank!Framework that serves folder
  welcome files (frankframework/frankframework#11829) it redirects to `<folder>/`.

## [0.22.0] — 2026-11-01

### Changed
- Frank!Framework moved from the nightly `10.3.0-20260924.042323` to the `10.3.0` release, and
  Ladybug to `4.1-20261005.165608`, the build the 10.3.0 release depends on.
- The health pack's classes moved to their own namespace, `com.viscosiety.pack.health.{fhir,mllp,pipes,hl7util}`
  (for example `com.viscosiety.pack.health.pipes.Hl7v2ToXmlPipe`, `com.viscosiety.pack.health.fhir.FhirListener`).
  **Breaking:** the old names (`com.viscosiety.fhir.FhirListener`, `com.viscosiety.mllp.MllpListener`,
  `com.viscosiety.mllp.MllpSender` and `com.viscosiety.pipes.{Hl7v2ToXmlPipe,XmlToHl7v2Pipe,FhirFormatPipe,FhirValidatorPipe}`)
  no longer load: a configuration that still uses one fails to start with a `ClassNotFoundException`. Change the
  `className` to the new name (same class, same attributes); a configuration that uses the new names needs this
  release or later. `com.viscosiety.pipes` now holds core pipes only.
- Neutral web paths: the Frank!Framework webapp is served at `/runtime` and the FHIR store at
  `/fhir-store`. The old `/viscolink` and `/viscostore` keep working: a Host-level `RewriteValve`
  serves API calls, POSTs and scripts on the old paths in place and sends a browser page load
  (GET, `Accept: text/html`) to the new address with a 302 (the session cookie is scoped to the new
  path). The health pack's `viscostore.fhir.base.url` default, the landing page, the ViscoLink home
  page, the store tester's links, the compose files, the demo tools and configurations, the
  scripts and the healthchecks use the new paths. Filesystem paths (`/opt/frank/webapp-overlay/viscolink`),
  datasource names (`jdbc/viscolink`), image names and property names are unchanged.

### Fixed
- The runner image's shared Kubernetes client (used to report a failed web application start) is
  now fully hidden from the web applications: all its libraries are relocated and it uses the JDK
  HTTP client, so no Vert.x or Netty sits on Tomcat's shared class loader. With 10.3.0 an
  unrelocated copy stopped the runtime at start ("VertxHttpClientFactory not a subtype"); the shared
  copy can now differ from the one inside a web application, and a test fails if the packaged jar
  exposes any library class or service registration.

### Added
- Connection pools that the Frank!Framework builds itself (datasources declared in `resources.yml`)
  now fail a borrow after a wait limit instead of waiting forever when the pool is full. The limit
  is `transactionmanager.jdbc.connection.maxWait`, in seconds, default 30; `0` or lower waits
  without limit (the previous behaviour). A borrow that times out fails with DBCP's "Timeout
  waiting for idle object" error, so a pipe takes its exception path and the console's JDBC pages
  answer an error. Pools defined in Tomcat (`context.xml`) keep their own `maxWaitMillis`; the
  Narayana setup is not changed. One log line per pool shows its limit. See
  frankframework/frankframework#11966 and #11967.
- The suite's own pages (the landing page, the ViscoLink home and the flow viewer) can show a
  deployment's own names and colours: `brand-loader.js` reads a `brand.json` (`productName`,
  `names.link/store/suite/company`, `colors.primary/dark`) from `/brand/brand.json` (landing page)
  or `/viscolink/brand/brand.json` (ViscoLink pages), served from a mounted directory
  (`/usr/local/tomcat/webapps/ROOT/brand`, `/opt/frank/webapp-overlay/viscolink/brand`). Without
  one, nothing changes.
- The pack descriptor reports the rule engines' versions as `engines` (`{"lemma": "0.10.0"}`),
  read from the loaded engine jar's manifest, so a client that checks rules with its own copy of
  an engine can tell when the two differ.
- The runner images carry Lemma's native library at /opt/frank/native/ (LEMMA_JNI_LIBRARY), built for the image's architecture.
- `com.viscosiety.pipes.LemmaPipe` (core): evaluates business rules written in
  [Lemma](https://lemma.run) from a rules file in the configuration. Each `<Param>` is a `data`
  input of the spec; the result comes back as XML (or JSON) and, with `resultSessionKeyPrefix`,
  per rule in the session. A rule without an answer (a Lemma veto) takes the `veto` forward;
  missing data and a spec that does not load fail. Offline only: LemmaBase imports are refused.
  Uses `com.lemmabase:lemma-engine` 0.10.0 (JNI).
- Vertical packs: a pack SPI in the core (`com.viscosiety.pack`, discovered through
  `META-INF/services/com.viscosiety.pack.PackDescriptor`) with `CorePack` as the default, a
  descriptor served at `GET /viscolink/api-service/pack` (bearer JWT only, settings
  `servlet.pack.authenticator` and `servlet.pack.securityRoles`) and at
  `GET /viscolink/flow-api/pack` (ViscoFlow, console session), and the subject identifier
  (`patientId` for health) read from the descriptor instead of hardcoded.
- `packs/health` (`viscolink-pack-health`): the healthcare specifics as a pack, laid over the core
  WAR as a webapp overlay (FHIR facade servlets, MLLP, the HL7v2/FHIR pipes, their defaults, the
  `patientid` Ladybug column, the demo configurations and the `hl7util`/`fhirutil`/`demo` tools).
- Image tags `:<sha>-health` and `:latest-health` (the same manifest as the unsuffixed tags),
  and `viscolink:<sha>-core` / `:latest-core`, the core without a pack or ViscoStore.
- `viscorunner/docker-compose.core.yml` runs the core image; `viscorunner/postgres/init-ladybug.sql`
  creates Ladybug's database for the stacks without ViscoStore.
- The pack descriptor (`/api-service/pack`, `/flow-api/pack`) ends with `features`, the core's
  capabilities by name (`["lemma"]` from this release), so clients can tell what a runner image carries.

### Changed
- Runner log files are kept for 30 days: rolled Frank!Framework log files older than 30 days are
  deleted at each rollover (a third log4j2 configuration file, `/opt/frank/log4j/log4j4retention.xml`,
  added to `log4j.configurationFile`), and Tomcat's access log and its own daily files keep 30 days
  (were: unlimited and 90). The security, heartbeat, leak and Ladybug logs keep
  `log.minor.maxBackupIndex` rolled files (new property, default 4) instead of `log.maxBackupIndex`.
- One `viscorunner/Dockerfile` with the build arguments `PACK` (`health` | `core`) and `STORE`
  (`viscostore` | `none`) builds every runner image; CI builds the matrix from it.
- The `viscolink` image now carries `server.xml` and the viscorunner jar, like the combined image.
- Tomcat's `conf/context-viscosuite.xml` and `conf/context-viscolink.xml` are now
  `conf/context-viscostore.xml` and `conf/context-none.xml`; `STORE` picks the file.
- The demo configurations moved to `packs/health/demo-configurations`; the core ships a one-adapter
  `echo` demo in `viscolink/demo-configurations`.
- The `util/*` tools moved to `packs/health/util/`.
- Ladybug records the subject identifier in a `subjectid` column; the health pack adds its own
  `patientid` column.
- `customViews.names` in the core's `DeploymentSpecifics.properties` appends the pack's views through
  `pack.customViews.names`.
- HAPI FHIR bumped to `8.12.1` in ViscoStore (from `8.6.0`; Spring Boot 3.5.15, FHIR core 6.9.12) and
  in the health pack (from `8.8.1`). ViscoStore is re-synced with hapi-fhir-jpaserver-starter
  `image/v8.12.0-2`: clinical-reasoning 4.13.0, Spring AI 1.1.8 (was a milestone), Spring Security
  6.5.11, and the starter's CVE pins (logback, embedded Tomcat, PostgreSQL driver). An existing
  ViscoStore database upgrades in place on start (Hibernate adds the new tables and columns; checked
  against a Postgres database written by the 8.6.0 image). Behaviour changes that come with it: CORS no
  longer allows credentials by default (`hapi.fhir.cors.allow_Credentials` defaults to `false`; CORS
  itself is now off, see Security), the actuator's liveness group no
  longer includes readiness, and `inline_resource_storage_below_size` is now
  `binary_storage_minimum_binary_size` (the old setting has done nothing since HAPI 7). The health
  pack's class path loses FHIR core's RDF libraries (Jena, Titanium, libthrift) and gains OkHttp 5,
  Okio and the Kotlin standard library.

### Removed
- `viscorunner/Dockerfile.viscolink`, replaced by `Dockerfile` with `STORE=none`.
- `PackDescriptor.propertyDefaults()`: a pack's own `DeploymentSpecifics.properties` supplies its defaults.
- The FHIR facade servlets, MLLP and the HAPI libraries from the core WAR; the health pack carries them.

### Fixed
- ViscoStore's `ValueSet/$expand` works without Hibernate Search (the default) instead of
  answering 500 "HSEARCH800001: Hibernate Search was not initialized". The starter registered
  HAPI's full-text search service unconditionally while leaving Hibernate Search off, and HAPI's
  terminology code takes that service for "Hibernate Search is on"; it is now registered only
  with `spring.jpa.properties.hibernate.search.enabled=true`, so HAPI expands from the database
  (whole CodeSystems, listed concepts, `is-a` and `property = value` filters). A text filter
  (`$expand?filter=`) is refused with 400 while Hibernate Search is off, because HAPI would
  ignore it and answer every code (`ExpandTextFilterGuard`). Known HAPI limit: its database
  `is-a` leaves out the concept itself; list it explicitly. Covered by `TerminologyExpansionIT`
  and `TerminologyExpansionWithHibernateSearchIT`.
- The demo stack (`docker-compose.yml` + `docker-compose.demo.yml`) deploys `/viscolink` again.
  `viscorunner/demo-conf/context.xml` replaces the image's Tomcat context but lacked the
  `jdbc/ladybug` datasource that 0.9.0 added to `conf/context-*.xml`, so the deploy failed with
  `unable to find resource [jdbc/ladybug]`. `DockerfileContractTest` now checks that every context
  declares `jdbc/ladybug` and that the demo context declares every datasource of the context it replaces.

### Security
- The Frank!Console's file viewer and log directory listing read only the log directory
  (`/usr/local/tomcat/logs`). `FileViewer.permission.rules` in `catalinaAdditional.properties`
  allowed all of `/opt/frank`, which holds the mounted secrets, the keystores, the
  configurations and the databases, so any console user with an Ibis role could list and
  download those files. `/opt/frank/secrets`, `/opt/frank/keystores` and the rest of
  `/opt/frank` are now denied explicitly, ahead of the log directory's allow rule.
  `FileViewerPermissionRulesTest` checks the rules as Frank!Framework evaluates them.
- ViscoStore's `POST /fhir/StructureMap/$compile` now requires the same HTTP Basic
  login as the rest of the FHIR API. `FmlCompileFilter` was registered ahead of
  Spring Security's filter chain, so it never got the login check; it now runs
  after it. `FmlCompileSecurityIT` covers the endpoint and fails when a filter
  that is not on its allow-list is mapped ahead of the security chain. Clients
  that already send credentials (the demo loader does) see no change.
- ViscoStore's CORS is off by default. It used to answer every origin, and with
  `allow_Credentials: true` (application.yaml up to the HAPI 8.12.1 bump) a web
  page on any site could read the store through a browser that held a ViscoStore
  login. Nothing calls the store from another origin (ViscoLink calls it
  server-to-server; the tester and the Swagger UI are same-origin), so the
  `hapi.fhir.cors` block is now commented out; to let a browser app call it,
  list that app's origins there. `allow_Credentials: true` with the origin `"*"`
  (also the default when no origin is listed) now stops the store at startup
  (`CorsSettingsGuard`). Covered by `CorsSecurityIT`, `CorsOptInIT` and
  `CorsSettingsGuardTest`.
- ViscoStore's subscription websocket (`/viscostore/tester/websocket`) and its actuator
  endpoints other than health now require the store's login. The DispatcherServlet is
  mapped at `/tester`, so both live under `/tester/**`, which `SecurityConfig` left open for
  the tester UI: the websocket accepted anonymous connections, and exposing more actuator
  endpoints (as application.yaml's comment offers) would have published metrics and
  Prometheus data without a login. Health (`/tester/actuator/health`, also reached through
  the `/actuator/health` redirect) and the tester UI stay public. The old `/actuator/health`
  rule never matched and is gone. Covered by `TesterPathSecurityIT`.

## [0.20.0] — 2026-09-25

Headless Larva test runs, combined OIDC and Basic API access, and a stateful OAuth2 console
login. Built on Frank!Framework nightly `10.3.0-20260924.042323`. This release predates the
vertical-pack split (the `packs/health` module, the `-core` and `-health` image tags and
`viscorunner/docker-compose.core.yml`), which is on `main` and listed under [Unreleased].

### Added
- `LarvaRunServlet` (bearer-gated `/api-service/larva/runs`) runs Frank!Framework Larva
  scenarios for a configuration and serves JSON results headlessly. `POST {configuration,
  execute?, timeoutMs?}` returns 202 with a runId; `GET …/runs/{runId}` serves per-scenario
  and per-step results with expected-vs-actual. Gated like `ConfigRefServlet`:
  `servlet.larvaRun.authenticator=bearer` + `servlet.larvaRun.securityRoles=<tenant role>`.
  Scenario root, resolved through the configuration's own classloader:
  `<clone>/<repoSubdir>/larva` for git-loaded configurations (ref and commit reported, never
  pulled; `commit` becomes null with a "clone moved during the run" message when HEAD moved
  mid-run), `<DirectoryClassLoader directory>/larva` for castings, else
  `<configurations.<name>.directory or configurations.directory>/<name>/larva`. A directory
  `execute` matches that directory only (not `OrdersIn-rejects` for `OrdersIn`); an `execute`
  that does not exist is a 400. Refused on `dtap.stage=PRD`. One run at a time per instance,
  bounded by a suite deadline of max(4 x timeoutMs, 15 min) checked between scenarios; the
  last 20 runs are kept. Beyond the spec's document shape: `scenarios[].messages[]`
  (`{level, text}`, the failure reasons Larva records without a diff -- timeouts, send
  errors, missing `x.className` -- clipped, never a stack trace), a synthetic `cleanup` step
  for "messages left on actions after the scenario", and `messagesDropped` (run-level
  `messages` are capped at 200). The document is clipped incrementally to 1 MiB while it
  runs (first scenarios keep their detail, `clipped: true`).
- `GitClassLoader` gains `getResourceDir()` and `currentCommit()` accessors to support
  loading Larva scenarios from the configuration's git tree.
- Combined OIDC + Basic API access: the `OAuth2Authenticator` override gains
  `allowBasicAuthentication` and `basicUsersFile` (a `YmlFileAuthenticator`
  user list), so the users of that file are accepted with HTTP Basic on the
  same chain that serves the Keycloak login and bearer tokens. API clients
  without credentials get a 401 naming every accepted scheme; browsers still
  get the login redirect. Basic callers are authenticated per request and
  never receive a session.
- Hosted webcontent pages can call the tenant API with the user's console login:
  same-origin `/api/*` requests from a browser that holds the console's OIDC
  session are authenticated with that session instead of being answered with
  the tenant API chain's `WWW-Authenticate: Basic` challenge (which made the
  browser pop its native credentials dialog on every `fetch('/api/...')` from a
  webcontent page). External API callers are unchanged -- any request carrying
  an `Authorization` header, or without an OIDC session, goes through HTTP Basic
  as before. Limited to same-origin requests (`Sec-Fetch-Site`, with an
  `Origin`/`Referer` fallback) so the session cookie cannot be replayed cross-site;
  only active when the console authenticates with OAUTH2; opt out with
  `viscolink.api.sessionAuth=false`.

### Changed
- Frank!Framework bumped from `10.3.0-20260902.042323` to nightly `10.3.0-20260924.042323`
  (frankframework master `1dcb19c2`; an intermediate bump to `10.3.0-20260910.042327` preceded
  it). The `OAuth2Authenticator` override still matches the upstream file (unchanged since
  `e3803c17`); only its tracking note moved.
  No Java bump: the framework's artifacts are still compiled for JDK 21 —
  JDK 25 is only needed to build the framework itself (Frank!Doc, Javadoc).
- The parent pom now declares the Apache License 2.0 (`<licenses>`), so the published artifact
  metadata carries the licence.

### Fixed
- The `OAuth2Authenticator` override no longer drops bearer authentication.
  It had been derived from Frank!Framework master, where bearer support has
  since moved out of that class, so `allowBearerAuthentication=true` was
  silently ignored on the console chain and bearer callers of `/iaf/api`
  (the portal, the agent's console tools) were refused. The override now
  tracks the source of the consumed nightly (currently `10.3.0-20260924.042323`,
  frankframework `1dcb19c2`) and is pinned by a test that the chain carries
  the bearer filter.
- Deep links into OAuth2-protected pages no longer land on the application
  root after the IdP login. The Frank!Framework applies a STATELESS session
  policy to every security chain, which discards both the originally
  requested URL (Spring Security derives a `NullRequestCache` from it) and
  the login itself — so any direct link, a `/webcontent/<configuration>/...`
  page especially, redirected to `/` after Keycloak, and every follow-up
  request re-ran the whole redirect dance. ViscoLink temporarily ships a
  patched `OAuth2Authenticator` as a `WEB-INF/classes` override (servlet-spec
  precedence over the framework jar) that makes only the interactive login
  chain stateful; bearer/API callers are unaffected. Delete the override once
  the consumed `frankframework.version` carries the upstream fix.
- `LarvaRunServlet`'s JSON run document no longer loses two Larva failure reasons.
  A failed compare's real reason (XMLUnit's diff text, or "Exception during XML
  diff: ..." when even the malformed-but-identical case can't be parsed) is now
  kept as the step's `message` instead of being overwritten by Larva's generic
  "Step '...' failed"; `JsonTestExecutionObserver.stepMessageFailed` records it
  and `finishStep` no longer clobbers an already-recorded reason. A scenario file
  that fails to load entirely (e.g. an `include=` that does not resolve --
  `ScenarioLoader` resolves includes relative to the scenario file's own folder)
  used to be silently dropped, with the run document only saying "no scenarios
  found ..."; `LarvaRunner` now forwards `LarvaTool`'s ERROR/WARNING messages
  produced while loading scenarios as run-level messages, and the "no scenarios
  found" message itself now hints at an unresolved include as a cause.

## [0.10.0] — 2026-09-04

Native bearer authentication. The Frank!Framework's `OAuth2Authenticator`
gained `allowBearerAuthentication`
([frankframework/frankframework#11542](https://github.com/frankframework/frankframework/pull/11542)):
one security chain now serves both the interactive browser login and
stateless bearer-JWT callers, which retires most of ViscoLink's proxy layer.

### Removed — BREAKING
- The Bearer-only `/api-service/*` proxy servlets: reload, adapters, adapter
  control, test-pipeline, warnings, ladybug reads and stubbed-run.
  Programmatic callers now present a bearer JWT to the native endpoints
  directly — `/iaf/api`, `/iaf/ladybug/api` and `/flow-api` — on the same
  chain the browser login uses. Migration requires a Frank!Framework build
  containing #11542 and
  `application.security.console.authentication.allowBearerAuthentication=true`;
  note that bearer authorities are the raw token roles (`roleMappingFile` is
  browser-login-only machinery), so service tokens must carry the F!F console
  roles, with the `audience` attribute available for tenant containment.
- Two `/api-service` servlets stay, each without a native equivalent:
  `ConfigRefServlet` (git ref switching via `GitClassLoader`) and
  `AgentApiServlet` (when a deployment hands `/api/*` to a tenant-facing
  HTTP-Basic authenticator, the gateway's internal forward is the only route
  that keeps platform bearer access working).

### Changed
- Frank!Framework bumped to nightly `10.3.0-20260902.042323`, the first
  nightly carrying #11542.
- Operational note for OAuth2/bearer deployments: prefer configuring
  `jwkSetUri` and omitting `issuerUri` on authenticators — the issuer-based
  decoder performs a blocking OIDC-discovery call during webapp startup, so a
  transient identity-provider timeout can wedge the whole context; the
  jwkSetUri-based decoder is lazy.

## [0.9.1] — 2026-09-03

### Fixed
- The `github-release` tag-pipeline job is now actually runnable and
  diagnosable: it runs on the tagged runners, fails fast with an actionable
  message when `GITHUB_TOKEN` is not injected (Protected variables need a
  protected `v*` tag pattern), treats an already-existing release as success,
  and pins the release to the pipeline's commit so mirror lag cannot land the
  tag elsewhere.
- Quickstart papercut: the demo overlay self-fetches the Nictiz FHIR
  validation packages before the runner starts, so a fresh clone boots the
  strict nl-core intake without a manual download step.

## [0.9.0] — 2026-09-03

First public preview — the feature-complete preview of the 1.0 line.
v1.0.0 lands together with Frank!Framework 10.3 GA.

### Added
- `nl-core-intake` reference flow: FHIR R4 / nl-core intake with synchronous
  validation (422 + OperationOutcome on refusal), inbound-zone tagging and
  guaranteed delivery with error-store parking.
- `FhirFormatPipe`: FHIR-aware XML↔JSON conversion with the target mimetype
  configurable per deployment, per session key, or per message via `<Param>`.
- `fhir-delivery` reference flow: asynchronous guaranteed FHIR delivery with
  in-flight format conversion.
- `demo-traffic`: scheduled generator streaming valid and deliberately failing
  HL7v2, FHIR R5 and R4 nl-core messages through the reference flows.
- Dormant facet instrumentation in the FHIR intakes (property-gated), for
  operator consoles that index business facets.
- `FhirValidatorPipe`: parse-level failures now refuse on the `failure` forward
  with an OperationOutcome; new `failOnUnknownProfiles` attribute (default
  false — resources may claim profiles no package is loaded for).
- `FhirValidatorPipe` package-backed profile validation: `validationPackages`
  loads FHIR NPM packages (.tgz), so profile claims resolve and resources are
  validated against them. The demo runs the nl-core intake with the Nictiz
  nl-core + zib2020 packages (CC0, fetched by
  `viscorunner/fhir-packages/download-packages.sh`); a
  `nl-core-patient-nonconformant` traffic variant — valid base R4, missing the
  nl-core name-qualifier extension — demonstrates exactly what it adds.

### Changed
- Kubernetes lifecycle events now come from the Frank!Framework's own
  `KubernetesEventPublisher` (frankframework-kubernetes) — the viscolink
  implementation this design originated from is removed, which also stops
  duplicate Warning events on clusters. Disable with
  `management.kubernetes.events.enabled=false`. The Tomcat-tier
  `ContextFailureEventPublisher` (viscorunner) is unaffected.
- Demo configurations follow explicit conventions (no markup in XML attributes,
  payloads in files, XSLT text in element content).
- Ladybug debug reports use a dedicated datasource so journeys of failed
  transacted messages survive the rollback.
