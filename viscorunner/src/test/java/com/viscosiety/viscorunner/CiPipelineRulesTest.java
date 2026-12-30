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

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.Test;

/** Rules of .gitlab-ci.yml jobs whose mistakes would only show in a release pipeline, read as text. */
class CiPipelineRulesTest {

	static final Path REPO = Path.of("..").toAbsolutePath().normalize();
	static final String TAG_RULE = "- if: '$CI_COMMIT_TAG =~ /^v\\d+\\.\\d+\\.\\d+$/'";
	static final String SCHEDULE_NEVER = "- if: '$CI_PIPELINE_SOURCE == \"schedule\"'\n      when: never";

	/** The lines of one top-level job: its own line up to the next top-level key. */
	static String job(String name) throws IOException {
		List<String> lines = Files.readAllLines(REPO.resolve(".gitlab-ci.yml"));
		StringBuilder b = new StringBuilder();
		boolean in = false;
		for (String l : lines) {
			if (!in) {
				if (l.startsWith(name + ":")) {
					in = true;
					b.append(l).append('\n');
				}
				continue;
			}
			if (!l.isEmpty() && !l.startsWith(" ") && !l.startsWith("#")) {
				break;
			}
			b.append(l).append('\n');
		}
		assertTrue(in, name + " is a job in .gitlab-ci.yml");
		return b.toString();
	}

	static final String EXACT_RULES = "  rules:\n    " + SCHEDULE_NEVER.replace("\n      ", "\n      ") + "\n    " + TAG_RULE + "\n";

	/** The whole rules list of a job (the last key of the job), compared exactly: no extra rule, no changed one. */
	static void assertExactRules(String name, String job) {
		int at = job.indexOf("\n  rules:\n");
		assertTrue(at >= 0, name + " has rules: " + job);
		StringBuilder r = new StringBuilder();
		for (String l : job.substring(at + 1).split("\n")) {
			if (l.isBlank() || l.startsWith("#")) {
				break;
			}
			r.append(l).append('\n');
		}
		String rules = r.toString();
		assertTrue(rules.equals(EXACT_RULES), name + " has exactly the schedule-never and the release-tag rule, found:\n" + rules);
		assertFalse(job.contains("extends:"), name + " does not extend another job (rules could come from there)");
		assertFalse(job.contains("<<:"), name + " has no YAML merge key (rules could come from there)");
	}

	@Test
	void theProReleaseIsTriggeredOnAReleaseTagOnlyAndWaitedFor() throws IOException {
		String t = job("trigger:viscocontrol-release");
		assertTrue(t.contains("project: $CONTROL_PROJECT\n"), t);
		assertTrue(t.contains("branch: $CONTROL_BRANCH"), t);
		assertTrue(t.contains("strategy: depend"), t);
		assertTrue(t.contains("UPSTREAM_RELEASE: \"$CONTROL_RELEASE\""), t);
		assertTrue(t.contains("CONTROL_AUTO_RELEASE: \"1\""), t);
		assertFalse(t.contains("FORGE_"), "an old CI name is back: " + t);
		assertTrue(t.contains("job: prepare:viscocontrol-release"), t);
		assertTrue(t.matches("(?s).*\\n  inherit:\\n    variables: false\\n.*"), "global variables are not passed downstream: " + t);
		assertTrue(t.indexOf("inherit:") < t.indexOf("\n  rules:\n"), "inherit comes before rules: " + t);
		assertTrue(t.contains(TAG_RULE), t);
		assertTrue(t.contains(SCHEDULE_NEVER), t);
		assertFalse(t.contains("allow_failure"), "a failed add-on release fails the tag pipeline: " + t);
		assertFalse(t.contains("merge_request"), t);
		assertFalse(t.contains("CI_COMMIT_BRANCH"), t);
		assertExactRules("trigger:viscocontrol-release", t);
	}

