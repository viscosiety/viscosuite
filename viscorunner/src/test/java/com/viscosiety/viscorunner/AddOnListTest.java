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
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import com.viscosiety.viscorunner.CiScriptsTest.Run;

/** scripts/ci/add-on-list.sh: the example add-on's components list, read by the real fetcher. */
class AddOnListTest {

	static final String ADD_ON_LIST_SH = REPO.resolve("scripts/ci/add-on-list.sh").toString();
	static final String FETCH_SH = REPO.resolve("viscorunner/src/scripts/fetch-components").toString();

	static Path zipWith(Path file, String entry, String content) throws IOException {
		try (java.util.zip.ZipOutputStream z = new java.util.zip.ZipOutputStream(Files.newOutputStream(file))) {
			z.putNextEntry(new java.util.zip.ZipEntry(entry));
			z.write(content.getBytes(StandardCharsets.UTF_8));
			z.closeEntry();
		}
		return file;
	}

	@Test
	void theAddOnListNamesBothComponentsWithTheirSha256() throws Exception {
		Path dir = Files.createTempDirectory("add-on");
		zipWith(dir.resolve("example-add-on-web.zip"), "index.html", "<h1>ViscoSuite example add-on</h1>");
		zipWith(dir.resolve("example-add-on-overlay.zip"), "WEB-INF/lib/example-add-on.jar", "jar bytes");
		Run r = sh(REPO, Map.of(), "/bin/sh", ADD_ON_LIST_SH, dir.toString(), "smoke", "file:///addon");
		assertEquals(0, r.exit(), r.err());
		List<String> lines = r.out().lines().toList();
		assertEquals(3, lines.size(), r.out());
		assertEquals("release example-smoke", lines.get(0));
		assertTrue(lines.get(1).matches("example-web war smoke file:///addon/example-add-on-web\\.zip [0-9a-f]{64} example-add-on"), lines.get(1));
		assertTrue(lines.get(2).matches("example-overlay overlay smoke file:///addon/example-add-on-overlay\\.zip [0-9a-f]{64} overlay/runtime"), lines.get(2));
	}

	@Test
	void theAddOnListFeedsTheFetcher() throws Exception {
		assumeTrue(Files.isExecutable(Path.of("/usr/bin/unzip")), "needs unzip");
		Path dir = Files.createTempDirectory("add-on");
		zipWith(dir.resolve("example-add-on-web.zip"), "index.html", "<h1>ViscoSuite example add-on</h1>");
		zipWith(dir.resolve("example-add-on-overlay.zip"), "WEB-INF/lib/example-add-on.jar", "jar bytes");
		Run list = sh(REPO, Map.of(), "/bin/sh", ADD_ON_LIST_SH, dir.toString(), "smoke");
		assertEquals(0, list.exit(), list.err());
		Path listFile = dir.resolve("add-on.list");
		Files.writeString(listFile, list.out() + "\n");
		Path components = dir.resolve("components");
		Run fetch = sh(dir, Map.of("VF_COMPONENTS_DIR", components.toString()), "/bin/sh", FETCH_SH, listFile.toString());
		assertEquals(0, fetch.exit(), fetch.err());
		assertTrue(Files.isRegularFile(components.resolve("webapps/example-add-on.war")), "the war is placed as its own context");
		assertTrue(Files.isRegularFile(components.resolve("overlay/runtime/WEB-INF/lib/example-add-on.jar")), "the jar lands in the runtime's overlay");
		String manifest = Files.readString(components.resolve("MANIFEST"));
		assertTrue(manifest.contains("component=example-web war smoke") && manifest.contains("component=example-overlay overlay smoke"), manifest);
	}

	@Test
	void theAddOnListNamesAMissingZip() throws Exception {
		Path dir = Files.createTempDirectory("add-on");
		zipWith(dir.resolve("example-add-on-web.zip"), "index.html", "x");
		Run r = sh(REPO, Map.of(), "/bin/sh", ADD_ON_LIST_SH, dir.toString(), "smoke");
		assertEquals(1, r.exit());
		assertTrue(r.err().contains("example-add-on-overlay.zip not found"), r.err());
	}

	/** A failing hash tool stops the script before anything is printed. */
	@Test
	void aFailingHashPrintsNoList() throws Exception {
		Path dir = Files.createTempDirectory("add-on");
		zipWith(dir.resolve("example-add-on-web.zip"), "index.html", "x");
		zipWith(dir.resolve("example-add-on-overlay.zip"), "WEB-INF/lib/a.jar", "y");
		Path fake = Files.createTempDirectory("fakehash");
		for (String n : List.of("sha256sum", "shasum")) {
			Path f = fake.resolve(n);
			Files.writeString(f, "#!/bin/sh\nexit 1\n");
			assertTrue(f.toFile().setExecutable(true));
		}
		Run r = sh(REPO, Map.of("PATH", fake + ":" + System.getenv("PATH")), "/bin/sh", ADD_ON_LIST_SH, dir.toString(), "smoke");
		assertTrue(r.exit() != 0, "exit " + r.exit());
		assertEquals("", r.out());
	}
}
