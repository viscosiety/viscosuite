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
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

/** The automatic-release scripts (scripts/ci/auto-release.sh and friends) on throwaway git repositories: no GitLab, no network. */
class AutoReleaseScriptsTest {

	static final Path REPO = Path.of("..").toAbsolutePath().normalize();
	static final String CI = REPO.resolve("scripts/ci").toString();

	record Run(int exit, String out, String err) {}

	record Fixture(Path work, Path remote, Path notices) {}

	interface Change { void apply() throws Exception; }

	static Run run(Path cwd, Map<String, String> env, String... args) throws IOException, InterruptedException {
		assumeTrue(Files.isExecutable(Path.of("/bin/sh")), "needs /bin/sh");
		ProcessBuilder pb = new ProcessBuilder(args).directory(cwd.toFile());
		pb.environment().keySet().removeIf(k -> k.startsWith("CI_") || k.startsWith("GIT_") || k.startsWith("AUTO_RELEASE")
			|| k.startsWith("RELEASE_") || k.startsWith("NEW_LINE_") || k.startsWith("DISPATCH_") || k.equals("SUITE_RELEASE_TOKEN"));
		// No user or system git configuration: a developer's commit signing or hooks must not leak into the fixtures.
		pb.environment().put("GIT_CONFIG_GLOBAL", "/dev/null");
		pb.environment().put("GIT_CONFIG_NOSYSTEM", "1");
		pb.environment().putAll(env);
		Process p = pb.start();
		String out = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
		String err = new String(p.getErrorStream().readAllBytes(), StandardCharsets.UTF_8);
		return new Run(p.waitFor(), out.strip(), err.strip());
	}

	static String git(Path dir, String... args) throws Exception {
		List<String> cmd = new ArrayList<>(List.of("git", "-c", "user.name=Test", "-c", "user.email=test@example.com",
			"-c", "commit.gpgsign=false", "-c", "tag.gpgsign=false"));
		cmd.addAll(List.of(args));
		Run r = run(dir, Map.of(), cmd.toArray(String[]::new));
		assertEquals(0, r.exit(), "git " + String.join(" ", args) + ": " + r.err());
		return r.out();
	}

	static void writePoms(Path dir, String version, String ff, String lib) throws IOException {
		Files.writeString(dir.resolve("pom.xml"), """
			<project>
				<version>%s</version>
				<properties>
					<frankframework.version>%s</frankframework.version>
				</properties>
			</project>
			""".formatted(version, ff));
		Files.createDirectories(dir.resolve("viscolink"));
		Files.writeString(dir.resolve("viscolink/pom.xml"), """
			<project>
				<version>%s</version>
				<properties>
					<frankframework.version>%s</frankframework.version>
				</properties>
				<dependencies>
					<dependency><artifactId>lib</artifactId><version>%s</version></dependency>
				</dependencies>
			</project>
			""".formatted(version, ff, lib));
	}

	static final String CHANGELOG_20 = """
		# Changelog

		## [Unreleased]

		## [2.0.0] — 2026-12-04

		### In short
		First release of line 2.0.
		""";

	/** Line 2.0: v2.0.0 on Frank!Framework 10.3.0, then the poms moved to 2.0.1-SNAPSHOT; pushed to a bare remote. */
	static Fixture releaseLine() throws Exception {
		Path root = Files.createTempDirectory("auto-release");
		Path remote = root.resolve("remote.git");
		Path work = root.resolve("work");
		git(root, "init", "-q", "--bare", remote.toString());
		git(root, "init", "-q", "-b", "release/2.0", work.toString());
		Files.writeString(work.resolve("release-line.properties"), "visco.line=2.0\nfrank.line=10.3\n");
		writePoms(work, "2.0.0-SNAPSHOT", "10.3.0", "1.2.3");
		Files.writeString(work.resolve("CHANGELOG.md"), CHANGELOG_20);
		Files.writeString(work.resolve("THIRD-PARTY-NOTICES.md"), "old list\n");
		git(work, "add", "-A");
		git(work, "commit", "-q", "-m", "Prepare 2.0.0");
		git(work, "tag", "v2.0.0");
		writePoms(work, "2.0.1-SNAPSHOT", "10.3.0", "1.2.3");
		git(work, "commit", "-q", "-am", "release/2.0: next snapshot 2.0.1-SNAPSHOT");
		git(work, "push", "-q", remote.toString(), "release/2.0", "v2.0.0");
		Path notices = root.resolve("built-notices.md");
		Files.writeString(notices, "new list\n");
		return new Fixture(work, remote, notices);
	}

	/** A merge request merged the way GitLab merges: a merge commit whose body starts with the title. Pushed. */
	static void mergeRequest(Fixture f, String branch, String title, Change change) throws Exception {
		git(f.work(), "checkout", "-q", "-b", "mr");
		change.apply();
		git(f.work(), "add", "-A");
		git(f.work(), "commit", "-q", "-m", title);
		git(f.work(), "checkout", "-q", branch);
		git(f.work(), "merge", "-q", "--no-ff", "mr", "-m", "Merge branch 'mr' into '" + branch + "'", "-m", title, "-m", "See merge request viscosuite!1");
		git(f.work(), "branch", "-q", "-D", "mr");
		git(f.work(), "push", "-q", f.remote().toString(), branch);
	}

	static Run autoRelease(Fixture f, String branch, String mode, Map<String, String> extra) throws Exception {
		Map<String, String> env = new HashMap<>(Map.of(
			"CI_COMMIT_BRANCH", branch,
			"RELEASE_PUSH_URL", f.remote().toString(),
			"NOTICES_FILE", f.notices().toString(),
			"RELEASE_DATE", "2026-12-08"));
		if (mode != null) env.put("AUTO_RELEASE", mode);
		env.putAll(extra);
		return run(f.work(), env, "/bin/sh", CI + "/auto-release.sh");
	}

