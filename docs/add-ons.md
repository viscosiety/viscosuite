# Add-ons

An add-on adds web applications, classes, servlets and properties to a ViscoSuite runtime without changing
ViscoSuite. It is delivered as components: files that the runtime's fetcher downloads, checks against their
sha256 and places before Tomcat starts (`/opt/frank/bin/fetch-components`, then `place-components` at every
start). This page lists what an add-on may use. Within one release line (for example every 2.0.x release),
ViscoSuite keeps each of these working from one release to the next; a line change (2.0 to 2.1, which follows
a Frank!Framework minor) may change them, and the changelog says how.

A working example is in `examples/add-on/`: one web application with one page, one overlay jar with one servlet
behind a gate, and one property. CI builds it on every main commit and release tag and checks it on the base
image (`scripts/ci/smoke-add-on.sh`), so a ViscoSuite change that breaks an extension point fails ViscoSuite's own
pipeline.

## The components list

The fetcher reads a list with one header line and one line per component:

```
release <version>
<id> <kind> <version> <url> <sha256> <deployAs>
```

A release list (JSON, published beside a release) carries the same facts per component, plus `servlets`,
`properties`, `requires` and `excludes`. An add-on's own release list holds ViscoSuite's components of the
release it builds on (`suiteRelease`) plus its own.

The example's list is made by `scripts/ci/add-on-list.sh`:

```
release example-<version>
example-web war <version> <url>/example-add-on-web.zip <sha256> example-add-on
example-overlay overlay <version> <url>/example-add-on-overlay.zip <sha256> overlay/runtime
```

## The extension points

### 1. A web application as its own context

`kind: war`, `deployAs: <context>`. The fetcher stores the file as `webapps/<context>.war` and Tomcat deploys it at
`/<context>`. Pick a context no other component of the release uses; ViscoSuite uses `runtime`, `fhir-store` and
`ROOT`. The file only has to be a zip of a web application: the example ships `example-add-on-web.zip` and the
fetcher stores it as `example-add-on.war`. The example answers at `/example-add-on/`.

### 2. An overlay into an existing context

`kind: overlay`, `deployAs: overlay/<context>`. The zip is unpacked and laid over the context's own files:
`WEB-INF/lib/*.jar` and `WEB-INF/classes/` join that web application's class path. For the runtime itself the
context is `runtime` (`deployAs: overlay/runtime`). Ship only what the context lacks: the runtime already
contains the Frank!Framework and its libraries, and a second copy of one of them on the class path is not
supported.

### 3. Servlet gates

A servlet in an overlay jar registers itself with the Frank!Framework: a class annotated `@IbisInitializer` that
implements the framework's `DynamicRegistration.Servlet` (for example by extending
`org.frankframework.http.AbstractHttpServlet`), giving its name and URL mapping. The framework only finds such
classes inside the `org.frankframework` package, so the class must live there (the example:
`org.frankframework.example.addon.ExampleAddOnServlet`). Map it under `/api-service/`: that prefix is left to
servlets that decide their own login. The example answers at `/runtime/api-service/example-add-on`.

The release list names the servlet in the component's `servlets` (the example: `exampleAddOn`). A platform that
runs the release renders its gate as `servlet.<name>.authenticator` and `servlet.<name>.securityRoles`. Check the
roles in the servlet as well, with a role nobody holds when `securityRoles` is not set: without its gate the
servlet must never answer.

### 4. Properties

The component's `properties` lists the property names the add-on defines (so tools can tell a defined name from
a typo). Defaults go in a `DeploymentSpecifics.properties` inside the add-on's jar: every copy on the class path is
loaded. Only ADD keys the core does not define; on a clash the order is Tomcat's, not a contract. An instance
overrides them like any other property (environment, `StageSpecifics_<stage>.properties`). The example defines
`example.addon.greeting`.

### 5. The core's classes

An overlay may compile against `com.visco:viscolink:<version>:classes` with scope `provided` (never ship them),
and against the Frank!Framework version that build was made with. That version is recorded in the core's
`META-INF/viscolink-version.properties` (`frankframework.version`); build the add-on on the same one. Only
classes the line documents as extension points stay stable within a line; anything else may change in any release.

## Version numbers

An add-on built for ViscoSuite `A.B.C` carries the same number, `A.B.C`. A fix to the add-on alone, on the same
ViscoSuite release, is `A.B.C.R` with R from 2 up (`A.B.C` counts as revision 1); `A.B.C.2` sorts after `A.B.C` and
before `A.B.(C+1)`. `scripts/ci/check-release-line.sh` checks these rules on a release tag.

## Trying it

```bash
./mvnw install -pl viscolink,packs/health,viscostore,examples/add-on -DskipTests -DskipITs
./mvnw package -pl viscorunner -DskipTests
docker build --target viscobase -t viscobase:local viscorunner/
sh scripts/ci/smoke-add-on.sh viscobase:local examples/add-on/target
```
