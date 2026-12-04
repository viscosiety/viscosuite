# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## Build Commands

```bash
# Build all modules and install to local repo (required before docker compose up --build)
./mvnw install -pl viscolink,packs/health,viscostore
./mvnw package -pl viscorunner -DskipTests
# viscorunner's package also stages target/components/ (the store WAR and the health overlay zip) and the
# local components lists target/components-suite.list / target/components-viscolink.list (file:// URLs
# + sha256), which the fat stage of the Dockerfile fetches from. CI writes the same lists with registry URLs.

# Or in one step:
./mvnw install -pl viscolink,packs/health,viscostore && ./mvnw package -pl viscorunner -DskipTests

# WARNING: copy-dependencies and unpack in viscorunner always resolve from .m2/ (not the reactor).
# Always run `mvn install` for viscolink, packs/health and/or viscostore before building viscorunner,
# otherwise stale .m2/ artifacts end up in the Docker image.
# Never run `mvn package -pl viscorunner` alone after changing viscolink, packs/health or viscostore.

# Run unit tests
./mvnw test -pl viscolink
./mvnw test -pl packs/health
mvn test -pl viscostore

# viscorunner integration tests (after the install above): the class-path oracle HealthClasspathIT,
# the staging layout, and the launcher ITs that run the health pack from its overlay
./mvnw verify -pl viscorunner

# Run unit + integration tests (maven-failsafe-plugin)
mvn verify -pl viscostore

# Run a single test
mvn test -pl viscostore -Dtest=ClassName#methodName

# Build and start with Docker Compose (host port 8180 → container 8080)
cd viscorunner && docker compose up --build
# Other stacks: docker-compose.viscolink.yml (health pack, no ViscoStore), docker-compose.core.yml (core, no pack)
```

Before running `docker compose up`, create `viscorunner/secrets/credentials.properties` (mounted at `/opt/frank/secrets/credentials.properties` inside the container). See `catalinaAdditional.properties` for the credential factory configuration.

## Bumping Frank!Framework (or ladybug, HAPI)
A bump changes the WAR's class path, and `HealthClasspathIT` compares it against the frozen golden `viscorunner/src/test/resources/golden/health-webapp-libs.txt` by exact jar name. CI's `test` job runs that IT (and `PackOverlayLayoutIT`) on every merge request, so a bump MR is red until the golden is updated by hand:

