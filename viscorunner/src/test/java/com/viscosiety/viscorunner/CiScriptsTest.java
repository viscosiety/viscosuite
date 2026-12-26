/*
 * Copyright 2026 Viscosiety B.V.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.viscosiety.viscorunner;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

/** The CI shell scripts, run with sh against fixture trees (no GitLab, no network). */
class CiScriptsTest {

	static final Path REPO = Path.of("..").toAbsolutePath().normalize();
	static final String VERSION_SH = REPO.resolve("scripts/ci/version.sh").toString();

	record Run(int exit, String out, String err) {}

	static Run sh(Path cwd, Map<String, String> env, String... args) throws IOException, InterruptedException {
		assumeTrue(Files.isExecutable(Path.of("/bin/sh")), "needs /bin/sh");
		ProcessBuilder pb = new ProcessBuilder(args).directory(cwd.toFile());
		pb.environment().keySet().removeIf(k -> k.startsWith("CI_"));
		pb.environment().putAll(env);
		Process p = pb.start();
		String out = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
		String err = new String(p.getErrorStream().readAllBytes(), StandardCharsets.UTF_8);
		return new Run(p.waitFor(), out.strip(), err.strip());
	}

	static Path pomWith(String version) throws IOException {
		Path dir = Files.createTempDirectory("version-sh");
		Files.writeString(dir.resolve("pom.xml"),
				"<project><groupId>com.visco</groupId><artifactId>viscosuite-parent</artifactId><version>" + version + "</version></project>\n");
		return dir;
	}

	@Test
	void mainCommitsGetTheBaseAndThePipelineId() throws Exception {
		Run r = sh(pomWith("1.0.0-SNAPSHOT"), Map.of("CI_PIPELINE_ID", "4242"), "/bin/sh", VERSION_SH);
		assertEquals(0, r.exit(), r.err());
		assertEquals("1.0.0-4242", r.out());
	}

	@Test
	void aReleaseTagGetsItsOwnNumber() throws Exception {
		Run r = sh(pomWith("1.0.0-SNAPSHOT"), Map.of("CI_PIPELINE_ID", "4242", "CI_COMMIT_TAG", "v1.0.0"), "/bin/sh", VERSION_SH);
		assertEquals(0, r.exit(), r.err());
		assertEquals("1.0.0", r.out());
	}

	@Test
	void aTagThatDoesNotMatchThePomBaseIsRefused() throws Exception {
		Run r = sh(pomWith("1.1.0-SNAPSHOT"), Map.of("CI_PIPELINE_ID", "1", "CI_COMMIT_TAG", "v1.0.0"), "/bin/sh", VERSION_SH);
		assertNotEquals(0, r.exit());
		assertTrue(r.err().contains("v1.0.0") && r.err().contains("1.1.0"), r.err());
	}

	@Test
	void aTagInAnotherShapeIsRefused() throws Exception {
		Run r = sh(pomWith("1.0.0-SNAPSHOT"), Map.of("CI_PIPELINE_ID", "1", "CI_COMMIT_TAG", "release-1"), "/bin/sh", VERSION_SH);
		assertNotEquals(0, r.exit());
		assertTrue(r.err().contains("vA.B.C"), r.err());
	}

	@Test
	void cleanupKeepsReleasesAndTheNewestTenMainVersions() throws Exception {
		StringBuilder in = new StringBuilder();
		for (int i = 20; i >= 1; i--) {                      // newest first
			in.append("2026-11-").append(String.format("%02d", i)).append("T00:00:00Z\t1.0.0-").append(i).append("\t").append(i).append('\n');
		}
		in.append("2026-10-01T00:00:00Z\t0.22.0\t99\n");    // a release, older than everything
		Path dir = Files.createTempDirectory("cleanup");
		Path input = dir.resolve("versions.tsv");
		Files.writeString(input, in.toString());
		Run r = sh(dir, Map.of("CLEANUP_DECIDE_ONLY", input.toString()), "/bin/sh", REPO.resolve("scripts/ci/cleanup-packages.sh").toString());
		assertEquals(0, r.exit(), r.err());
		List<String> deleted = r.out().lines().filter(l -> l.startsWith("delete ")).toList();
		assertEquals(10, deleted.size(), r.out());
		assertTrue(deleted.get(0).equals("delete 10 1.0.0-10") && deleted.get(9).equals("delete 1 1.0.0-1"), "the ten oldest main versions: " + deleted);
		assertFalse(r.out().lines().anyMatch(l -> l.startsWith("delete ") && l.contains("0.22.0")), "a release is never deleted");
		assertTrue(r.out().contains("keep 99 0.22.0 (release)"), r.out());
	}

	@Test
	void cleanupRefusesAKeepThatIsNotANumber() throws Exception {
		Path dir = Files.createTempDirectory("cleanup");
		Path input = dir.resolve("versions.tsv");
		Files.writeString(input, "");
		Run r = sh(dir, Map.of("CLEANUP_DECIDE_ONLY", input.toString(), "KEEP", "ten"), "/bin/sh", REPO.resolve("scripts/ci/cleanup-packages.sh").toString());
		assertEquals(2, r.exit());
		assertTrue(r.err().contains("KEEP must be a number"), r.err());
	}

	@Test
	void anUploadIsSkippedForTheSameBytesAndRefusedForOtherBytes() throws Exception {
		String lib = REPO.resolve("scripts/ci/lib/packages.sh").toString();
		for (String[] c : new String[][] {{"", "aa", "upload"}, {"aa", "aa", "skip"}, {"bb", "aa", "conflict"}}) {
			Run r = sh(REPO, Map.of(), "/bin/sh", "-c", ". " + lib + "; upload_decision '" + c[0] + "' '" + c[1] + "'");
			assertEquals(0, r.exit(), r.err());
			assertEquals(c[2], r.out());
		}
	}

	private Run publishedShaWithFakeCurl(long recordedSize, byte[] served) throws Exception {
		return publishedShaWithFakeCurl(recordedSize, served, "ok");
	}

	private Run publishedShaWithFakeCurl(long recordedSize, byte[] served, String mode) throws Exception {
		return publishedShaWithFakeCurl(recordedSize, served, mode, "x", null);
	}