	static boolean remoteHasTag(Fixture f, String tag) throws Exception {
		return git(f.remote(), "tag", "--list", tag).equals(tag);
	}

	@Test
	void aMergedFrankFrameworkPatchIsReleasedAtOnce() throws Exception {
		Fixture f = releaseLine();
		mergeRequest(f, "release/2.0", "Update Frank!Framework to v10.3.1", () -> writePoms(f.work(), "2.0.1-SNAPSHOT", "10.3.1", "1.2.3"));
		Run r = autoRelease(f, "release/2.0", null, Map.of());
		assertEquals(0, r.exit(), r.err());
		assertTrue(r.out().contains("released 2.0.1"), r.out());
		assertTrue(remoteHasTag(f, "v2.0.1"));
		String changelog = git(f.remote(), "show", "v2.0.1:CHANGELOG.md");
		assertTrue(changelog.contains("## [2.0.1] — 2026-12-08"), changelog);
		assertTrue(changelog.contains("### In short\nBuilt on Frank!Framework 10.3.1 (was 10.3.0)."), changelog);
		assertTrue(changelog.contains("### Changed\n- Update Frank!Framework to v10.3.1"), changelog);
		assertTrue(changelog.indexOf("## [Unreleased]") < changelog.indexOf("## [2.0.1]"), changelog);
		assertEquals("new list", git(f.remote(), "show", "v2.0.1:THIRD-PARTY-NOTICES.md"));
		assertTrue(git(f.remote(), "show", "v2.0.1:pom.xml").contains("<version>2.0.1-SNAPSHOT</version>"));
		assertEquals("Next snapshot 2.0.2-SNAPSHOT [skip ci]", git(f.remote(), "log", "-1", "--format=%s", "release/2.0"));
		assertTrue(git(f.remote(), "show", "release/2.0:viscolink/pom.xml").contains("<version>2.0.2-SNAPSHOT</version>"));
		assertTrue(git(f.remote(), "log", "-1", "--format=%B", "release/2.0").contains("Auto-release: yes"));
	}

	@Test
	void aLibraryUpdateWaitsForTheWeeklyRelease() throws Exception {
		Fixture f = releaseLine();
		mergeRequest(f, "release/2.0", "Update dependency lib to v1.2.4", () -> writePoms(f.work(), "2.0.1-SNAPSHOT", "10.3.0", "1.2.4"));
		Run push = autoRelease(f, "release/2.0", null, Map.of());
		assertEquals(0, push.exit(), push.err());
		assertTrue(push.out().contains("weekly"), push.out());
		assertFalse(remoteHasTag(f, "v2.0.1"));

		Run weekly = autoRelease(f, "release/2.0", "weekly", Map.of());
		assertEquals(0, weekly.exit(), weekly.err());
		assertTrue(remoteHasTag(f, "v2.0.1"));
		String changelog = git(f.remote(), "show", "v2.0.1:CHANGELOG.md");
		assertTrue(changelog.contains("### In short\nLibrary updates and fixes, listed under Changed."), changelog);
		assertTrue(changelog.contains("- Update dependency lib to v1.2.4"), changelog);
	}

	@Test
	void theSnapshotCommitAloneIsNoChange() throws Exception {
		Fixture f = releaseLine();
		Run r = autoRelease(f, "release/2.0", "weekly", Map.of());
		assertEquals(0, r.exit(), r.err());
		assertTrue(r.out().contains("no change since v2.0.0"), r.out());
		assertFalse(remoteHasTag(f, "v2.0.1"));
	}

	@Test
	void aChangeThatDoesNotShipIsNoChange() throws Exception {
		Fixture f = releaseLine();
		mergeRequest(f, "release/2.0", "CI: faster test job", () -> {
			Files.writeString(f.work().resolve(".gitlab-ci.yml"), "test: {}\n");
			Files.createDirectories(f.work().resolve("scripts/ci"));
			Files.writeString(f.work().resolve("scripts/ci/x.sh"), "true\n");
			Files.createDirectories(f.work().resolve("viscolink/src/test/java"));
			Files.writeString(f.work().resolve("viscolink/src/test/java/T.java"), "class T {}\n");
		});
		Run r = autoRelease(f, "release/2.0", "weekly", Map.of());
		assertEquals(0, r.exit(), r.err());
		assertTrue(r.out().contains("no change since v2.0.0"), r.out());
	}

	@Test
	void handWrittenTextIsKeptAndGetsTheGeneratedSummaryWhenItHasNone() throws Exception {
		Fixture f = releaseLine();
		mergeRequest(f, "release/2.0", "Store: fix the patient search", () -> {
			Files.writeString(f.work().resolve("CHANGELOG.md"),
				CHANGELOG_20.replace("## [Unreleased]\n", "## [Unreleased]\n\n### Fixed\n- The patient search finds names with an accent.\n"));
			Files.createDirectories(f.work().resolve("viscostore/src/main/java"));
			Files.writeString(f.work().resolve("viscostore/src/main/java/S.java"), "class S {}\n");
		});
		Run r = autoRelease(f, "release/2.0", "weekly", Map.of());
		assertEquals(0, r.exit(), r.err());
		String changelog = git(f.remote(), "show", "v2.0.1:CHANGELOG.md");
		assertTrue(changelog.contains("### In short\nLibrary updates and fixes, listed under Changed.\n\n### Fixed\n- The patient search finds names with an accent."), changelog);
		assertTrue(changelog.contains("### Changed\n- Store: fix the patient search"), changelog);
	}