1. Change the version in lock-step, everywhere it is declared: `frankframework.version` in the root `pom.xml`, `viscolink/pom.xml` and `packs/health/pom.xml`; `ladybug.version` in `viscolink/pom.xml` and `packs/health/pom.xml`; for HAPI, `hapi.version` in `packs/health/pom.xml` (the pack's HAPI jars are in the golden; viscostore's `hapi-fhir` parent is the store's own pin and does not touch it, see "Bumping the store's HAPI" below; the root `hapi.version` only feeds viscorunner's test-scope HAPI client and follows the store). The pack's `provided` jars must be the exact versions the WAR ships. The Kubernetes client in `viscorunner/pom.xml` (shaded onto Tomcat's common.loader for ContextFailureEventPublisher) does NOT follow the WAR: the shade relocates every library it carries, so the webapps never see it. Keep it that way -- an unrelocated copy leaked its `HttpClient$Factory` registration into the WAR's lookup and stopped the runtime at start with "VertxHttpClientFactory not a subtype" (live 2026-11-01). `SharedJarIsolationIT` fails on any unrelocated class or service registration in the packaged jar.
2. See the diff: `./mvnw -q clean install -pl viscolink,packs/health -DskipTests && ./mvnw -q verify -pl viscorunner -Dit.test=HealthClasspathIT,PackOverlayLayoutIT` (viscostore must be in `.m2/` too, `install` it as well if it is not). The assertion prints the golden and the actual jar set (and names any jar that is in both the WAR and the overlay); compare them.
3. Edit the golden BY HAND, only the lines the bump legitimately changes (version strings, a transitive that appeared or went away); never regenerate it, a bump IS a deliberate class-path change and is reviewed line by line. Name those lines in the MR description, then re-run step 2 until green. A new transitive that the WAR already ships is reported as "jars in BOTH": declare it `provided` in the pack's "core WAR's libraries" block (with the WAR's version when the BOM does not manage it; HAPI 8.12 did this with jgit), do not add it to the golden. The overlap check compares exact file names, so for a NEW jar also check the golden for the same artifact in another version.
4. Refresh `FrankConfig.xsd` (three copies) with `viscorunner/scripts/update-frankconfig-xsd.sh`.

**Frank!Framework built from an upstream commit.** When a fix is on F!F `master` but in no published release or nightly (`master-nightly` on GitHub/Nexus stopped at 10.4.0-20261024), use a build from the mirror `public-applications/frankframework`: its nightly pipeline (`mirror.gitlab-ci.yml` in `public-applications/frankframework-ci`) fast-forwards `master` from GitHub and publishes the new head to the mirror's public package registry as `<A.B.C>-<yyyyMMdd>.<sha9>` (commit date, UTC). Run it by hand on `master` with `FF_REF=<commit>` for a specific commit. `viscolink/pom.xml` and `packs/health/pom.xml` list that registry as repository `frankframework-mirror`, so the version resolves locally and in CI. Only the F!F modules viscolink, the health pack and ViscoForge use are built (`FF_MODULES` in the pipeline file): add one there when a pom starts using another F!F artifact. ViscoForge needs the same repository in its root pom. First used 2026-11-23: `10.4.0-20261123.aad5ad9fb`; 2026-11-25 `10.4.0-20261124.5c3a3c474`; since 2026-11-26 `10.4.0-20261125.5e30e4cbe`. The `5c3a3c474` build had upstream regression #12031 (`IbisManager` never got its `IbisContext`, every configuration reload threw a NullPointerException); ViscoSuite worked around it with a temporary `IbisManagerContextWiring`, removed with the move to `5e30e4cbe`, which carries the upstream fix (#12106). `DraftRefSwitchIT` is what proves reloads work. Builds of that registry from 2026-11-25 on carry the Frank!Doc (`-P attachFrankDoc`, pinned Frank!Doc snapshot builds); its configuration schema lists only the modules in `FF_MODULES`. Go back to a published release or nightly as soon as one carries the fixes.

## Bumping the store's HAPI
viscostore is a fork of [hapi-fhir-jpaserver-starter](https://github.com/hapifhir/hapi-fhir-jpaserver-starter); the comment above `hapi.fhir.jpa.server.starter.revision` in `viscostore/pom.xml` names the starter tag it is synced with. To bump: (1) three-way merge every file the starter changed under `src/main` between the synced tag and the new one (base = old tag, ours = viscostore, theirs = new tag; `git merge-file` per file); our own code lives outside the starter's files (`com.viscosiety.*`, `config/TesterPathConfig`, `contrib/tester`), so conflicts are few. Two starter files carry ViscoSuite changes that a merge must keep: `AppProperties` (`validate_resource_status_for_package_upload=false`) and `StarterJpaConfig` (`fullTextSearchSvc` only with `spring.jpa.properties.hibernate.search.enabled=true`; see "ViscoStore terminology" below). In `application.yaml` keep ours for `spring.security`, `spring.mvc.servlet.path`, the single `hapi.fhir.tester` block (the starter moved it to the end; two blocks = duplicate key, startup fails), the commented-out `hapi.fhir.cors` block (CORS is off on purpose; the starter enables it for `"*"`) and the `VISCOSTORE_JDBC_*` placeholders. (2) Port the starter's pom version moves by hand (our pom diverged). Our own pins there: `postgresql_version` (never below what the store shipped) and `tomcat_embed_version` (the HAPI 9.0.0 parent pins an embedded Tomcat older than its own Spring Boot is built for; check both when the parent moves, and drop a pin the parent has caught up with). Also carry over what HAPI changed in its tester (`hapi-fhir-testpage-overlay`: diff the two versions' `-sources.jar` and the `WEB-INF/templates` of the two wars) into our fork `com.viscosiety.contrib.tester` and our template copies. Spring Boot renames auto-configuration classes between majors and ignores an unknown name in `spring.autoconfigure.exclude` without a word: check every name in `application.yaml` and `src/test/resources/application-test.yaml` against the new jars. (3) Fix our own code against API changes (`./mvnw -pl viscostore verify`). (4) The schema: the store runs `hibernate.hbm2ddl.auto: update` and has never run HAPI's migrator (no `FLY_HFJ_MIGRATION` table), so new tables and columns appear on start and dropped indexes stay. Read `HapiFhirJpaMigrationTasks` for the versions in between, and prove the upgrade on Postgres: the previous `viscostore` image writes data, the new WAR starts on the same database and reads and writes it. (8.12.1 to 9.0.0, checked 2026-12-04: the schema dump was identical before and after, and 8.12.1 still ran on the database afterwards.) With the HAPI 9 parent `-DskipTests` no longer skips the store's integration tests: add `-DskipITs`.

## Architecture

This is a Maven multi-module project for an integration platform whose first market is healthcare (HL7v2 and FHIR): a market-neutral core (`viscolink`) with the healthcare specifics as a pack (`packs/health`). The modules are built in reactor order: `viscolink` → `packs/health` (with `packs/health/util/hl7util`) → `viscostore` → `viscorunner`.

### viscolink (Frank!Framework WAR)
An integration middleware layer based on Frank!Framework (version pinned by `frankframework.version` in `viscolink/pom.xml`), deployed at `/viscolink`.

- **Frank!Console / Ladybug debugger**: `/viscolink/iaf/` (auth disabled in LOC stage)
- **No healthcare code**: the FHIR facade servlets, MLLP and the HL7v2/FHIR pipes live in the health pack (see "Packs" below), not in this WAR.
- **Business rules**: `com.viscosiety.pipes.LemmaPipe` (core, every image) evaluates a Lemma rules file from the configuration through `com.lemmabase:lemma-engine` (JNI; pinned, upgrade together with viscoFoundry's portal engine once its Lemma tools exist (viscoFoundry spec 2026-10-14, M2); the viscorunner pom unpacks the same version, `DockerfileContractTest` checks it. `com.viscosiety.pipes` holds core pipes only (the health pack's pipes live under `com.viscosiety.pack.health.pipes`, see below). viscoFoundry's Healthcare → Core check treats everything under `com.viscosiety.pack.health.` as healthcare and still lists the four OLD pipe names by hand (they no longer load, but an old configuration may still name them), so a new core pipe in `com.viscosiety.pipes` is fine; a new HEALTH class goes under `com.viscosiety.pack.health`.
- **Console endpoint roles**: `com.viscosiety.security.ConsoleEndpointRoleFilter` (declared in `web.xml` on `/iaf/api/*`, so it runs after the console's programmatic Spring Security filter and sees the caller's `ROLE_<role>` authorities) narrows two endpoints the Frank!Framework opens to every Ibis role (`@AllowAllIbisUserRoles`). A caller without IbisAdmin, IbisTester or IbisDataAdmin gets `GET /iaf/api/environmentvariables` reduced to `{"Application Constants":{"Global":{...}}}` with only `FRONTEND_KEYS` (+ `customViews.<id>.name/url/target`), the keys the console frontend reads at every page load (a 403 there would toast "Forbidden"); anything unparseable or over 8 MiB = an empty `Global`. `POST /iaf/api/jdbc/liquibase` answers an empty 403; the GET (download) is untouched. On a framework bump, re-grep the console frontend for the `Application Constants` keys it reads and update `FRONTEND_KEYS`. `ConsoleEndpointRolesIT` proves it in a real runtime at `/runtime` with the image's rewrite rules.
- **Connection pool wait limit**: `com.viscosiety.jdbc.WaitingPoolingDataSourceFactory` (core, every image) gives every framework-built pool a borrow wait limit (`transactionmanager.jdbc.connection.maxWait`, seconds, default 30, `0` = none). `PoolWaitLimitPostProcessor` (`springPoolWaitLimit.xml`, registered by `ViscoLinkModule`) swaps bean `dataSourceFactory` only when its class is exactly `PoolingDataSourceFactory` (springTOMCAT.xml), never the Narayana one. `PoolWaitLimitPostProcessorTest.theFrameworkStillDeclaresPoolingDataSourceFactory` fails if a framework bump renames that bean. Remove both classes once the framework has its own setting (frankframework/frankframework#11967).
- **ApiListener parameter default**: `allowAllParams` is `false` unless a listener sets it (or `allowedParameters`); the framework's own default is `true`. `ApiListenerParamsDefault` (`springApiListenerDefaults.xml`, registered by `ViscoLinkModule`) is one `BeanPostProcessor`: on a new `ApiListener` whose value is still null it sets `false`; on any not yet refreshed context (a `Configuration`, then each `Adapter`, which since F!F 10 is a Spring context of its own whose beans are the listeners) it adds itself. Registering it only on the configuration context does nothing (found by the IT). The digester creates a listener through Spring before it applies the XML attributes, so the configuration's own attributes win (`ApiListenerParamsDefaultIT` proves it on a real runtime). Remove once the framework defaults to false.
- **Configurations** are not part of the WAR: they are loaded from `/opt/frank/configurations/` at runtime (outside the image, so they can be updated without rebuilding), or from git. Reference configurations live with the pack that owns them: `packs/health/demo-configurations/` for health, `viscolink/demo-configurations/echo/` (one neutral adapter) for the core.

**CI resolves through the Maven proxy:** `.mvn/settings.xml` (CI only, `-s` in `MAVEN_CLI_OPTS`) has one `mirrorOf *` to `https://maven.viscosiety.com/maven`, Reposilite on the NAS (runbook in viscoFoundry `docs/ops/maven-proxy.md`), which serves `org.frankframework` from the F!F mirror, `com.visco` from this project's registry and the rest from Central and F!F's Nexus, and keeps everything it fetched. LAN only: a CI job on a runner outside the LAN cannot resolve anything. When the proxy is down, CI builds fail; remove the mirror for an emergency build. A new upstream repository in a pom is NOT used by CI until the proxy's `configuration.shared.json` proxies it too.

**The Maven jobs run in our own image:** `$CI_REGISTRY_IMAGE/ci-build` (`ci/build-image/Dockerfile`: Maven, Java 25, Node 22, pnpm, curl, jq, unzip), so no job installs tools. The `ci-image` jobs build it for both processor types, only when `ci/build-image/` changes. Its tag is `sha-` plus the first 12 characters of the Dockerfile's sha256 and is written in `.gitlab-ci.yml` as `CI_BUILD_IMAGE_TAG`: after any change to the Dockerfile run `sh scripts/ci/check-ci-image.sh --print` and put the value there in the same merge request (the `test` job fails otherwise). The tag must not be plain hex: the registry clean-up rule deletes plain hex tags after 7 days.

**Integration test classes run side by side:** failsafe in `viscorunner/pom.xml` runs `it.parallel.classes` classes at once (default 3; CI passes `IT_PARALLEL_CLASSES`, 2; `-Dit.parallel.classes=1` runs them one after another, for a clean log when one fails). Tests inside a class still run in order. Every runtime class starts its own runtime with its own settings, free ports and temporary folders, and only reads `target/`; keep a new integration test that way (no fixed port, no file written under `target/`), or it will fail only when run beside another.

**Maven note:** `frankframework-parent` is imported as a BOM (not used as `<parent>`) because the upstream bundle cannot be used as a Maven parent in external projects. The health pack's pom imports it the same way.

### packs/health (the healthcare pack)
Jar `viscolink-pack-health` plus the overlay zip that carries it into the image. It brings `com.viscosiety.pack.health.fhir` (the FHIR facade servlets), `com.viscosiety.pack.health.mllp`, the pipes `com.viscosiety.pack.health.pipes.{Hl7v2ToXmlPipe,XmlToHl7v2Pipe,FhirValidatorPipe,FhirFormatPipe}`, and the reference configurations in `packs/health/demo-configurations/`.

**Namespace rule (2026-10-28, design `docs/design/2026-10-28-health-pack-namespace-design.md`):** every pack class lives under `com.viscosiety.pack.health`. The seven old names (`com.viscosiety.fhir.FhirListener`, `com.viscosiety.mllp.{MllpListener,MllpSender}`, `com.viscosiety.pipes.{Hl7v2ToXmlPipe,XmlToHl7v2Pipe,FhirFormatPipe,FhirValidatorPipe}`) were deprecated subclasses for one day and were removed on 2026-10-29, once no tenant configuration used them: they no longer load. Nothing of the pack may go back into the old packages (`LegacyClassNamesTest` fails).

**HL7v2 → FHIR flow** (the `hl7v2-to-fhir` demo configuration):
1. `HL7v2-over-HTTP` receives an HTTP POST on its `ApiListener` (`uriPattern` `hl7v2`, served at `/viscolink/api/hl7v2`); the MLLP adapter takes the same messages on port 2575
2. It forwards to the `HL7v2ToFHIR` adapter via `IbisLocalSender`/`JavaListener`
3. `PutInSessionPipe` extracts the patient id (PID.3) and, from MSH.9, the trigger event and the stylesheet name; a `SwitchPipe` rejects unsupported events
4. `XsltPipe` applies `xslt/<fhir.target.version>/<MSG.1>_<MSG.2>.xslt` (for `r4`: ADT A01/A02/A03/A04/A08/A11/A13, SIU S12 to S15)
5. The stylesheet maps MSH → MessageHeader, PID → Patient, PV1 → Encounter into a FHIR R4 transaction Bundle; `FhirValidatorPipe` validates it and the adapter POSTs it to ViscoStore

### viscostore (HAPI FHIR JPA Server WAR)
A full HAPI FHIR JPA Server 9.0.0 (Spring Boot 4, Spring Framework 7, Hibernate 7) for persistent FHIR R4 storage, deployed at `/viscostore` (a fork of hapi-fhir-jpaserver-starter, see "Bumping the store's HAPI").

Key endpoints:
- FHIR REST API: `/viscostore/fhir`
- Tester UI: `/viscostore/tester/`
- Swagger UI: `/viscostore/fhir/swagger-ui/index.html`
- MCP (Model Context Protocol) Streamable HTTP: `/viscostore/mcp/messages`
- Health (public, for probes): `/viscostore/tester/actuator/health` (`/viscostore/actuator/health` redirects there)

**ViscoStore terminology** runs without Hibernate Search (off unless `spring.jpa.properties.hibernate.search.enabled: true`). `ValueSet/$expand` then expands from the database: whole CodeSystems stored in the store, listed concepts, `is-a` and `property = value` filters. Not without Hibernate Search: other filter operators (a clear 400), text filters (`$expand?filter=`, refused with 400 by `ExpandTextFilterGuard` because HAPI would silently ignore them), background pre-expansion, `_text`/`_content`, large terminologies. HAPI's database `is-a` leaves out the concept itself (HAPI 8.12.1 bug; list the root concept too); `TerminologyExpansionIT` pins it and fails when a HAPI release fixes it. `TerminologyExpansionWithHibernateSearchIT` covers the other side of the switch.

`spring.mvc.servlet.path=/tester` puts everything the DispatcherServlet serves under `/tester`: the tester UI, the actuator and HAPI's subscription websocket (`/tester/websocket`). `SecurityConfig` keeps the tester UI and health public and requires the login for the rest of `/tester/actuator/**` and the websocket (first matching rule wins; `TesterPathSecurityIT`). A new DispatcherServlet endpoint is public until a rule says otherwise.

Main configuration file: `src/main/resources/application.yaml`

**MCP integration** (`ca.uhn.fhir.jpa.starter.mcp`): exposes FHIR resources and CDS Hooks as MCP tools via Spring AI. The `McpFhirBridge` wraps the `RestfulServer`; `McpCdsBridge` is conditional on `hapi.fhir.cdshooks.enabled=true`.

**Default datasource** is H2 in-memory (`jdbc:h2:mem:test_mem`). For Docker/production, override via environment variables (`SPRING_DATASOURCE_URL`, etc.) to PostgreSQL.

### viscorunner (Docker packaging module)
A `<packaging>jar</packaging>` module (it shades the Kubernetes event-publisher jar) that assembles the deployable images. It:
1. Copies both WARs (version-stripped) to `target/`
2. Copies JDBC drivers (postgresql, h2) to `target/drivers/` — placed at Tomcat's `common.loader` so both WARs share them without bundling drivers inside either WAR
3. Unpacks the health pack's overlay zip to `target/packs/health/` (for the launcher ITs), stages the demo sets `target/demo/{health,core}/`, the component files `target/components/` and the two local components lists
4. Builds Tomcat 11 / JRE 25 Docker images from ONE two-stage `Dockerfile`: stage `viscobase` (Tomcat + `runtime.war` + the fetcher; no pack, no store — the commercial runner and `viscolink:…-core`) and stage `fat` (`viscobase` + the components a list names, fetched and placed at build time: `viscorunner` = store + health pack, `viscolink` = health pack). `--target fat --build-arg COMPONENTS_LIST=target/components-suite.list`

**Key runtime directories inside the container:**

| Path | Content |
|---|---|
| `/opt/frank/configurations/` | Frank!Framework XML configurations |
| `/opt/frank/demo-configurations/{health,core}/` | Both packs' demo sets, baked into every image; never loaded unless mounted over `/opt/frank/configurations` |
| `/opt/frank/webapp-overlay/viscolink/` | The PreResources dir of `/runtime`: a pack's `WEB-INF/lib` and `WEB-INF/classes` (placed by `place-components`; the dir keeps its old name until M4 of the component model) |
| `/opt/frank/webapp-overlay/console/` | The PreResources dir of a ViscoForge console (`/console`), empty here |
| `/opt/frank/components/` | What `fetch-components` fetched: `webapps/<context>.war`, `overlay/<target>/`, `MANIFEST`, `components.json`; on the platform an emptyDir filled by an init container |
| `/opt/frank/bin/{fetch-components,place-components}` | The fetcher (download, sha256, unzip, manifest) and the placer (copies into Tomcat at build and at every start) |
| `/opt/frank/drivers/` | JDBC drivers (shared via `common.loader`) |
| `/opt/frank/native/liblemma_jni.so` | Lemma's JNI library for the image's architecture (`LEMMA_JNI_LIBRARY` points at it) |
| `/opt/frank/secrets/credentials.properties` | Credentials file (mount from secret) |
| `/opt/frank/resources/` | Frank!Framework shared resources |
| `/opt/frank/testtool/` | Larva test scenarios |

### Tunnel API (HTTPS tunnel ports, 2026-11)
`com.viscosiety.viscorunner.tunnel.TunnelPortListener` (shared jar, `server.xml`) opens one HTTPS tunnel port per valid entry of `/opt/frank/tunnel-api/connectors.properties` (parsed by `TunnelPortSettings`) and publishes the ports as the system property `visco.tunnel.api.ports`. In viscolink: `TunnelApiServlet` (`/tunnel-api/*`, settings `servlet.tunnelApi.*`), `com.viscosiety.tunnel.TunnelApiListener` (refuses a request that did not arrive on a tunnel port), `TunnelOnlyApiFilter` (clean 404 and OpenAPI on the public `/api`), `TunnelPorts`. `rewrite.config` routes by arrival port: port 8080 is the public port, every other port is a tunnel port, and its first line must be `RewriteCond %{SERVER_PORT} !^8080$` (no comment lines in that file). Never use `getServerPort()` to decide whether a request came in on a tunnel port (it comes from the `Host` header); use `getLocalPort()` against `visco.tunnel.api.ports`. Settings contract and limits: `docs/tunnel-api.md`.

### Packs (the pack descriptor, the health pack and the image matrix)
The healthcare specifics are a pack (design: `docs/design/2026-10-07-vertical-packs-design.md`). Milestone 1 (the descriptor) and milestone 2 (the module split and the image matrix) shipped; the viscoForge, viscoFoundry and public-sector milestones are later.

- **Where things live**: the core WAR (`viscolink`) holds the SPI (`com.viscosiety.pack`, discovered through `META-INF/services/com.viscosiety.pack.PackDescriptor`), `CorePack` and nothing healthcare. `packs/health` (`viscolink-pack-health`) holds `com.viscosiety.pack.health.{fhir,mllp,pipes}`, `springFhir.xml`/`springMllp.xml`, the FHIR console script, the FHIR/MLLP property defaults, the `patientid` Ladybug column, `HealthPack` and `HealthPackModule` (`com.viscosiety.pack.health`), `demo-configurations/` and `util/{hl7util,fhirutil,demo}`. `hl7util` is a standalone CLI module (`mvn package -pl packs/health/util/hl7util`) that no image stages.
- **Package rule**: a class in `com.viscosiety.pack` is core; packs use `com.viscosiety.pack.<id>`. A pack uses only `PackDescriptor`, `SubjectIdentifier` and `ConsoleView` from the core (it compiles against `viscolink:classes` with scope `provided`), and nothing in the core names the pack. The core cannot test-depend on the pack, so core tests use the mirror `HealthValuesPack`; discovery by services file is tested in the pack.
- **Registry rule**: always read the pack through `PackRegistry.get()`. No pack on the class path gives `CorePack` (subject `subjectId`), exactly one gives that one, two throw `IllegalStateException` naming the ids, and a pack whose `frankOwnedPaths()` are malformed throws too. All of that fails at console-security start (`ConsoleSecurityRegistrar.afterPropertiesSet`), not on the first request; the result is cached per JVM.
- **Endpoints**: `GET /viscolink/api-service/pack` (bearer JWT only, `PackServlet`; settings `servlet.pack.authenticator` and `servlet.pack.securityRoles`, fail-closed 401 without the roles) and `GET /viscolink/flow-api/pack` (ViscoFlow, console session). Same JSON (`PackJson`); nothing about the pack is public and no secret belongs in a descriptor. The JSON ends with `features` (`CoreFeatures.ALL`, append-only names; `lemma` = `LemmaPipe` is present; `lifecycle-events` = configurations publish their start/close/failed-start Kubernetes events) and `engines` (`CoreEngines.versions()`, e.g. `{"lemma": "0.10.0"}`: each engine's version read from its loaded jar's manifest, never a constant; an unreadable one is left out). viscoFoundry compares `engines.lemma` with its portal engine and shows a difference, so a Lemma upgrade here without one in viscoFoundry is visible.
- **The subject identifier is `patientId` for health. Never hardcode it again; read `PackRegistry.get().subject()`.** Ladybug: `SubjectMetadataFieldExtractor` plus the SpEL entries in `springIbisTestToolVisco.xml`. ViscoFlow: `FlowController.subjectFilter` (`patientFilter` stays as an alias for one release) and the JS, which reads the descriptor at load. `SubjectIdentifier` has two labels: `metadataLabel` (Ladybug's column title, "PatientId") and `displayLabel` ("Patient"; the JSON key is `label`).
- **A pack's `DeploymentSpecifics.properties` only ADDS keys the core's file does not define.** `propertyDefaults()` is gone from the SPI; the pack's file is merged next to the core's by the Frank!Framework, and on a clash Tomcat's resource-set order decides, which is not a contract (`HealthDefaultsTest` pins the rule). Tenant `StageSpecifics`, environment and system properties still win.
- **Ladybug column rule**: the core owns `subjectid` (changeSet `LadybugCustom:5`); a pack owns the column of its own `metadataName` in `ladybug/DatabaseChangelog_Pack.xml`, which the core's changelog includes with `errorIfMissing="false"`. The health pack adds `patientid` (`LadybugHealth:1`) under a negated `columnExists` `MARK_RAN` precondition, so databases that got the column from the old core changeSet are left alone. Never edit the core's changelog for a pack column.
- **Console views and scripts**: `consoleViews()` is informational, it mirrors the pack's `customViews.*` keys. The core's file says `customViews.names=viscoLink,${pack.customViews.names:-}`, but deployers that set `customViews.names` themselves (the compose files, viscoFoundry's manifests) bypass it and must list a pack's views. The FHIR UI is a script, not a view: the pack's build patches the console's `index.html` and the overlay serves it from `WEB-INF/classes/console/`.
- **The overlay zip and the class path**: `viscolink-pack-health:zip:overlay` is exactly `/opt/frank/webapp-overlay/viscolink/` (`WEB-INF/lib` = the pack jar plus the libraries the WAR lacks, `WEB-INF/classes/console/index.html`). **Never add a `compile` dependency the WAR ships to a pack's pom; mark it `provided`.** `HealthClasspathIT` (viscorunner, golden `health-webapp-libs.txt`, frozen: edit by hand, never regenerate) is the oracle: WAR libs ∪ overlay libs = the golden's jars (the 430 the one WAR had before the split; 420 since the HAPI 8.12.1 bump, which dropped FHIR core's RDF libraries), and the intersection is empty. Four class-path pins in `viscolink/pom.xml` keep the WAR's own versions.
- **Images and releases**: see "Releases and the component registry" below. CI publishes `viscobase:<sha>`/`:<version>`/`:latest` (no pack, no store; `/pack` answers `core` with `release` and an empty `components`), `viscorunner` (health + store) and `viscolink` (health) built `FROM viscobase` with the components fetched from the registry, `viscolink:…-core` = `viscobase` under another name, and `viscostore` (store-only). The landing page reads `components.json`; `BuildInfo` does not carry the pack.

### Releases and the component registry (the component model, M1, 2026-11)
Design: viscoFoundry `docs/superpowers/specs/2026-11-04-component-model-design.md` (the Suite-side note is `docs/design/2026-11-04-component-delivery-design.md`).
- **A component is a Maven artifact** in this project's package registry: `com.visco:viscolink:<v>` (war + `classes` jar), `com.visco:viscolink-pack-health:<v>:zip:overlay`, `com.visco:viscostore:<v>:war`. Published by CI only (`scripts/ci/publish.sh`, `deploy:deploy-file` of the exact staged bytes, after the ITs). Never `mvn deploy` by hand.
- **Version**: `scripts/ci/version.sh`. A tag `vA.B.C` publishes `A.B.C` and MUST equal the poms' `A.B.C-SNAPSHOT` base; a main commit publishes `A.B.C-<pipeline id>`. CI runs `versions:set -DprocessAllModules` (the modules have no common parent). After a release, bump every pom to the next `-SNAPSHOT` (`./mvnw org.codehaus.mojo:versions-maven-plugin:2.18.0:set -DnewVersion=A.B+1.0-SNAPSHOT -DprocessAllModules=true -DgenerateBackupPoms=false`) in its own MR.
- **The release BOM** `com.visco:viscosuite-release:<v>` (one JSON file, `viscorunner/release/viscosuite-release.template.json` filled by `scripts/ci/write-release-bom.sh`): the sha256 the registry reports per package file, the `viscobase` manifest digest, the `postgres:16` digest at release time. viscoForge's release names a Suite release; the portal renders instances from a release. `base.servlets` lists the runtime's own `servlet.<name>.*` names (`pack` included: `PackServlet` is in the core WAR). A new servlet with its own `servlet.<name>.*` settings is added to that list in the template in the same change (`tunnelApi` was missed in 1.2.0); `ReleaseTemplateTest` pins the list.
- **Release notes** are `CHANGELOG.md`, published by `release:bom` as `viscosuite-release-<v>-notes.md` beside the BOM and shown to users by the ViscoFoundry portal (ViscoForge republishes the file with its own release). Every change goes under `## [Unreleased]`. A version section starts with `### In short`: a few plain sentences on what changes for a user and whether they must do anything (no class names, file paths, customer or host names); the engineer detail follows in the usual `### Added/Changed/Removed/Fixed` lists. To release: rename `## [Unreleased]` to `## [A.B.C] — <date>`, make sure it starts with `### In short`, and leave an empty `## [Unreleased]` above it. Before tagging, run `CI_COMMIT_TAG=vA.B.C sh scripts/ci/check-changelog.sh` on the release commit: the pipeline runs the same check only once the tag exists. `scripts/ci/check-changelog.sh` (first line of the `test` job) fails a tag whose section or summary is missing, or whose `[Unreleased]` still has content.
- **The fetcher** (`viscorunner/src/scripts/fetch-components`): list line `<id> <kind> <version> <url> <sha256> <deployAs>` after `release <version>`; `war` → `webapps/<deployAs>.war`, `overlay` → unzip into `overlay/<target>/` (`deployAs: overlay/<target>`), `container` → recorded only. Token from `COMPONENT_REGISTRY_TOKEN` (Deploy-Token) or `CI_JOB_TOKEN` (Job-Token) through a 0600 curl config, never printed. Fails closed. Same script at image build, in the platform's init container and in the casting bake.
- **Registry settings** (set at M1 rollout): Maven duplicates OFF (a version is immutable), a protected-package rule for `com/visco/*` (Maintainer pushes); anonymous pull of a public project's packages is what `release:bom` proves every pipeline (the Standard edition fetches without a token).
- **Cleanup**: `scripts/ci/cleanup-packages.sh` (job `cleanup:packages`, only on a schedule with `PACKAGE_CLEANUP=1`) deletes a package version only when ViscoFoundry does not list it AND it is older than 30 days. The list comes from the portal, `GET https://foundry.viscosiety.com/api/releases/supported` (public, release numbers only), and covers the portal's allow-lists, the releases instances run and every component version those releases use (a ViscoForge release downloads its health pack and store from here). An unreadable or empty list deletes nothing. Schedule pipelines run no other job (`when: never` in the shared rules). Until 2026-11-23 it kept "releases + the newest 10 pre-releases", which deleted pre-releases ViscoForge 1.3.0 to 1.4.1 still needed.

A dependency change regenerates THIRD-PARTY-NOTICES.md (`sh scripts/third-party-notices.sh` after a build); CI's `test` job fails otherwise (it keeps the regenerated file as the job artifact `viscorunner/target/THIRD-PARTY-NOTICES.md`). A Renovate dependency merge request fails `test` until the file is regenerated on its branch. New licence names go in `legal/licence-names.properties`, texts in `legal/licences/`.

## Configuration Files

| File | Purpose |
|---|---|
| `viscolink/src/main/resources/DeploymentSpecifics.properties` | Frank!Framework base properties (instance name, configuration names, classpath loaders) |
| `packs/health/src/main/resources/DeploymentSpecifics.properties` | The health pack's property defaults (MLLP identity, FHIR target version, ViscoStore base URL); add-only |
| `viscolink/src/main/resources/StageSpecifics_LOC.properties` | Local-stage overrides (auth disabled, `NotificationProcessorApi.active=true`) |
| `viscolink/src/main/resources/StageSpecifics_STUB.properties` | Stub overrides for testing |
| `viscorunner/src/scripts/catalinaAdditional.properties` | Tomcat `catalina.properties` additions (shared for both WARs: log dir, DTAP stage, credential factory, classpath) |
| `viscorunner/conf/context.xml` | The one Tomcat global context: `jdbc/viscolink`, `jdbc/ladybug`, `jdbc/viscostore`, each from env and created at its first JNDI lookup |
| `viscorunner/release/viscosuite-release.template.json` | The release BOM's static part (component ids, kinds, `deployAs`, `requires`, `servlets`, `properties`); `ReleaseTemplateTest` ties `pack-health.properties` to the pack's `DeploymentSpecifics.properties` keys |
| `viscostore/src/main/resources/application.yaml` | All HAPI FHIR / Spring Boot settings |

## Smoke Tests

Integration smoke tests for viscostore are IntelliJ HTTP Client `.rest` files in `viscostore/src/test/smoketest/`. They must be run sequentially (later tests depend on IDs created by earlier ones). Requires IntelliJ Ultimate. Configure the target server in `http-client.env.json`.