	private Run publishedShaWithFakeCurl(long recordedSize, byte[] served, String mode, String token, Path argvLog) throws Exception {
		Path dir = Files.createTempDirectory("fakecurl");
		Path fixture = dir.resolve("fixture.bin");
		Files.write(fixture, served);
		Path curl = dir.resolve("curl");
		Files.writeString(curl, "#!/bin/sh\n"
				+ "out=''; url=''\n"
				+ "[ -z \"${CURL_ARGV_LOG:-}\" ] || for a in \"$@\"; do printf '%s\\n' \"$a\" >> \"$CURL_ARGV_LOG\"; done\n"
				+ "while [ $# -gt 0 ]; do case \"$1\" in --output) out=$2; shift 2 ;; --header|--config) shift 2 ;; -*) shift ;; *) url=$1; shift ;; esac; done\n"
				+ "emit() { if [ -n \"$out\" ]; then printf '%s\\n' \"$1\" > \"$out\"; else printf '%s\\n' \"$1\"; fi; }\n"
				+ "case \"$url\" in\n"
				+ "  */packages\\?*) " + ("fail-listing".equals(mode) ? "exit 22" : "not-json".equals(mode) ? "emit 'not json'" : "other-version".equals(mode) ? "emit '[{\"id\":7,\"name\":\"viscolink\",\"version\":\"9.9.9\"}]'" : "newline".equals(mode) ? "emit ''" : "empty".equals(mode) ? ": > \"$out\"" : "non-array".equals(mode) ? "emit '{}'" : "emit '[{\"id\":7,\"name\":\"com/visco/viscostore\",\"version\":\"1.0.0-1\"}]'") + " ;;\n"
				+ "  */packages/7/package_files*) " + ("fail-files".equals(mode) ? "exit 22" : "emit '[{\"file_name\":\"viscostore-1.0.0-1.war\",\"size\":" + recordedSize + ",\"file_sha256\":null}]'") + " ;;\n"
				+ "  */packages/maven/*) cp '" + fixture + "' \"$out\" ;;\n"
				+ "  *) echo \"unexpected $url\" >&2; exit 22 ;;\n"
				+ "esac\n");
		assertTrue(curl.toFile().setExecutable(true));
		String lib = REPO.resolve("scripts/ci/lib/packages.sh").toString();
		Map<String, String> env = new java.util.HashMap<>(Map.of("PATH", dir + ":" + System.getenv("PATH"),
				"CI_API_V4_URL", "https://example.invalid/api/v4", "CI_PROJECT_ID", "2", "CI_JOB_TOKEN", token, "VERSION", "1.0.0-1"));
		if (argvLog != null) env.put("CURL_ARGV_LOG", argvLog.toString());
		return sh(REPO, env, "/bin/sh", "-c", ". " + lib + "; published_sha com/visco/viscostore viscostore-1.0.0-1.war");
	}