	@Test
	void aHandWrittenSummaryWins() throws Exception {
		Fixture f = releaseLine();
		mergeRequest(f, "release/2.0", "Update Frank!Framework to v10.3.1", () -> {
			writePoms(f.work(), "2.0.1-SNAPSHOT", "10.3.1", "1.2.3");
			Files.writeString(f.work().resolve("CHANGELOG.md"),
				CHANGELOG_20.replace("## [Unreleased]\n", "## [Unreleased]\n\n### In short\n- Frank!Framework 10.3.1 fixes a leak.\n"));
		});
		Run r = autoRelease(f, "release/2.0", null, Map.of());
		assertEquals(0, r.exit(), r.err());
		String changelog = git(f.remote(), "show", "v2.0.1:CHANGELOG.md");
		assertTrue(changelog.contains("## [2.0.1] — 2026-12-08\n\n### In short\n- Frank!Framework 10.3.1 fixes a leak."), changelog);
		assertFalse(changelog.contains("Built on Frank!Framework 10.3.1"), changelog);
	}

	@Test
	void anExistingTagMeansNothingToDo() throws Exception {
		Fixture f = releaseLine();
		// the tag is on the remote; this checkout does not have it (the remote decides)
		git(f.work(), "tag", "v2.0.1");
		git(f.work(), "push", "-q", f.remote().toString(), "v2.0.1");
		git(f.work(), "tag", "-d", "v2.0.1");
		Run r = autoRelease(f, "release/2.0", "weekly", Map.of());
		assertEquals(0, r.exit(), r.err());
		assertTrue(r.out().contains("v2.0.1 exists"), r.out());
	}

	@Test
	void aStaleLocalTagThatTheRemoteLacksDoesNotStopTheRelease() throws Exception {
		Fixture f = releaseLine();
		mergeRequest(f, "release/2.0", "Update Frank!Framework to v10.3.1", () -> writePoms(f.work(), "2.0.1-SNAPSHOT", "10.3.1", "1.2.3"));
		// left behind by an earlier run whose push was refused (a cached build directory)
		git(f.work(), "tag", "-a", "v2.0.1", "-m", "stale");
		Run r = autoRelease(f, "release/2.0", null, Map.of());
		assertEquals(0, r.exit(), r.out() + r.err());
		assertTrue(r.out().contains("released 2.0.1"), r.out());
		assertTrue(remoteHasTag(f, "v2.0.1"));
	}

	@Test
	void missingTagsAreAnErrorNotAFirstRelease() throws Exception {
		Fixture f = releaseLine();
		mergeRequest(f, "release/2.0", "Update Frank!Framework to v10.3.1", () -> writePoms(f.work(), "2.0.1-SNAPSHOT", "10.3.1", "1.2.3"));
		git(f.work(), "tag", "-d", "v2.0.0");
		Run r = autoRelease(f, "release/2.0", "weekly", Map.of());
		assertEquals(1, r.exit(), r.out());
		assertTrue(r.err().contains("no v2.0.* tag found; are tags fetched?"), r.err());
		assertFalse(remoteHasTag(f, "v2.0.1"));
	}

	@Test
	void aHandWrittenSectionForTheVersionWaitsForItsTag() throws Exception {
		Fixture f = releaseLine();
		mergeRequest(f, "release/2.0", "Release 2.0.1 by hand", () -> {
			writePoms(f.work(), "2.0.1-SNAPSHOT", "10.3.1", "1.2.3");
			Files.writeString(f.work().resolve("CHANGELOG.md"),
				CHANGELOG_20.replace("## [Unreleased]\n", "## [Unreleased]\n\n## [2.0.1] — 2026-12-07\n\n### In short\n- By hand.\n"));
		});
		Run r = autoRelease(f, "release/2.0", null, Map.of());
		assertEquals(0, r.exit(), r.err());
		assertTrue(r.out().contains("a hand-written section for 2.0.1 exists; waiting for its tag"), r.out());
		assertFalse(remoteHasTag(f, "v2.0.1"));
	}

	@Test
	void withoutMergeTitlesTheSummaryPromisesNoChangedList() throws Exception {
		Fixture f = releaseLine();
		// a commit straight on the branch: no merge commit, so no title
		Files.createDirectories(f.work().resolve("viscostore/src/main/java"));
		Files.writeString(f.work().resolve("viscostore/src/main/java/S.java"), "class S {}\n");
		git(f.work(), "add", "-A");
		git(f.work(), "commit", "-q", "-m", "A fix");
		git(f.work(), "push", "-q", f.remote().toString(), "release/2.0");
		Run r = autoRelease(f, "release/2.0", "weekly", Map.of());
		assertEquals(0, r.exit(), r.err());
		String changelog = git(f.remote(), "show", "v2.0.1:CHANGELOG.md");
		assertTrue(changelog.contains("### In short\nLibrary updates and fixes.\n"), changelog);
		assertFalse(changelog.contains("listed under Changed"), changelog);
		assertFalse(changelog.contains("### Changed"), changelog);
	}

	@Test
	void aDependencyVersionThatStartsWithTheLineIsAChange() throws Exception {
		Path work = Files.createTempDirectory("has-changes");
		git(work.getParent(), "init", "-q", "-b", "release/2.0", work.toString());
		String pom = """
			<project>
				<version>%s</version>
				<dependencies>
					<dependency>
						<artifactId>jakarta.json</artifactId>
						<version>%s</version>
					</dependency>
				</dependencies>
			</project>
			""";
		Files.writeString(work.resolve("pom.xml"), pom.formatted("2.0.0-SNAPSHOT", "2.0.4"));
		git(work, "add", "-A");
		git(work, "commit", "-q", "-m", "2.0.0");
		git(work, "tag", "v2.0.0");
		Files.writeString(work.resolve("pom.xml"), pom.formatted("2.0.1-SNAPSHOT", "2.0.4"));
		git(work, "commit", "-q", "-am", "next snapshot");
		String lib = CI + "/lib/release.sh";
		String probe = ". " + lib + "; if rel_has_changes 2.0.0 2.0.1; then echo changed; else echo none; fi";
		assertEquals("none", run(work, Map.of(), "/bin/sh", "-c", probe).out());
		Files.writeString(work.resolve("pom.xml"), pom.formatted("2.0.1-SNAPSHOT", "2.0.5"));
		git(work, "commit", "-q", "-am", "jakarta.json 2.0.5");
		assertEquals("changed", run(work, Map.of(), "/bin/sh", "-c", probe).out());
	}

