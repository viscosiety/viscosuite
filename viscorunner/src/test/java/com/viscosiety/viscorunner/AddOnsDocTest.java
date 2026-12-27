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
import java.util.Locale;

import org.junit.jupiter.api.Test;

/** docs/add-ons.md: the public extension points; it names no commercial add-on and no internal place. */
class AddOnsDocTest {

	static final Path DOC = Path.of("..").toAbsolutePath().normalize().resolve("docs/add-ons.md");

	@Test
	void thePageListsTheFiveExtensionPoints() throws IOException {
		String doc = Files.readString(DOC);
		for (String must : List.of("kind: war", "deployAs: overlay/<context>", "servlet.<name>.authenticator",
				"`properties`", "com.visco:viscolink:<version>:classes", "META-INF/viscolink-version.properties",
				"examples/add-on", "org.frankframework")) {
			assertTrue(doc.contains(must), "docs/add-ons.md names " + must);
		}
	}

	@Test
	void thePageNamesNoInternals() throws IOException {
		String doc = Files.readString(DOC).toLowerCase(Locale.ROOT);
		for (String mustNot : List.of("viscoforge", "viscocontrol", "commercial/", "foundry", "token")) {
			assertFalse(doc.contains(mustNot), "docs/add-ons.md must not name " + mustNot);
		}
	}
}
