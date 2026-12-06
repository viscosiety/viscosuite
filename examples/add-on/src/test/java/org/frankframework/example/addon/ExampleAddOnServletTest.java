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

package org.frankframework.example.addon;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.IOException;
import java.io.Reader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Properties;

import org.junit.jupiter.api.Test;

class ExampleAddOnServletTest {

	@Test
	void withoutRolesOnlyARoleNobodyHoldsGrantsAccess() {
		assertEquals(List.of(ExampleAddOnServlet.UNCONFIGURED_ROLE), ExampleAddOnServlet.requiredRoles(null));
		assertEquals(List.of(ExampleAddOnServlet.UNCONFIGURED_ROLE), ExampleAddOnServlet.requiredRoles(" , "));
	}

	@Test
	void rolesAreACommaList() {
		assertEquals(List.of("ExampleCaller", "IbisAdmin"), ExampleAddOnServlet.requiredRoles(" ExampleCaller , ,IbisAdmin"));
	}

	@Test
	void theBodyCarriesTheGreetingAsJson() {
		assertEquals("{\"addOn\":\"example\",\"greeting\":\"hello\"}", ExampleAddOnServlet.body("hello"));
	}

	@Test
	void theGreetingIsEscaped() {
		assertEquals("{\"addOn\":\"example\",\"greeting\":\"say \\\"hi\\\"\\n\\\\\\u0001\"}",
				ExampleAddOnServlet.body("say \"hi\"\n\\\u0001"));
	}

	@Test
	void aMissingGreetingIsEmpty() {
		assertEquals("{\"addOn\":\"example\",\"greeting\":\"\"}", ExampleAddOnServlet.body(null));
	}

	@Test
	void theNameAndPathAreTheOnesTheGateAndTheSmokeUse() {
		ExampleAddOnServlet servlet = new ExampleAddOnServlet();
		assertEquals("exampleAddOn", servlet.getName());
		assertEquals("/api-service/example-add-on", servlet.getUrlMapping());
		assertEquals("servlet.exampleAddOn.securityRoles", ExampleAddOnServlet.SECURITY_ROLES_PROPERTY);
	}

	@Test
	void theAddOnDefinesItsOwnProperty() throws IOException {
		Properties p = new Properties();
		try (Reader in = Files.newBufferedReader(Path.of("src/main/resources/DeploymentSpecifics.properties"))) {
			p.load(in);
		}
		assertEquals("hello from the example add-on", p.getProperty(ExampleAddOnServlet.GREETING_PROPERTY));
	}
}