	@Test
	void theTokenPushUrlKeepsSchemeAndPort() throws Exception {
		Path dir = Files.createTempDirectory("push-url");
		Run r = run(dir, Map.of("CI_SERVER_URL", "https://git.example.com:8443", "CI_PROJECT_PATH", "group/viscosuite"),
			"/bin/sh", "-c", ". " + CI + "/lib/release.sh; rel_push_url");
		assertEquals(0, r.exit(), r.err());
		assertEquals("https://oauth2@git.example.com:8443/group/viscosuite.git", r.out());
	}

	/**
	 * The job's checkout carries credential.interactive=never (gitlab-runner writes it), which makes git skip every
	 * password question, GIT_ASKPASS included: the push then dies with "unable to get password from user" and the token
	 * is never sent. A loopback server that answers 401 records what git sends.
	 */
	@Test
	void theTokenReachesTheServerFromACheckoutThatNeverAsks() throws Exception {
		List<String> sent = java.util.Collections.synchronizedList(new ArrayList<>());
		com.sun.net.httpserver.HttpServer server = com.sun.net.httpserver.HttpServer.create(
			new java.net.InetSocketAddress(java.net.InetAddress.getLoopbackAddress(), 0), 0);
		server.createContext("/", exchange -> {
			String auth = exchange.getRequestHeaders().getFirst("Authorization");
			if (auth != null) sent.add(auth);
			exchange.getResponseHeaders().add("WWW-Authenticate", "Basic realm=\"test\"");
			exchange.sendResponseHeaders(401, -1);
			exchange.close();
		});
		server.start();
		try {
			Path work = Files.createTempDirectory("token-push");
			git(work, "init", "-q");
			git(work, "commit", "-q", "--allow-empty", "-m", "start");
			git(work, "config", "credential.interactive", "never");
			String token = "test-token-not-a-secret";
			Run r = run(work, Map.of("CI_SERVER_URL", "http://127.0.0.1:" + server.getAddress().getPort(),
					"CI_PROJECT_PATH", "group/viscosuite", "SUITE_RELEASE_TOKEN", token),
				"/bin/sh", "-c", ". " + CI + "/lib/release.sh; rel_push HEAD:refs/heads/main");
			assertTrue(r.exit() != 0, "the test server refuses every push");
			assertFalse(r.err().contains("unable to get password"), r.err());
			String expected = "Basic " + java.util.Base64.getEncoder().encodeToString(("oauth2:" + token).getBytes(StandardCharsets.UTF_8));
			assertTrue(sent.contains(expected), "git never sent the token; it sent " + describe(sent) + "; "
				+ run(work, Map.of(), "git", "--version").out() + "; stderr: " + r.err());
			assertFalse((r.out() + r.err()).contains(token), "the token must not be printed");
		} finally {
			server.stop(0);
		}
	}

	/** What arrived, for a failure message: per Authorization header the scheme, the user and the password's length. */
	static String describe(List<String> headers) {
		List<String> seen = new ArrayList<>();
		for (String h : List.copyOf(headers)) {
			String[] parts = h.split(" ", 2);
			String text;
			try {
				text = new String(java.util.Base64.getDecoder().decode(parts.length > 1 ? parts[1] : ""), StandardCharsets.UTF_8);
			} catch (IllegalArgumentException e) {
				text = "(not base64)";
			}
			int colon = text.indexOf(':');
			seen.add(parts[0] + " user=" + (colon < 0 ? text : text.substring(0, colon)) + " password of " + (colon < 0 ? 0 : text.length() - colon - 1) + " characters");
		}
		return seen.toString();
	}

	@Test
	void aDryRunPushesNothing() throws Exception {
		Fixture f = releaseLine();
		mergeRequest(f, "release/2.0", "Update Frank!Framework to v10.3.1", () -> writePoms(f.work(), "2.0.1-SNAPSHOT", "10.3.1", "1.2.3"));
		Run r = autoRelease(f, "release/2.0", null, Map.of("AUTO_RELEASE_DRY_RUN", "1"));
		assertEquals(0, r.exit(), r.err());
		assertTrue(r.out().contains("dry run"), r.out());
		assertFalse(remoteHasTag(f, "v2.0.1"));
	}

	@Test
	void aBranchThatMovedMeanwhileIsNotOverwritten() throws Exception {
		Fixture f = releaseLine();
		mergeRequest(f, "release/2.0", "Update Frank!Framework to v10.3.1", () -> writePoms(f.work(), "2.0.1-SNAPSHOT", "10.3.1", "1.2.3"));
		Path other = f.work().getParent().resolve("other");
		git(f.work().getParent(), "clone", "-q", "-b", "release/2.0", f.remote().toString(), other.toString());
		Files.writeString(other.resolve("later.txt"), "later\n");
		git(other, "add", "-A");
		git(other, "commit", "-q", "-m", "A later merge");
		git(other, "push", "-q", "origin", "release/2.0");
		Run r = autoRelease(f, "release/2.0", null, Map.of());
		assertEquals(1, r.exit(), r.out());
		assertTrue(r.err().contains("push refused"), r.err());
		assertFalse(remoteHasTag(f, "v2.0.1"));
	}

	@Test
	void withoutTheBuiltLicenceListNothingIsReleased() throws Exception {
		Fixture f = releaseLine();
		mergeRequest(f, "release/2.0", "Update Frank!Framework to v10.3.1", () -> writePoms(f.work(), "2.0.1-SNAPSHOT", "10.3.1", "1.2.3"));
		Run r = autoRelease(f, "release/2.0", null, Map.of("NOTICES_FILE", "/nonexistent/list.md"));
		assertEquals(1, r.exit(), r.out());
		assertTrue(r.err().contains("licence list"), r.err());
		assertFalse(remoteHasTag(f, "v2.0.1"));
	}

