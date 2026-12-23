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
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** scripts/ci/check-frankdoc.sh: a runtime war whose Frank!Framework cannot serve FrankConfig.xsd is refused. */
class FrankDocCheckTest {

	private static final String SCRIPT = CiScriptsTest.REPO.resolve("scripts/ci/check-frankdoc.sh").toString();
	private static final String CORE = "WEB-INF/lib/frankframework-core-10.3.0.jar";
	private static final String SERVED = "META-INF/resources/iaf/frankdoc/xml/xsd/FrankConfig.xsd";
	private static final String INTERNAL = "xml/xsd/FrankConfig.xsd";
	private static final byte[] SCHEMA = "<xs:schema><xs:element name=\"Configuration\"/></xs:schema>".getBytes(StandardCharsets.UTF_8);

	@TempDir
	Path dir;

	private static byte[] zip(Map<String, byte[]> entries) throws IOException {
		ByteArrayOutputStream bytes = new ByteArrayOutputStream();
		try (ZipOutputStream zip = new ZipOutputStream(bytes)) {
			for (Map.Entry<String, byte[]> e : entries.entrySet()) {
				zip.putNextEntry(new ZipEntry(e.getKey()));
				zip.write(e.getValue());
				zip.closeEntry();
			}
		}
		return bytes.toByteArray();
	}

	private CiScriptsTest.Run check(Map<String, byte[]> warEntries) throws Exception {
		Path war = dir.resolve("viscolink.war");
		Files.write(war, zip(warEntries));
		return CiScriptsTest.sh(dir, Map.of(), "/bin/sh", SCRIPT, war.toString());
	}

	@Test
	void aWarThatServesTheSchemaPasses() throws Exception {
		CiScriptsTest.Run r = check(Map.of(CORE, zip(Map.of(SERVED, SCHEMA))));
		assertEquals(0, r.exit(), r.err());
	}

	/** The jar of 2026-11-23: the schema is in it, but not where the runtime serves it from. */
	@Test
	void aCoreJarWithoutFrankDocIsRefused() throws Exception {
		CiScriptsTest.Run r = check(Map.of(CORE, zip(Map.of(INTERNAL, SCHEMA))));
		assertEquals(1, r.exit(), r.out());
		assertTrue(r.err().contains("frankframework-core-10.3.0.jar") && r.err().contains(SERVED), r.err());
	}

	@Test
	void anEmptySchemaIsRefused() throws Exception {
		CiScriptsTest.Run r = check(Map.of(CORE, zip(Map.of(SERVED, new byte[0]))));
		assertEquals(1, r.exit(), r.out());
	}

	@Test
	void aWarWithoutOrWithTwoCoreJarsIsRefused() throws Exception {
		assertEquals(1, check(Map.of("WEB-INF/web.xml", new byte[] {1})).exit());
		Map<String, byte[]> two = new LinkedHashMap<>();
		two.put(CORE, zip(Map.of(SERVED, SCHEMA)));
		two.put("WEB-INF/lib/frankframework-core-10.4.0.jar", zip(Map.of(SERVED, SCHEMA)));
		assertEquals(1, check(two).exit());
	}

	@Test
	void aMissingWarIsRefused() throws Exception {
		CiScriptsTest.Run r = CiScriptsTest.sh(dir, Map.of(), "/bin/sh", SCRIPT, dir.resolve("viscolink-*.war").toString());
		assertEquals(1, r.exit(), r.out());
	}

	/** Both jobs build the war from their own Maven cache, so both check it. */
	@Test
	void theTestJobAndThePublishStagingRunTheCheck() throws Exception {
		assertTrue(Files.readString(CiScriptsTest.REPO.resolve(".gitlab-ci.yml"))
				.contains("- sh scripts/ci/check-frankdoc.sh viscolink/target/viscolink-*.war"), "the test job");
		assertTrue(Files.readString(CiScriptsTest.REPO.resolve("scripts/ci/stage-publish.sh"))
				.contains("check-frankdoc.sh\" \"$out/viscolink.war\""), "stage-publish.sh");
	}
}