	@Test
	void theBranchIsPreparedOnAReleaseTagOnlyAfterTheBom() throws IOException {
		String p = job("prepare:viscocontrol-release");
		assertTrue(p.contains("job: release:bom"), p);
		assertTrue(p.contains("sh scripts/ci/home-branch.sh \"$VERSION\""), p);
		assertTrue(p.contains("dotenv: control-release.env"), p);
		assertTrue(p.contains(TAG_RULE), p);
		assertTrue(p.contains(SCHEDULE_NEVER), p);
		assertFalse(p.contains("merge_request"), p);
		assertFalse(p.contains("CI_COMMIT_BRANCH"), p);
		assertFalse(p.contains("allow_failure"), p);
		assertExactRules("prepare:viscocontrol-release", p);
	}

	@Test
	void theMainTriggerIsUnchanged() throws IOException {
		String m = job("trigger:viscocontrol");
		assertTrue(m.contains("allow_failure: true"), m);
		assertTrue(m.contains("branch: main"), m);
		assertTrue(m.contains("project: $CONTROL_PROJECT\n"), m);
		assertTrue(m.contains("- if: '$CI_COMMIT_BRANCH == \"main\"'"), m);
		assertFalse(m.contains("CI_COMMIT_TAG"), m);
	}

	/** One heavy job per machine is the runners' setting (limit = 1); a resource group would leave other machines idle. */
	@Test
	void theHeavyJobsKeepTheirOneTagAndNoLock() throws IOException {
		for (String name : List.of("test", "integration-test", "notices:main")) {
			String j = job(name);
			assertTrue(j.contains("tags: [heavy]"), name + ": " + j);
			assertFalse(j.contains("resource_group"), name + ": " + j);
		}
	}

	@Test
	void theExampleAddOnIsBuiltAndHandedToTheImageJobs() throws IOException {
		assertTrue(job("test").contains("install -pl viscolink,packs/health,viscostore,examples/add-on"), job("test"));
		String p = job("package");
		assertTrue(p.contains("install -pl viscolink,packs/health,viscostore,examples/add-on -DskipTests -DskipITs"), p);
		assertTrue(p.contains("- examples/add-on/target/example-add-on-web.zip"), p);
		assertTrue(p.contains("- examples/add-on/target/example-add-on-overlay.zip"), p);
	}

	@Test
	void theBaseImageOnAmd64RunsTheAddOnSmoke() throws IOException {
		String build = job(".docker-build");
		assertTrue(build.contains("- if [ \"${ADD_ON_SMOKE:-}\" = 1 ]; then sh scripts/ci/smoke-add-on.sh"
				+ " \"$CI_REGISTRY_IMAGE/$IMAGE_NAME:$CI_COMMIT_SHA-$CI_PIPELINE_ID-$ARCH\" examples/add-on/target; fi"), build);
		assertTrue(build.indexOf("smoke-add-on.sh") < build.indexOf("docker push"), "the smoke runs before the push: " + build);
		assertTrue(job("docker:viscobase:amd64").contains("ADD_ON_SMOKE: \"1\""), job("docker:viscobase:amd64"));
		for (String other : List.of("docker:viscobase:arm64", "docker:viscosuite:amd64", "docker:viscolink:amd64")) {
			assertFalse(job(other).contains("ADD_ON_SMOKE"), other);
		}
	}

	/**
	 * A script line written as a plain YAML scalar must not hold ": " (colon and space): YAML then reads the
	 * line as a key, GitLab refuses the whole file ("script config should be a string") and every pipeline
	 * fails with no jobs. Happened once with an echo; quote such a line.
	 */
	@Test
	void noPlainScriptLineHoldsAColonAndASpace() throws IOException {
		List<String> lines = Files.readAllLines(REPO.resolve(".gitlab-ci.yml"));
		int section = -1;
		for (int i = 0; i < lines.size(); i++) {
			String l = lines.get(i);
			int indent = l.length() - l.stripLeading().length();
			if (section >= 0 && !l.isBlank() && indent <= section) {
				section = -1;
			}
			if (l.stripLeading().matches("(before_script|script|after_script):\\s*")) {
				section = indent;
				continue;
			}
			if (section < 0) {
				continue;
			}
			String t = l.stripLeading();
			if (t.startsWith("- ")) {
				String item = t.substring(2);
				boolean plain = !(item.startsWith("'") || item.startsWith("\"") || item.startsWith("|") || item.startsWith(">"));
				assertFalse(plain && item.contains(": "), ".gitlab-ci.yml line " + (i + 1) + " is read as a key, quote it: " + l);
			}
		}
	}
}