	@Test
	void theFirstReleaseOfANewLineNeedsNoTrigger() throws Exception {
		Path root = Files.createTempDirectory("auto-release");
		Path remote = root.resolve("remote.git");
		Path work = root.resolve("work");
		git(root, "init", "-q", "--bare", remote.toString());
		git(root, "init", "-q", "-b", "release/2.1", work.toString());
		Files.writeString(work.resolve("release-line.properties"), "visco.line=2.1\nfrank.line=10.4\n");
		writePoms(work, "2.1.0-SNAPSHOT", "10.4.0", "1.2.3");
		Files.writeString(work.resolve("CHANGELOG.md"), "# Changelog\n\n## [Unreleased]\n\n### In short\n- ViscoStore runs on HAPI FHIR 9.\n");
		git(work, "add", "-A");
		git(work, "commit", "-q", "-m", "Start release line 2.1");
		git(work, "push", "-q", remote.toString(), "release/2.1");
		Path notices = root.resolve("built-notices.md");
		Files.writeString(notices, "list 2.1\n");
		Run r = autoRelease(new Fixture(work, remote, notices), "release/2.1", null, Map.of());
		assertEquals(0, r.exit(), r.err());
		String changelog = git(remote, "show", "v2.1.0:CHANGELOG.md");
		assertTrue(changelog.contains("## [2.1.0] — 2026-12-08\n\n### In short\n- ViscoStore runs on HAPI FHIR 9."), changelog);
		assertEquals("Next snapshot 2.1.1-SNAPSHOT [skip ci]", git(remote, "log", "-1", "--format=%s", "release/2.1"));
	}

	@Test
	void theNewestTagOfTheLineCountsNotOtherLines() throws Exception {
		Fixture f = releaseLine();
		git(f.work(), "tag", "v1.3.8");
		String lib = CI + "/lib/release.sh";
		Run r = run(f.work(), Map.of(), "/bin/sh", "-c", ". " + lib + "; rel_last_tag 2.0; rel_version_gt 2.0.10 2.0.9 && echo gt; rel_version_gt 2.0.9 2.0.10 || echo notgt; rel_next_patch 2.0.9");
		assertEquals(0, r.exit(), r.err());
		assertEquals("2.0.0\ngt\nnotgt\n2.0.10", r.out());
	}

	@Test
	void theWeeklyDispatchStartsTheTwoNewestSupportedLines() throws Exception {
		Path dir = Files.createTempDirectory("dispatch");
		Path branches = dir.resolve("branches.txt");
		Files.writeString(branches, "release/1.3\nrelease/2.0\nrelease/2.0.0-prep\nrelease/3.0\nrelease/2.1\nmain\n");
		Run r = run(dir, Map.of("DISPATCH_BRANCHES_FILE", branches.toString(), "RELEASE_API_DRY_RUN", "1"),
			"/bin/sh", CI + "/dispatch-releases.sh");
		assertEquals(0, r.exit(), r.err());
		List<String> posts = r.out().lines().filter(l -> l.startsWith("would POST")).toList();
		assertEquals(2, posts.size(), r.out());
		assertTrue(posts.get(0).contains("\"ref\":\"release/2.1\"") && posts.get(0).contains("\"value\":\"weekly\""), r.out());
		assertTrue(posts.get(1).contains("\"ref\":\"release/3.0\""), r.out());
	}

	/** Line 2.0 went out of support on 30 December 2026. */
	@Test
	void lineTwoZeroIsNotDispatchedAnyMore() throws Exception {
		Path dir = Files.createTempDirectory("dispatch");
		Path branches = dir.resolve("branches.txt");
		for (String others : List.of("", "release/2.1\n")) {
			Files.writeString(branches, "release/1.3\nrelease/2.0\n" + others);
			Run r = run(dir, Map.of("DISPATCH_BRANCHES_FILE", branches.toString(), "RELEASE_API_DRY_RUN", "1"),
				"/bin/sh", CI + "/dispatch-releases.sh");
			assertEquals(0, r.exit(), r.err());
			assertTrue(!r.out().contains("release/2.0\""), r.out());
			assertEquals(others.isEmpty() ? 0 : 1, r.out().lines().filter(l -> l.startsWith("would POST")).count(), r.out());
		}
	}

	@Test
	void aDryRunDispatchAsksTheBranchPipelinesForADryRunToo() throws Exception {
		Path dir = Files.createTempDirectory("dispatch");
		Path branches = dir.resolve("branches.txt");
		Files.writeString(branches, "release/2.1\n");
		Run r = run(dir, Map.of("DISPATCH_BRANCHES_FILE", branches.toString(), "RELEASE_API_DRY_RUN", "1", "AUTO_RELEASE_DRY_RUN", "1"),
			"/bin/sh", CI + "/dispatch-releases.sh");
		assertEquals(0, r.exit(), r.err());
		assertTrue(r.out().contains("\"key\":\"AUTO_RELEASE_DRY_RUN\",\"value\":\"1\""), r.out());
	}

	@Test
	void mainGetsTheNewLicenceListOnlyWhenItChanged() throws Exception {
		Path root = Files.createTempDirectory("notices");
		Path remote = root.resolve("remote.git");
		Path work = root.resolve("work");
		git(root, "init", "-q", "--bare", remote.toString());
		git(root, "init", "-q", "-b", "main", work.toString());
		Files.writeString(work.resolve("THIRD-PARTY-NOTICES.md"), "list A\n");
		git(work, "add", "-A");
		git(work, "commit", "-q", "-m", "Start");
		git(work, "push", "-q", remote.toString(), "main");
		Path built = root.resolve("built-notices.md");
		Map<String, String> env = Map.of("RELEASE_PUSH_URL", remote.toString(), "NOTICES_FILE", built.toString());

		Files.writeString(built, "list A\n");
		Run same = run(work, env, "/bin/sh", CI + "/refresh-notices.sh");
		assertEquals(0, same.exit(), same.err());
		assertTrue(same.out().contains("up to date"), same.out());

		Files.writeString(built, "list B\n");
		Run changed = run(work, env, "/bin/sh", CI + "/refresh-notices.sh");
		assertEquals(0, changed.exit(), changed.err());
		assertEquals("Update the licence list [skip ci]", git(remote, "log", "-1", "--format=%s", "main"));
		assertEquals("list B", git(remote, "show", "main:THIRD-PARTY-NOTICES.md"));
	}

