# Licence tables for THIRD-PARTY-NOTICES.md

Read by `scripts/ThirdPartyNotices.java` (run through `scripts/third-party-notices.sh`).

- `licence-names.properties`: a licence name or URL as a pom writes it, lowercased, mapped to an
  SPDX id. Java properties format: escape spaces and `:` in keys with a backslash.
- `third-party-overrides.properties`: `groupId\:artifactId=<SPDX expression>` for a library whose
  pom names no licence or a wrong one; `file\:<jar file name>=<SPDX>` for a jar without Maven metadata.
  Say in a comment line above each override where the licence was read.
- `licences/<SPDX id>.txt`: one canonical text per id used, from https://github.com/spdx/license-list-data
  (`text/<id>.txt`), copied once by a person; nothing is fetched during a build. A few libraries use a
  licence that has no SPDX id (`LicenseRef-*`); their text is copied verbatim from the library's own
  jar or from the project's own licence page (the override comment says which). One exception:
  `LicenseRef-Oracle-JSR225.txt` names the JSR 225 specification licence and points to its published text, because
  the jar that needs it carries no copy (see its override comment).
