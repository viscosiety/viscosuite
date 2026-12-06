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

import static com.viscosiety.viscorunner.CiScriptsTest.REPO;
import static com.viscosiety.viscorunner.CiScriptsTest.sh;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import org.junit.jupiter.api.Test;

import com.viscosiety.viscorunner.CiScriptsTest.Run;

/** scripts/ci/home-branch.sh: the branch of this project that carries release line A.B (release/A.B, else main), through a fake curl. */
class HomeBranchTest {

	static final String HOME_BRANCH_SH = REPO.resolve("scripts/ci/home-branch.sh").toString();

	/** A fake curl for the repository API: the branch release/2.0 answers branchStatus, main's release-line.properties mainStatus. */
	static Run homeBranch(String version, int branchStatus, int mainStatus, String mainLine) throws Exception {
		Path dir = Files.createTempDirectory("fakecurl-home");
		Path curl = dir.resolve("curl");
		String api = "https://example.invalid/api/v4/projects/2/repository";
		Files.writeString(curl, "#!/bin/sh\n"
				+ "url=''; out=''\n"
				+ "while [ $# -gt 0 ]; do case \"$1\" in --output) out=$2; shift 2 ;; --write-out) shift 2 ;; -*) shift ;; *) url=$1; shift ;; esac; done\n"
				+ "case \"$url\" in\n"
				+ "  '" + api + "/branches/release%2F2.0') printf '" + branchStatus + "' ;;\n"
				+ "  '" + api + "/files/release-line.properties/raw?ref=main') printf 'visco.line=" + mainLine + "\\n' > \"$out\"; printf '" + mainStatus + "' ;;\n"
				+ "  *) echo \"unexpected $url\" >&2; exit 22 ;;\n"
				+ "esac\n");
		assertTrue(curl.toFile().setExecutable(true));
		return sh(REPO, Map.of("PATH", dir + ":" + System.getenv("PATH"),
				"CI_API_V4_URL", "https://example.invalid/api/v4", "CI_PROJECT_ID", "2"), "/bin/sh", HOME_BRANCH_SH, version);
	}

	@Test
	void theReleaseBranchCarriesItsLine() throws Exception {
		Run r = homeBranch("2.0.1", 200, 200, "2.1");
		assertEquals(0, r.exit(), r.err());
		assertEquals("release/2.0", r.out());
	}

	@Test
	void mainCarriesALineThatHasNoReleaseBranchYet() throws Exception {
		Run r = homeBranch("2.0.0", 404, 200, "2.0");
		assertEquals(0, r.exit(), r.err());
		assertEquals("main", r.out());
	}

	@Test
	void aLineWithoutAHomeBranchIsRefused() throws Exception {
		Run r = homeBranch("2.0.1", 404, 200, "2.1");
		assertEquals(1, r.exit());
		assertTrue(r.err().contains("no branch release/2.0") && r.err().contains("main is on line 2.1"), r.err());
	}

	@Test
	void anUnreadableBranchStopsTheLookup() throws Exception {
		Run r = homeBranch("2.0.1", 500, 200, "2.1");
		assertEquals(1, r.exit());
		assertTrue(r.err().contains("cannot read branch release/2.0") && r.err().contains("HTTP 500"), r.err());
	}

	@Test
	void anUnreadableMainStopsTheLookup() throws Exception {
		Run r = homeBranch("2.0.1", 404, 500, "2.1");
		assertEquals(1, r.exit());
		assertTrue(r.err().contains("cannot read main's release-line.properties"), r.err());
	}

	@Test
	void homeBranchTakesAViscoSuiteReleaseNumberOnly() throws Exception {
		Run r = homeBranch("2.0.1.2", 200, 200, "2.1");
		assertEquals(1, r.exit());
		assertTrue(r.err().contains("expected A.B.C"), r.err());
	}

	/** A curl that times out (exit 28) is refused, and every call carries --max-time 20. */
	@Test
	void aTimedOutCurlIsRefusedAndEveryCallIsTimeLimited() throws Exception {
		Path dir = Files.createTempDirectory("fakecurl-home-timeout");
		Path log = dir.resolve("calls.log");
		Path curl = dir.resolve("curl");
		Files.writeString(curl, "#!/bin/sh\necho \"$*\" >> '" + log + "'\nexit 28\n");
		assertTrue(curl.toFile().setExecutable(true));
		Run r = sh(REPO, Map.of("PATH", dir + ":" + System.getenv("PATH"),
				"CI_API_V4_URL", "https://example.invalid/api/v4", "CI_PROJECT_ID", "2"), "/bin/sh", HOME_BRANCH_SH, "2.0.1");
		assertEquals(1, r.exit(), r.err());
		java.util.List<String> calls = Files.readAllLines(log);
		assertTrue(!calls.isEmpty() && calls.stream().allMatch(c -> c.contains("--max-time 20")), calls.toString());
	}
}