	@Test
	void aMainThatMovedDuringTheBuildIsLeftForTheNextNight() throws Exception {
		Path root = Files.createTempDirectory("notices");
		Path remote = root.resolve("remote.git");
		Path work = root.resolve("work");
		git(root, "init", "-q", "--bare", remote.toString());
		git(root, "init", "-q", "-b", "main", work.toString());
		Files.writeString(work.resolve("THIRD-PARTY-NOTICES.md"), "list A\n");
		git(work, "add", "-A");
		git(work, "commit", "-q", "-m", "Start");
		git(work, "push", "-q", remote.toString(), "main");
		Path other = root.resolve("other");
		git(root, "clone", "-q", "-b", "main", remote.toString(), other.toString());
		Files.writeString(other.resolve("x.txt"), "x\n");
		git(other, "add", "-A");
		git(other, "commit", "-q", "-m", "A merge");
		git(other, "push", "-q", "origin", "main");
		Path built = root.resolve("built-notices.md");
		Files.writeString(built, "list B\n");
		Run r = run(work, Map.of("RELEASE_PUSH_URL", remote.toString(), "NOTICES_FILE", built.toString()), "/bin/sh", CI + "/refresh-notices.sh");
		assertEquals(0, r.exit(), r.err());
		assertTrue(r.out().contains("next nightly run"), r.out());
		assertEquals("A merge", git(remote, "log", "-1", "--format=%s", "main"));
	}

	@Test
	void aRefusedPushWhileMainStayedPutFailsTheJob() throws Exception {
		Path root = Files.createTempDirectory("notices");
		Path remote = root.resolve("remote.git");
		Path work = root.resolve("work");
		git(root, "init", "-q", "--bare", remote.toString());
		git(root, "init", "-q", "-b", "main", work.toString());
		Files.writeString(work.resolve("THIRD-PARTY-NOTICES.md"), "list A\n");
		git(work, "add", "-A");
		git(work, "commit", "-q", "-m", "Start");
		git(work, "push", "-q", remote.toString(), "main");
		// the remote refuses every push (as GitLab does for an expired token); main does not move
		Path hook = remote.resolve("hooks/pre-receive");
		Files.createDirectories(hook.getParent());
		Files.writeString(hook, "#!/bin/sh\nexit 1\n");
		assertEquals(0, run(root, Map.of(), "chmod", "755", hook.toString()).exit());
		Path built = root.resolve("built-notices.md");
		Files.writeString(built, "list B\n");
		Run r = run(work, Map.of("RELEASE_PUSH_URL", remote.toString(), "NOTICES_FILE", built.toString()), "/bin/sh", CI + "/refresh-notices.sh");
		assertEquals(1, r.exit(), r.out() + r.err());
		assertTrue(r.err().contains("main did not move"), r.err());
		assertEquals("Start", git(remote, "log", "-1", "--format=%s", "main"));
	}

	@Test
	void withoutTheBuiltListTheNoticesJobFails() throws Exception {
		Path root = Files.createTempDirectory("notices");
		Path work = root.resolve("work");
		git(root, "init", "-q", "-b", "main", work.toString());
		Files.writeString(work.resolve("THIRD-PARTY-NOTICES.md"), "list A\n");
		git(work, "add", "-A");
		git(work, "commit", "-q", "-m", "Start");
		Run r = run(work, Map.of("NOTICES_FILE", "/nonexistent/list.md"), "/bin/sh", CI + "/refresh-notices.sh");
		assertEquals(1, r.exit(), r.out());
		assertTrue(r.err().contains("no licence list"), r.err());
	}

	@Test
	void aFailedBranchListingFailsTheDispatch() throws Exception {
		Path dir = Files.createTempDirectory("dispatch");
		Run r = run(dir, Map.of("SUITE_RELEASE_TOKEN", "x", "CI_API_V4_URL", "http://127.0.0.1:9", "CI_PROJECT_ID", "2"),
			"/bin/sh", CI + "/dispatch-releases.sh");
		assertTrue(r.exit() != 0, r.out() + r.err());
		assertFalse(r.out().contains("no release branch"), r.out());
	}

	static final String MAIN_FF = "10.4.0-20261125.5e30e4cbe";

	/** main on line 2.1 (Frank!Framework 10.4, a master build), with notes under [Unreleased]; pushed to a bare remote. */
	static Fixture mainBranch() throws Exception {
		Path root = Files.createTempDirectory("new-line");
		Path remote = root.resolve("remote.git");
		Path work = root.resolve("work");
		git(root, "init", "-q", "--bare", remote.toString());
		// like GitLab, the remote takes push options; the hook logs "<ref> <first option>" per pushed ref
		git(remote, "config", "receive.advertisePushOptions", "true");
		Path hook = remote.resolve("hooks/pre-receive");
		Files.createDirectories(hook.getParent());
		Files.writeString(hook, "#!/bin/sh\nwhile read old new ref; do echo \"$ref ${GIT_PUSH_OPTION_0:-}\" >> '"
			+ root.resolve("push-log.txt") + "'; done\n");
		assertEquals(0, run(root, Map.of(), "chmod", "755", hook.toString()).exit());
		git(root, "init", "-q", "-b", "main", work.toString());
		Files.writeString(work.resolve("release-line.properties"), "visco.line=2.1\nfrank.line=10.4\n");
		writePoms(work, "2.1.0-SNAPSHOT", MAIN_FF, "1.2.3");
		Files.writeString(work.resolve("CHANGELOG.md"),
			"# Changelog\n\n## [Unreleased]\n\n### In short\n- ViscoStore runs on HAPI FHIR 9.\n\n## [2.0.0] — 2026-12-04\n\n### In short\nLine 2.0.\n");
		git(work, "add", "-A");
		git(work, "commit", "-q", "-m", "main");
		git(work, "push", "-q", remote.toString(), "main");
		return new Fixture(work, remote, root.resolve("unused"));
	}