	@Test
	void aMissingApiSha256IsComputedFromTheServedBytes() throws Exception {
		byte[] bytes = "served war bytes".getBytes(StandardCharsets.UTF_8);
		Run r = publishedShaWithFakeCurl(bytes.length, bytes);
		assertEquals(0, r.exit(), r.err());
		String expected = java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(bytes));
		assertEquals(expected, r.out());
		Run bad = publishedShaWithFakeCurl(bytes.length + 1, bytes);
		assertNotEquals(0, bad.exit());
		assertTrue(bad.err().contains("registry records"), bad.err());
	}

	@Test
	void aFailingPackageListingIsAnErrorNotNotPublished() throws Exception {
		Run r = publishedShaWithFakeCurl(1, new byte[] {1}, "fail-listing");
		assertNotEquals(0, r.exit(), "an API failure must not read as 'not published'");
		assertEquals("", r.out());
		assertTrue(r.err().contains("cannot list packages"), r.err());
	}

	@Test
	void aNonJsonPackageListingIsAnError() throws Exception {
		Run r = publishedShaWithFakeCurl(1, new byte[] {1}, "not-json");
		assertNotEquals(0, r.exit());
		assertEquals("", r.out());
		assertTrue(r.err().contains("cannot read the package listing"), r.err());
	}

	@Test
	void aFailingFileListingIsAnError() throws Exception {
		Run r = publishedShaWithFakeCurl(1, new byte[] {1}, "fail-files");
		assertNotEquals(0, r.exit());
		assertEquals("", r.out());
		assertTrue(r.err().contains("cannot list files"), r.err());
	}

	@Test
	void anEmptyPackageListingIsAnError() throws Exception {
		Run r = publishedShaWithFakeCurl(1, new byte[] {1}, "empty");
		assertNotEquals(0, r.exit());
		assertEquals("", r.out());
		assertTrue(r.err().contains("empty package listing"), r.err());
	}

	@Test
	void aNonArrayPackageListingIsAnError() throws Exception {
		Run r = publishedShaWithFakeCurl(1, new byte[] {1}, "non-array");
		assertNotEquals(0, r.exit());
		assertEquals("", r.out());
		assertTrue(r.err().contains("cannot read the package listing"), r.err());
	}

	@Test
	void theTokenIsNotOnCurlsCommandLine() throws Exception {
		byte[] bytes = "served war bytes".getBytes(StandardCharsets.UTF_8);
		Path log = Files.createTempFile("argv", ".log");
		Run r = publishedShaWithFakeCurl(bytes.length, bytes, "ok", "tok-secret-xyz", log);
		assertEquals(0, r.exit(), r.err());
		String argv = Files.readString(log);
		assertFalse(argv.contains("tok-secret-xyz"), argv);
		assertTrue(argv.contains("--config"), argv);
	}

	@Test
	void aWhitespaceOnlyPackageListingIsAnError() throws Exception {
		Run r = publishedShaWithFakeCurl(1, new byte[] {1}, "newline");
		assertNotEquals(0, r.exit());
		assertEquals("", r.out());
		assertTrue(r.err().contains("cannot read the package listing"), r.err());
	}

	@Test
	void aListingWithoutTheVersionMeansNotPublished() throws Exception {
		Run r = publishedShaWithFakeCurl(1, new byte[] {1}, "other-version");
		assertEquals(0, r.exit(), r.err());
		assertEquals("", r.out());
		assertEquals("", r.err());
	}

	static final String CHECK_CHANGELOG_SH = REPO.resolve("scripts/ci/check-changelog.sh").toString();

	static Run checkChangelog(String content, String tag) throws Exception {
		Path dir = Files.createTempDirectory("changelog");
		Files.writeString(dir.resolve("CHANGELOG.md"), content);
		Map<String, String> env = tag == null ? Map.of() : Map.of("CI_COMMIT_TAG", tag);
		return sh(dir, env, "/bin/sh", CHECK_CHANGELOG_SH);
	}

	static final String GOOD_CHANGELOG = "# Changelog\n\nIntro.\n\n## [Unreleased]\n\n"
			+ "## [1.1.0] — 2026-11-12\n\n### In short\nThe images run on Java 25. Nothing to do.\n\n### Changed\n- detail\n\n"
			+ "## [1.0.0] - 2026-11-04\n\n### Added\n- old\n";

	@Test
	void aChangelogWithGoodHeadingsPassesOnMain() throws Exception {
		Run r = checkChangelog(GOOD_CHANGELOG, null);
		assertEquals(0, r.exit(), r.err());
	}

	@Test
	void aVersionHeadingInAnotherShapeIsRefused() throws Exception {
		Run r = checkChangelog(GOOD_CHANGELOG.replace("## [1.0.0] - 2026-11-04", "## 1.0.0 (2026-11-04)"), null);
		assertEquals(1, r.exit());
		assertTrue(r.err().contains("check-changelog: version heading"), r.err());
		assertTrue(r.err().contains("## 1.0.0 (2026-11-04)"), r.err());
	}

	@Test
	void aReleaseTagWithItsSummaryPasses() throws Exception {
		Run r = checkChangelog(GOOD_CHANGELOG, "v1.1.0");
		assertEquals(0, r.exit(), r.err());
	}

	@Test
	void aReleaseTagWithoutItsSectionIsRefused() throws Exception {
		Run r = checkChangelog(GOOD_CHANGELOG, "v1.2.0");
		assertEquals(1, r.exit());
		assertTrue(r.err().contains("no section ## [1.2.0]"), r.err());
	}

	@Test
	void aReleaseTagWithoutASummaryIsRefused() throws Exception {
		Run r = checkChangelog(GOOD_CHANGELOG, "v1.0.0");
		assertEquals(1, r.exit());
		assertTrue(r.err().contains("must start with ### In short"), r.err());
	}

	@Test
	void aReleaseTagWithAnEmptySummaryIsRefused() throws Exception {
		Run r = checkChangelog(GOOD_CHANGELOG.replace("The images run on Java 25. Nothing to do.\n", ""), "v1.1.0");
		assertEquals(1, r.exit());
		assertTrue(r.err().contains("### In short of [1.1.0] is empty"), r.err());
	}

	@Test
	void aReleaseTagWithUnreleasedContentIsRefused() throws Exception {
		Run r = checkChangelog(GOOD_CHANGELOG.replace("## [Unreleased]\n\n", "## [Unreleased]\n\n### Fixed\n- late\n\n"), "v1.1.0");
		assertEquals(1, r.exit());
		assertTrue(r.err().contains("## [Unreleased] still has content"), r.err());
	}

	@Test
	void aSummaryThatIsNotTheFirstSubsectionIsRefused() throws Exception {
		String moved = GOOD_CHANGELOG.replace("### In short\nThe images run on Java 25. Nothing to do.\n\n### Changed\n- detail\n",
				"### Changed\n- detail\n\n### In short\nThe images run on Java 25. Nothing to do.\n");
		Run r = checkChangelog(moved, "v1.1.0");
		assertEquals(1, r.exit());
		assertTrue(r.err().contains("must start with ### In short"), r.err());
	}

	/** A fake curl for upload_file_once: lists the package (empty, or holding the notes file), serves bytes, logs uploads. */
	private Run uploadFileOnceWithFakeCurl(String listed, byte[] served, byte[] local, Path uploadLog) throws Exception {
		Path dir = Files.createTempDirectory("fakecurl-upload");
		Path fixture = dir.resolve("served.bin");
		Files.write(fixture, served);
		Path localFile = dir.resolve("CHANGELOG.md");
		Files.write(localFile, local);
		Path curl = dir.resolve("curl");
		Files.writeString(curl, "#!/bin/sh\n"
				+ "out=''; url=''; upload=''\n"
				+ "while [ $# -gt 0 ]; do case \"$1\" in --output) out=$2; shift 2 ;; --upload-file) upload=$2; shift 2 ;; --header|--config) shift 2 ;; -*) shift ;; *) url=$1; shift ;; esac; done\n"
				+ "emit() { if [ -n \"$out\" ]; then printf '%s\\n' \"$1\" > \"$out\"; else printf '%s\\n' \"$1\"; fi; }\n"
				+ "if [ -n \"$upload\" ]; then printf '%s %s\\n' \"$upload\" \"$url\" >> '" + uploadLog + "'; exit 0; fi\n"
				+ "case \"$url\" in\n"
				+ "  */packages\\?*) emit '" + ("none".equals(listed) ? "[]" : "[{\"id\":7,\"name\":\"com/visco/viscosuite-release\",\"version\":\"1.1.0-9\"}]") + "' ;;\n"
				+ "  */packages/7/package_files*) emit '[{\"file_name\":\"viscosuite-release-1.1.0-9-notes.md\",\"size\":" + served.length + ",\"file_sha256\":null}]' ;;\n"
				+ "  */packages/maven/*) cp '" + fixture + "' \"$out\" ;;\n"
				+ "  *) echo \"unexpected $url\" >&2; exit 22 ;;\n"
				+ "esac\n");
		assertTrue(curl.toFile().setExecutable(true));
		String lib = REPO.resolve("scripts/ci/lib/packages.sh").toString();
		Map<String, String> env = Map.of("PATH", dir + ":" + System.getenv("PATH"),
				"CI_API_V4_URL", "https://example.invalid/api/v4", "CI_PROJECT_ID", "2", "CI_JOB_TOKEN", "x", "VERSION", "1.1.0-9");
		return sh(REPO, env, "/bin/sh", "-c", ". " + lib + "; upload_file_once com/visco/viscosuite-release viscosuite-release-1.1.0-9-notes.md '" + localFile + "'");
	}

	@Test
	void aNotesFileThatIsNotThereIsUploaded() throws Exception {
		Path log = Files.createTempFile("uploads", ".log");
		byte[] notes = "# Changelog\n".getBytes(StandardCharsets.UTF_8);
		Run r = uploadFileOnceWithFakeCurl("none", notes, notes, log);
		assertEquals(0, r.exit(), r.err());
		List<String> uploads = Files.readAllLines(log);
		assertEquals(1, uploads.size(), uploads.toString());
		assertTrue(uploads.get(0).endsWith(
				" https://example.invalid/api/v4/projects/2/packages/maven/com/visco/viscosuite-release/1.1.0-9/viscosuite-release-1.1.0-9-notes.md"),
				uploads.get(0));
	}

	@Test
	void aNotesFileWithTheSameBytesIsSkipped() throws Exception {
		Path log = Files.createTempFile("uploads", ".log");
		byte[] notes = "# Changelog\n".getBytes(StandardCharsets.UTF_8);
		Run r = uploadFileOnceWithFakeCurl("there", notes, notes, log);
		assertEquals(0, r.exit(), r.err());
		assertTrue(r.out().contains("skipping"), r.out());
		assertEquals(0, Files.readAllLines(log).size());
	}

	@Test
	void aNotesFileWithOtherBytesStopsThePublish() throws Exception {
		Path log = Files.createTempFile("uploads", ".log");
		Run r = uploadFileOnceWithFakeCurl("there", "old".getBytes(StandardCharsets.UTF_8), "new".getBytes(StandardCharsets.UTF_8), log);
		assertNotEquals(0, r.exit());
		assertTrue(r.err().contains("already published with another content"), r.err());
		assertEquals(0, Files.readAllLines(log).size());
	}

	@Test
	void theNoticesWrapperNamesAMissingArtifact(@org.junit.jupiter.api.io.TempDir Path dir) throws Exception {
		Run r = sh(dir, Map.of(), "/bin/sh", REPO.resolve("scripts/third-party-notices.sh").toString(), "--check");
		assertNotEquals(0, r.exit());
		assertTrue(r.err().contains("third-party-notices: no viscolink/target/viscolink-*.war; build first"), r.err());
	}

	@Test
	void theNoticesWrapperRefusesAnUnknownArgument(@org.junit.jupiter.api.io.TempDir Path dir) throws Exception {
		Run r = sh(dir, Map.of(), "/bin/sh", REPO.resolve("scripts/third-party-notices.sh").toString(), "--chek");
		assertEquals(2, r.exit());
		assertTrue(r.err().contains("third-party-notices: unknown argument --chek"), r.err());
	}

	// ---- check-release-line.sh: version numbers follow the branch's release line (viscoFoundry docs/ops/release-numbering.md)

	static final String CHECK_LINE_SH = REPO.resolve("scripts/ci/check-release-line.sh").toString();
	static final String LINE_21 = "# main, until Frank!Framework 10.4 is released\nvisco.line=2.1\nfrank.line=10.4\n";
	static final String LINE_20 = "visco.line=2.0\nfrank.line=10.3\n";

	static String linePom(String version, String ff, String suite) {
		return "<project>\n  <version>" + version + "</version>\n  <properties>\n"
				+ "    <frankframework.version>" + ff + "</frankframework.version>\n"
				+ (suite == null ? "" : "    <viscosuite.version>" + suite + "</viscosuite.version>\n")
				+ "  </properties>\n</project>\n";
	}

	static Run checkLine(String props, String pom, Map<String, String> env) throws Exception {
		return checkLine(props, pom, Map.of(), env);
	}

	/** {@code modules}: more pom files under the repository root, path relative to it -> content. */
	static Run checkLine(String props, String pom, Map<String, String> modules, Map<String, String> env) throws Exception {
		Path dir = Files.createTempDirectory("release-line");
		if (props != null) Files.writeString(dir.resolve("release-line.properties"), props);
		Files.writeString(dir.resolve("pom.xml"), pom);
		for (Map.Entry<String, String> m : modules.entrySet()) {
			Path f = dir.resolve(m.getKey());
			Files.createDirectories(f.getParent());
			Files.writeString(f, m.getValue());
		}
		// ViscoForge's test job exports SUITE_VERSION; sh() keeps it, so an empty value stands for "not given"
		// (the script then reads the pom's viscosuite.version).
		Map<String, String> e = new java.util.HashMap<>(env);
		e.putIfAbsent("SUITE_VERSION", "");
		return sh(dir, e, "/bin/sh", CHECK_LINE_SH);
	}

	@Test
	void mainOnTheNextLinePasses() throws Exception {
		Run r = checkLine(LINE_21, linePom("2.1.0-SNAPSHOT", "10.4.0-20261125.5e30e4cbe", null), Map.of("CI_COMMIT_BRANCH", "main"));
		assertEquals(0, r.exit(), r.err());
		assertTrue(r.out().contains("line 2.1"), r.out());
	}

	@Test
	void aMissingPropertiesFileIsRefused() throws Exception {
		Run r = checkLine(null, linePom("2.1.0-SNAPSHOT", "10.4.0-20261125.5e30e4cbe", null), Map.of());
		assertEquals(1, r.exit());
		assertTrue(r.err().contains("release-line.properties not found"), r.err());
	}

	@Test
	void aPomOffTheLineIsRefused() throws Exception {
		Run r = checkLine(LINE_21, linePom("1.4.0-SNAPSHOT", "10.4.0-20261125.5e30e4cbe", null), Map.of());
		assertEquals(1, r.exit());
		assertTrue(r.err().contains("1.4.0-SNAPSHOT") && r.err().contains("2.1"), r.err());
	}

	@Test
	void aFrankFrameworkOffTheLineIsRefused() throws Exception {
		Run r = checkLine(LINE_21, linePom("2.1.0-SNAPSHOT", "10.3.0", null), Map.of());
		assertEquals(1, r.exit());
		assertTrue(r.err().contains("10.3.0") && r.err().contains("10.4"), r.err());
	}

	@Test
	void aNightlyFrankFrameworkOnAReleaseBranchIsRefused() throws Exception {
		Run r = checkLine(LINE_20, linePom("2.0.1-SNAPSHOT", "10.3.1-20261201.abc123def", null), Map.of("CI_COMMIT_BRANCH", "release/2.0"));
		assertEquals(1, r.exit());
		assertTrue(r.err().contains("not a Frank!Framework release"), r.err());
	}

	/** Fixes without an upstream release: one exact build, named in release-line.properties. */
	@Test
	void theNamedBuildPassesOnAReleaseBranchAndTag() throws Exception {
		String props = LINE_20 + "frank.build=10.3.1-20261201.abc123def\n";
		String pom = linePom("2.0.1-SNAPSHOT", "10.3.1-20261201.abc123def", null);
		for (Map<String, String> env : List.of(Map.of("CI_COMMIT_BRANCH", "release/2.0"), Map.of("CI_COMMIT_TAG", "v2.0.1"))) {
			Run r = checkLine(props, pom, env);
			assertEquals(0, r.exit(), r.err());
		}
	}

	@Test
	void anyOtherVersionThanTheNamedBuildIsRefused() throws Exception {
		for (String ff : List.of("10.3.1-20261202.abc123def", "10.3.1-20261201.abc123dee", "10.3.1")) {
			Run r = checkLine(LINE_20 + "frank.build=10.3.1-20261201.abc123def\n", linePom("2.0.1-SNAPSHOT", ff, null),
					Map.of("CI_COMMIT_BRANCH", "release/2.0"));
			assertEquals(1, r.exit(), ff);
			assertTrue(r.err().contains("frank.build=10.3.1-20261201.abc123def"), r.err());
		}
	}

	@Test
	void aNamedBuildThatIsNoExactBuildIsRefused() throws Exception {
		for (String build : List.of("10.3.1-SNAPSHOT", "10.3.1", "10.3", ".*")) {
			Run r = checkLine(LINE_20 + "frank.build=" + build + "\n", linePom("2.0.1-SNAPSHOT", "10.3.1-20261201.abc123def", null),
					Map.of("CI_COMMIT_BRANCH", "release/2.0"));
			assertEquals(1, r.exit(), build);
			assertTrue(r.err().contains("frank.build must be"), r.err());
		}
	}

	@Test
	void aMergeRequestIntoAReleaseBranchIsCheckedLikeTheBranch() throws Exception {
		Run r = checkLine(LINE_20, linePom("2.0.1-SNAPSHOT", "10.3.1-20261201.abc123def", null),
				Map.of("CI_MERGE_REQUEST_TARGET_BRANCH_NAME", "release/2.0"));
		assertEquals(1, r.exit());
		assertTrue(r.err().contains("not a Frank!Framework release"), r.err());
	}

	@Test
	void aReleaseBranchOfAnotherLineIsRefused() throws Exception {
		Run r = checkLine(LINE_20, linePom("2.0.1-SNAPSHOT", "10.3.1", null), Map.of("CI_COMMIT_BRANCH", "release/2.1"));
		assertEquals(1, r.exit());
		assertTrue(r.err().contains("visco.line=2.1"), r.err());
	}

	@Test
	void aReleasePrepBranchIsAnOrdinaryBranch() throws Exception {
		Run r = checkLine(LINE_20, linePom("2.0.1-SNAPSHOT", "10.3.1-20261201.abc123def", null), Map.of("CI_COMMIT_BRANCH", "release/2.0.0-prep"));
		assertEquals(0, r.exit(), r.err());
	}

	@Test
	void anyOtherReleaseSlashBranchIsAnOrdinaryBranch() throws Exception {
		Run r = checkLine(LINE_20, linePom("2.0.1-SNAPSHOT", "10.3.1-20261201.abc123def", null), Map.of("CI_COMMIT_BRANCH", "release/foo"));
		assertEquals(0, r.exit(), r.err());
	}

	@Test
	void aReleaseBranchOnAFrankFrameworkReleasePasses() throws Exception {
		Run r = checkLine(LINE_20, linePom("2.0.1-SNAPSHOT", "10.3.1", null), Map.of("CI_COMMIT_BRANCH", "release/2.0"));
		assertEquals(0, r.exit(), r.err());
	}

	@Test
	void aReleaseTagOnAFrankFrameworkReleasePasses() throws Exception {
		Run r = checkLine(LINE_20, linePom("2.0.0-SNAPSHOT", "10.3.0", null), Map.of("CI_COMMIT_TAG", "v2.0.0"));
		assertEquals(0, r.exit(), r.err());
	}

	@Test
	void aReleaseTagOnANightlyIsRefused() throws Exception {
		Run r = checkLine(LINE_20, linePom("2.0.0-SNAPSHOT", "10.3.1-20261201.abc123def", null), Map.of("CI_COMMIT_TAG", "v2.0.0"));
		assertEquals(1, r.exit());
		assertTrue(r.err().contains("not a Frank!Framework release"), r.err());
	}

	@Test
	void aViscoForgePinOnTheLinePasses() throws Exception {
		Run r = checkLine(LINE_21, linePom("2.1.0-SNAPSHOT", "10.4.0-20261125.5e30e4cbe", "2.1.0-2701"), Map.of("CI_COMMIT_BRANCH", "main"));
		assertEquals(0, r.exit(), r.err());
	}

	@Test
	void theSuiteVersionOfThePipelineWinsOverThePom() throws Exception {
		Run r = checkLine(LINE_21, linePom("2.1.0-SNAPSHOT", "10.4.0-20261125.5e30e4cbe", "2.1.0-2701"),
				Map.of("CI_COMMIT_BRANCH", "main", "SUITE_VERSION", "1.4.0-2618"));
		assertEquals(1, r.exit());
		assertTrue(r.err().contains("1.4.0-2618") && r.err().contains("2.1"), r.err());
	}

	// ---- add-on release tags: vA.B.C is made by ViscoSuite's tag, vA.B.C.R (R >= 2) is an add-on-only revision.
	// ViscoSuite's registry and the add-on's own registry go through a fake curl (200 for a listed URL, 500 for a
	// broken one, else 404); revisions are counted from the tags of a temporary git repository.

	static final String SUITE_PACKAGES = "https://suite.invalid/api/v4/projects/public-applications%2Fviscosuite/packages/maven";
	static final String ADDON_API = "https://addon.invalid/api/v4";
	static final String ADDON_PACKAGE = "com/example/addon-release";
	static final String JOB_TOKEN = "secret-job-token";

	static String suiteRelease(String v) {
		return SUITE_PACKAGES + "/com/visco/viscosuite-release/" + v + "/viscosuite-release-" + v + ".json";
	}

	static String addOnRelease(String v) {
		return ADDON_API + "/projects/7/packages/maven/" + ADDON_PACKAGE + "/" + v + "/addon-release-" + v + ".json";
	}

	record TagRun(Run run, List<String> calls) {}

	static void git(Path dir, String... args) throws Exception {
		List<String> cmd = new java.util.ArrayList<>(List.of("git", "-c", "user.name=test", "-c", "user.email=test@example.invalid",
				"-c", "commit.gpgsign=false", "-c", "tag.gpgsign=false"));
		cmd.addAll(List.of(args));
		Process p = new ProcessBuilder(cmd).directory(dir.toFile()).redirectErrorStream(true).start();
		String out = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
		assertEquals(0, p.waitFor(), "git " + String.join(" ", args) + ": " + out);
	}

	/**
	 * The guard on an add-on's release tag (line 2.0, pom pin 2.0.0) in a git repository holding {@code tags}, with the
	 * given registry state. The tag under test is in {@code tags} when the test wants it to exist, as in a tag pipeline.
	 */
	static TagRun addOnTag(String tag, List<String> tags, List<String> published, List<String> broken, Map<String, String> extra)
			throws Exception {
		return addOnTag(tag, tags, published, broken, extra, null);
	}

	/** As above; {@code curlBody} (a whole fake curl script, with the log path as its first argument) replaces the registry fake. */
	static TagRun addOnTag(String tag, List<String> tags, List<String> published, List<String> broken, Map<String, String> extra,
			String curlBody) throws Exception {
		assumeTrue(Files.isExecutable(Path.of("/usr/bin/git")), "needs git");
		Path dir = Files.createTempDirectory("release-line-addon");
		Files.writeString(dir.resolve("release-line.properties"), LINE_20);
		Files.writeString(dir.resolve("pom.xml"), linePom("2.0.1-SNAPSHOT", "10.3.0", "2.0.0"));
		git(dir, "init", "-q");
		git(dir, "add", ".");
		git(dir, "commit", "-q", "-m", "release line 2.0");
		for (String t : tags) {
			git(dir, "tag", t);
		}
		Path fake = Files.createTempDirectory("fakecurl-registry");
		Path pub = fake.resolve("published.txt");
		Files.write(pub, published);
		Path brk = fake.resolve("broken.txt");
		Files.write(brk, broken);
		Path log = fake.resolve("calls.log");
		Files.writeString(log, "");
		Path curl = fake.resolve("curl");
		if (curlBody != null) {
			Files.writeString(curl, curlBody.replace("@LOG@", log.toString()));
		} else Files.writeString(curl, "#!/bin/sh\n"
				+ "all=\"$*\"; url=''; cfg=''\n"
				+ "while [ $# -gt 0 ]; do case \"$1\" in --config) cfg=$2; shift 2 ;; --output|--write-out) shift 2 ;; -*) shift ;; *) url=$1; shift ;; esac; done\n"
				+ "case \"$all\" in *" + JOB_TOKEN + "*) echo TOKEN-ON-COMMAND-LINE >> '" + log + "' ;; esac\n"
				+ "tok=-; if [ -n \"$cfg\" ] && grep -q 'JOB-TOKEN: " + JOB_TOKEN + "' \"$cfg\"; then tok=token; fi\n"
				+ "printf '%s %s\\n' \"$url\" \"$tok\" >> '" + log + "'\n"
				+ "if grep -qxF \"$url\" '" + brk + "'; then printf 500; exit 0; fi\n"
				+ "if grep -qxF \"$url\" '" + pub + "'; then printf 200; else printf 404; fi\n");
		assertTrue(curl.toFile().setExecutable(true));
		Map<String, String> env = new java.util.HashMap<>(Map.of(
				"PATH", fake + ":" + System.getenv("PATH"),
				"CI_COMMIT_TAG", tag,
				"CI_API_V4_URL", ADDON_API,
				"CI_PROJECT_ID", "7",
				"CI_JOB_TOKEN", JOB_TOKEN,
				"ADDON_RELEASE_PACKAGE", ADDON_PACKAGE,
				"VISCOSUITE_PACKAGES", SUITE_PACKAGES,
				"SUITE_VERSION", ""));
		env.putAll(extra);
		Run r = sh(dir, env, "/bin/sh", CHECK_LINE_SH);
		return new TagRun(r, Files.readAllLines(log));
	}

	@Test
	void aFourPartTagOnViscoSuiteIsRefused() throws Exception {
		Run r = checkLine(LINE_20, linePom("2.0.1-SNAPSHOT", "10.3.0", null), Map.of("CI_COMMIT_TAG", "v2.0.1.2"));
		assertEquals(1, r.exit());
		assertTrue(r.err().contains("four parts") && r.err().contains("vA.B.C"), r.err());
	}

	@Test
	void aThreePartAddOnTagThatIsPublishedPasses() throws Exception {
		TagRun t = addOnTag("v2.0.1", List.of("v2.0.1"), List.of(addOnRelease("2.0.1")), List.of(), Map.of());
		assertEquals(0, t.run().exit(), t.run().err());
	}

	@Test
	void aHandMadeThreePartAddOnTagIsRefused() throws Exception {
		TagRun t = addOnTag("v2.0.1", List.of("v2.0.1"), List.of(suiteRelease("2.0.1")), List.of(), Map.of());
		assertEquals(1, t.run().exit());
		assertTrue(t.run().err().contains("ViscoForge 2.0.1 is made by ViscoSuite's tag; for a ViscoForge-only fix tag v2.0.1.2"), t.run().err());
	}

	/** Counted from git tags: the add-on's registry is not asked (its old packages may have been cleaned up). */
	@Test
	void aRevisionAfterThePlainReleasePasses() throws Exception {
		TagRun t = addOnTag("v2.0.1.2", List.of("v2.0.1", "v2.0.1.2"), List.of(suiteRelease("2.0.1")), List.of(), Map.of());
		assertEquals(0, t.run().exit(), t.run().err());
		assertEquals(List.of(suiteRelease("2.0.1") + " -"), t.calls());
	}

	@Test
	void theNextRevisionAfterSeveralPasses() throws Exception {
		TagRun t = addOnTag("v2.0.1.4", List.of("v2.0.1", "v2.0.1.2", "v2.0.1.3", "v2.0.1.4", "v2.0.2"),
				List.of(suiteRelease("2.0.1")), List.of(), Map.of());
		assertEquals(0, t.run().exit(), t.run().err());
	}

	@Test
	void aRevisionThatSkipsOneIsRefused() throws Exception {
		TagRun t = addOnTag("v2.0.1.3", List.of("v2.0.1", "v2.0.1.3"), List.of(suiteRelease("2.0.1")), List.of(), Map.of());
		assertEquals(1, t.run().exit());
		assertTrue(t.run().err().contains("skips a revision") && t.run().err().contains("v2.0.1.2"), t.run().err());
	}

	@Test
	void anOverLongRevisionIsRefusedBeforeAnyComparison() throws Exception {
		for (String r : List.of("v2.0.1.99999999999999999999", "v2.0.1.100000")) {
			TagRun t = addOnTag(r, List.of("v2.0.1", r), List.of(suiteRelease("2.0.1")), List.of(), Map.of());
			assertEquals(1, t.run().exit(), r + ": " + t.run().out());
			assertTrue(t.run().err().contains("too large"), t.run().err());
			assertEquals(List.of(), t.calls());
		}
	}

	@Test
	void anOverLongExistingRevisionTagIsNotCountedAndNeverBreaksTheComparison() throws Exception {
		TagRun t = addOnTag("v2.0.1.3", List.of("v2.0.1", "v2.0.1.2", "v2.0.1.3", "v2.0.1.99999999999999999999"),
				List.of(suiteRelease("2.0.1")), List.of(), Map.of());
		assertEquals(0, t.run().exit(), t.run().err());
		TagRun skip = addOnTag("v2.0.1.4", List.of("v2.0.1", "v2.0.1.2", "v2.0.1.99999999999999999999", "v2.0.1.4"),
				List.of(suiteRelease("2.0.1")), List.of(), Map.of());
		assertEquals(1, skip.run().exit());
		assertTrue(skip.run().err().contains("skips a revision"), skip.run().err());
	}

	@Test
	void aRevisionBelowAnExistingOneIsRefused() throws Exception {
		TagRun t = addOnTag("v2.0.1.2", List.of("v2.0.1", "v2.0.1.2", "v2.0.1.3"), List.of(suiteRelease("2.0.1")), List.of(), Map.of());
		assertEquals(1, t.run().exit());
		assertTrue(t.run().err().contains("v2.0.1.3 already exists") && t.run().err().contains("v2.0.1.4"), t.run().err());
	}

	@Test
	void tagsThatAreNotRevisionsAreNotCounted() throws Exception {
		TagRun t = addOnTag("v2.0.1.2", List.of("v2.0.1", "v2.0.1.2", "v2.0.1.x", "v2.0.1.07"), List.of(suiteRelease("2.0.1")),
				List.of(), Map.of());
		assertEquals(0, t.run().exit(), t.run().err());
	}

	@Test
	void revisionOneIsRefusedWithoutAskingTheRegistry() throws Exception {
		TagRun t = addOnTag("v2.0.1.1", List.of("v2.0.1", "v2.0.1.1"), List.of(suiteRelease("2.0.1")), List.of(), Map.of());
		assertEquals(1, t.run().exit());
		assertTrue(t.run().err().contains("revision 1") && t.run().err().contains("v2.0.1.2"), t.run().err());
		assertEquals(List.of(), t.calls());
	}

	@Test
	void aRevisionWithALeadingZeroIsRefused() throws Exception {
		TagRun t = addOnTag("v2.0.1.02", List.of("v2.0.1", "v2.0.1.02"), List.of(), List.of(), Map.of());
		assertEquals(1, t.run().exit());
		assertTrue(t.run().err().contains("leading zero"), t.run().err());
	}

	@Test
	void aRevisionOnAMissingViscoSuiteReleaseIsRefused() throws Exception {
		TagRun t = addOnTag("v2.0.1.2", List.of("v2.0.1", "v2.0.1.2"), List.of(), List.of(), Map.of());
		assertEquals(1, t.run().exit());
		assertTrue(t.run().err().contains("ViscoSuite 2.0.1 is not published"), t.run().err());
	}

	/** No tag v2.0.1 in the checkout: ViscoSuite's tag has not made the plain release yet, or the job did not fetch tags. */
	@Test
	void aRevisionBeforeThePlainReleaseIsRefused() throws Exception {
		TagRun t = addOnTag("v2.0.1.2", List.of("v2.0.1.2"), List.of(suiteRelease("2.0.1")), List.of(), Map.of());
		assertEquals(1, t.run().exit());
		assertTrue(t.run().err().contains("there is no tag v2.0.1") && t.run().err().contains("--tags"), t.run().err());
	}

	/** A revision tagged where release/A.B does not exist sits on another line: refused before any registry or tag read. */
	@Test
	void aRevisionOnAnotherLineIsRefused() throws Exception {
		TagRun t = addOnTag("v2.1.0.2", List.of("v2.1.0", "v2.1.0.2"), List.of(), List.of(), Map.of());
		assertEquals(1, t.run().exit());
		assertTrue(t.run().err().contains("not on line 2.0"), t.run().err());
		assertEquals(List.of(), t.calls());
	}

	@Test
	void anUnreadableRegistryStopsTheCheck() throws Exception {
		TagRun t = addOnTag("v2.0.1.2", List.of("v2.0.1", "v2.0.1.2"), List.of(), List.of(suiteRelease("2.0.1")), Map.of());
		assertEquals(1, t.run().exit());
		assertTrue(t.run().err().contains("cannot read ViscoSuite's package registry") && t.run().err().contains("HTTP 500"), t.run().err());
	}

	@Test
	void theJobTokenGoesOnlyToThisProjectsRegistry() throws Exception {
		TagRun plain = addOnTag("v2.0.1", List.of("v2.0.1"), List.of(addOnRelease("2.0.1")), List.of(), Map.of());
		assertEquals(0, plain.run().exit(), plain.run().err());
		assertEquals(List.of(addOnRelease("2.0.1") + " token"), plain.calls());
		TagRun revision = addOnTag("v2.0.1.2", List.of("v2.0.1", "v2.0.1.2"), List.of(suiteRelease("2.0.1")), List.of(), Map.of());
		assertEquals(0, revision.run().exit(), revision.run().err());
		assertEquals(List.of(suiteRelease("2.0.1") + " -"), revision.calls());
	}

	@Test
	void aThreePartAddOnTagWithoutItsReleasePackageIsRefused() throws Exception {
		TagRun t = addOnTag("v2.0.1", List.of("v2.0.1"), List.of(), List.of(), Map.of("ADDON_RELEASE_PACKAGE", ""));
		assertEquals(1, t.run().exit());
		assertTrue(t.run().err().contains("ADDON_RELEASE_PACKAGE"), t.run().err());
	}

	@Test
	void theSuiteVersionOfATagPipelineMustBeTheTagsRelease() throws Exception {
		TagRun wrong = addOnTag("v2.0.1.2", List.of("v2.0.1", "v2.0.1.2"), List.of(suiteRelease("2.0.1")), List.of(),
				Map.of("SUITE_VERSION", "2.0.0"));
		assertEquals(1, wrong.run().exit());
		assertTrue(wrong.run().err().contains("builds on ViscoSuite 2.0.1"), wrong.run().err());
		TagRun right = addOnTag("v2.0.1.2", List.of("v2.0.1", "v2.0.1.2"), List.of(suiteRelease("2.0.1")), List.of(),
				Map.of("SUITE_VERSION", "2.0.1"));
		assertEquals(0, right.run().exit(), right.run().err());
	}

	static String modulePom(String ff) {
		return "<project>\n  <parent><version>2.1.0-SNAPSHOT</version></parent>\n  <properties>\n"
				+ "    <frankframework.version>" + ff + "</frankframework.version>\n  </properties>\n</project>\n";
	}

	@Test
	void aModuleOnAnotherFrankFrameworkIsRefused() throws Exception {
		Run r = checkLine(LINE_21, linePom("2.1.0-SNAPSHOT", "10.4.0-20261125.5e30e4cbe", null),
				Map.of("viscolink/pom.xml", modulePom("10.3.0")), Map.of("CI_COMMIT_BRANCH", "main"));
		assertEquals(1, r.exit());
		assertTrue(r.err().contains("viscolink/pom.xml") && r.err().contains("10.3.0")
				&& r.err().contains("10.4.0-20261125.5e30e4cbe"), r.err());
	}

	@Test
	void aModuleDecidesTheVersionWhenItIsTheOnlyOne() throws Exception {
		Run r = checkLine(LINE_21, linePom("2.1.0-SNAPSHOT", "${frankframework.version}", null),
				Map.of("packs/health/pom.xml", modulePom("10.3.0")), Map.of("CI_COMMIT_BRANCH", "main"));
		assertEquals(1, r.exit());
		assertTrue(r.err().contains("packs/health/pom.xml") && r.err().contains("10.3.0"), r.err());
	}

	@Test
	void aPropertyReferenceInAModuleIsIgnored() throws Exception {
		Run r = checkLine(LINE_21, linePom("2.1.0-SNAPSHOT", "10.4.0-20261125.5e30e4cbe", null),
				Map.of("ff-extensions/pom.xml", modulePom("${frankframework.version}")), Map.of("CI_COMMIT_BRANCH", "main"));
		assertEquals(0, r.exit(), r.err());
	}

	@Test
	void aPomUnderTargetIsIgnored() throws Exception {
		Run r = checkLine(LINE_21, linePom("2.1.0-SNAPSHOT", "10.4.0-20261125.5e30e4cbe", null),
				Map.of("viscolink/target/unpacked/pom.xml", modulePom("10.3.0")), Map.of("CI_COMMIT_BRANCH", "main"));
		assertEquals(0, r.exit(), r.err());
	}

	@Test
	void aModuleOnANightlyIsRefusedOnAReleaseBranch() throws Exception {
		Run r = checkLine(LINE_20, linePom("2.0.1-SNAPSHOT", "${frankframework.version}", null),
				Map.of("viscolink/pom.xml", modulePom("10.3.1-20261201.abc123def")), Map.of("CI_COMMIT_BRANCH", "release/2.0"));
		assertEquals(1, r.exit());
		assertTrue(r.err().contains("not a Frank!Framework release") && r.err().contains("viscolink/pom.xml"), r.err());
	}

	/** Every registry call of the guard is time-limited, and a call that times out (curl exit 28) is refused, never read as "not published". */
	@Test
	void aRegistryCallThatTimesOutIsRefusedAndTimeLimited() throws Exception {
		TagRun t = addOnTag("v2.0.1", List.of("v2.0.1"), List.of(), List.of(), Map.of(),
				"#!/bin/sh\necho \"$*\" >> '@LOG@'\nexit 28\n");
		assertEquals(1, t.run().exit(), t.run().err());
		assertFalse(t.calls().isEmpty(), "curl was called");
		for (String c : t.calls()) {
			assertTrue(c.contains("--max-time 20"), "time-limited: " + c);
		}
	}
}