	static Run newLine(Fixture f, String versions, Map<String, String> extra) throws Exception {
		Path file = f.work().getParent().resolve("ff-versions.txt");
		Files.writeString(file, versions);
		Path mrs = f.work().getParent().resolve("mrs.json");
		Files.writeString(mrs, "[{\"iid\":1,\"state\":\"opened\"}]");
		Map<String, String> env = new HashMap<>(Map.of(
			"FF_VERSIONS_FILE", file.toString(),
			"NEW_LINE_MRS_FILE", mrs.toString(),
			"RELEASE_PUSH_URL", f.remote().toString(),
			"RELEASE_API_DRY_RUN", "1",
			"CI_COMMIT_BRANCH", "main"));
		env.putAll(extra);
		return run(f.work(), env, "/bin/sh", CI + "/new-line.sh");
	}

	static boolean remoteHasBranch(Fixture f, String branch) throws Exception {
		return !git(f.remote(), "branch", "--list", branch).isBlank();
	}

	@Test
	void withoutTheFrankFrameworkReleaseMainStaysTheBleedingEdge() throws Exception {
		Fixture f = mainBranch();
		Run r = newLine(f, "10.3.0\n" + MAIN_FF + "\n", Map.of());
		assertEquals(0, r.exit(), r.err());
		assertTrue(r.out().contains("no Frank!Framework 10.4 release yet"), r.out());
		assertFalse(remoteHasBranch(f, "release/2.1"));
	}

	@Test
	void aFrankFrameworkMinorStartsTheLineAndProposesMainsNextLine() throws Exception {
		Fixture f = mainBranch();
		Run r = newLine(f, "10.3.0\n10.4.0\n10.4.1\n" + MAIN_FF + "\n10.5.0-20261210.abc123def\n10.5.0-20261211.fed321cba\n", Map.of());
		assertEquals(0, r.exit(), r.err());
		// the new release line, on the newest 10.4 release, with every pom moved
		assertTrue(remoteHasBranch(f, "release/2.1"), r.out());
		assertTrue(git(f.remote(), "show", "release/2.1:pom.xml").contains("<frankframework.version>10.4.1</frankframework.version>"));
		assertTrue(git(f.remote(), "show", "release/2.1:viscolink/pom.xml").contains("<frankframework.version>10.4.1</frankframework.version>"));
		assertTrue(git(f.remote(), "show", "release/2.1:pom.xml").contains("<version>2.1.0-SNAPSHOT</version>"));
		// main's next line, as a merge request
		assertTrue(remoteHasBranch(f, "auto/next-line-2.2"), r.out());
		assertEquals("visco.line=2.2\nfrank.line=10.5", git(f.remote(), "show", "auto/next-line-2.2:release-line.properties"));
		String pom = git(f.remote(), "show", "auto/next-line-2.2:viscolink/pom.xml");
		assertTrue(pom.contains("<version>2.2.0-SNAPSHOT</version>") && pom.contains("<frankframework.version>10.5.0-20261211.fed321cba</frankframework.version>"), pom);
		String changelog = git(f.remote(), "show", "auto/next-line-2.2:CHANGELOG.md");
		assertTrue(changelog.contains("## [Unreleased]\n\n## [2.1.0]\n\n### In short\n- ViscoStore runs on HAPI FHIR 9."), changelog);
		assertTrue(r.out().contains("would POST /merge_requests") && r.out().contains("Move main to line 2.2"), r.out());
		// the release line's push starts its pipeline (the first release); the proposal's push skips CI
		String log = Files.readString(f.work().getParent().resolve("push-log.txt"));
		assertTrue(log.contains("refs/heads/release/2.1 \n"), log);
		assertTrue(log.contains("refs/heads/auto/next-line-2.2 ci.skip\n"), log);
	}

	/** 2026-12-29: the proposal for line 3.0 was red because this hand-kept list still named the old jars. */
	@Test
	void theHandKeptLibraryListFollowsTheFrankFrameworkVersion() throws Exception {
		Fixture f = mainBranch();
		String list = "viscorunner/src/test/resources/golden/health-webapp-libs.txt";
		Path libs = f.work().resolve(list);
		Files.createDirectories(libs.getParent());
		Files.writeString(libs, "credentialprovider-" + MAIN_FF + ".jar\nfrankframework-ladybug-common-" + MAIN_FF + ".jar\nother-" + MAIN_FF + ".jar\n");
		git(f.work(), "add", "-A");
		git(f.work(), "commit", "-q", "-m", "library list");
		String next = "10.5.0-20261211.fed321cba";
		Run r = newLine(f, "10.4.0\n" + MAIN_FF + "\n" + next + "\n", Map.of());
		assertEquals(0, r.exit(), r.err());
		assertEquals("credentialprovider-10.4.0.jar\nfrankframework-ladybug-common-10.4.0.jar\nother-" + MAIN_FF + ".jar",
			git(f.remote(), "show", "release/2.1:" + list));
		assertEquals("credentialprovider-" + next + ".jar\nfrankframework-ladybug-common-" + next + ".jar\nother-" + MAIN_FF + ".jar",
			git(f.remote(), "show", "auto/next-line-2.2:" + list));
	}

	/** 2026-12-26: a person had moved main onto 10.4.0 before the job ran, so there was no pin left to change. */
	@Test
	void aMainAlreadyOnTheReleaseStartsTheLineToo() throws Exception {
		Fixture f = mainBranch();
		writePoms(f.work(), "2.1.0-SNAPSHOT", "10.4.0", "1.2.3");
		git(f.work(), "commit", "-q", "-am", "main on Frank!Framework 10.4.0");
		git(f.work(), "push", "-q", f.remote().toString(), "main");
		Run r = newLine(f, "10.4.0\n" + MAIN_FF + "\n10.5.0-20261210.abc123def\n", Map.of());
		assertEquals(0, r.exit(), r.out() + r.err());
		assertTrue(remoteHasBranch(f, "release/2.1"), r.out());
		assertTrue(git(f.remote(), "show", "release/2.1:pom.xml").contains("<frankframework.version>10.4.0</frankframework.version>"));
		assertTrue(git(f.remote(), "log", "-1", "--format=%s", "release/2.1").contains("Start release line 2.1 on Frank!Framework 10.4.0"));
		assertTrue(remoteHasBranch(f, "auto/next-line-2.2"), r.out());
	}

	@Test
	void staleLocalBranchesFromAFailedPushDoNotStopTheRun() throws Exception {
		Fixture f = mainBranch();
		// left behind by an earlier run whose pushes were refused (a cached build directory)
		git(f.work(), "branch", "release/2.1");
		git(f.work(), "branch", "auto/next-line-2.2");
		Run r = newLine(f, "10.4.0\n10.5.0-20261210.abc123def\n", Map.of());
		assertEquals(0, r.exit(), r.out() + r.err());
		assertTrue(remoteHasBranch(f, "release/2.1"), r.out());
		assertTrue(remoteHasBranch(f, "auto/next-line-2.2"), r.out());
	}

	@Test
	void aClosedMergeRequestIsNotOpenedAgain() throws Exception {
		Fixture f = mainBranch();
		String versions = "10.4.0\n10.5.0-20261210.abc123def\n";
		assertEquals(0, newLine(f, versions, Map.of()).exit());
		git(f.work(), "checkout", "-q", "main");
		Path closed = f.work().getParent().resolve("closed.json");
		Files.writeString(closed, "[{\"iid\":1,\"state\":\"closed\"}]");
		Run again = newLine(f, versions, Map.of("NEW_LINE_MRS_FILE", closed.toString()));
		assertEquals(0, again.exit(), again.err());
		assertFalse(again.out().contains("would POST"), again.out());
	}

	@Test
	void aNewFrankFrameworkMajorMeansTheNextMajorLine() throws Exception {
		Fixture f = mainBranch();
		Run r = newLine(f, "10.4.0\n11.0.0-20261215.0123abcde\n", Map.of());
		assertEquals(0, r.exit(), r.err());
		assertTrue(remoteHasBranch(f, "auto/next-line-3.0"), r.out());
		assertEquals("visco.line=3.0\nfrank.line=11.0", git(f.remote(), "show", "auto/next-line-3.0:release-line.properties"));
	}

	@Test
	void withoutAMasterBuildOfTheNextMinorOnlyTheLineStarts() throws Exception {
		Fixture f = mainBranch();
		Run r = newLine(f, "10.4.0\n" + MAIN_FF + "\n", Map.of());
		assertEquals(0, r.exit(), r.err());
		assertTrue(remoteHasBranch(f, "release/2.1"));
		assertTrue(r.out().contains("no master build of the Frank!Framework minor after 10.4 yet"), r.out());
		assertFalse(r.out().contains("would POST"), r.out());
	}

	@Test
	void aSecondRunChangesNothing() throws Exception {
		Fixture f = mainBranch();
		String versions = "10.4.0\n10.5.0-20261210.abc123def\n";
		assertEquals(0, newLine(f, versions, Map.of()).exit());
		git(f.work(), "checkout", "-q", "main");
		Run again = newLine(f, versions, Map.of());
		assertEquals(0, again.exit(), again.err());
		assertTrue(again.out().contains("release/2.1 exists already"), again.out());
		assertTrue(again.out().contains("auto/next-line-2.2 exists already"), again.out());
		assertFalse(again.out().contains("would POST"), again.out());
	}

	@Test
	void autoReleaseDryRunPushesNothingFromNewLine() throws Exception {
		Fixture f = mainBranch();
		Run r = newLine(f, "10.4.0\n10.5.0-20261210.abc123def\n", Map.of("AUTO_RELEASE_DRY_RUN", "1"));
		assertEquals(0, r.exit(), r.err());
		assertTrue(r.out().contains("dry run: would push"), r.out());
		assertFalse(remoteHasBranch(f, "release/2.1"));
		assertFalse(remoteHasBranch(f, "auto/next-line-2.2"));
	}

	@Test
	void aBranchWithoutAnOpenMergeRequestGetsOne() throws Exception {
		Fixture f = mainBranch();
		String versions = "10.4.0\n10.5.0-20261210.abc123def\n";
		// the push lands, the API call fails (no token): the run fails
		Run first = newLine(f, versions, Map.of("RELEASE_API_DRY_RUN", ""));
		assertTrue(first.exit() != 0, first.out() + first.err());
		assertTrue(remoteHasBranch(f, "auto/next-line-2.2"));
		// the next run finds the branch without a merge request and opens it
		git(f.work(), "checkout", "-q", "main");
		Path none = f.work().getParent().resolve("none.json");
		Files.writeString(none, "[]");
		Run again = newLine(f, versions, Map.of("NEW_LINE_MRS_FILE", none.toString()));
		assertEquals(0, again.exit(), again.err());
		assertTrue(again.out().contains("would POST /merge_requests"), again.out());
	}

	@Test
	void aFailedListOfMergeRequestsStopsTheRun() throws Exception {
		Fixture f = mainBranch();
		String versions = "10.4.0\n10.5.0-20261210.abc123def\n";
		assertEquals(0, newLine(f, versions, Map.of()).exit());
		git(f.work(), "checkout", "-q", "main");
		Run again = newLine(f, versions, Map.of("NEW_LINE_MRS_FILE", "/nonexistent/mrs.json"));
		assertTrue(again.exit() != 0, again.out() + again.err());
	}
}
