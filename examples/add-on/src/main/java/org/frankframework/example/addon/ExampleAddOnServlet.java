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

import java.io.IOException;
import java.io.Serial;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.frankframework.http.AbstractHttpServlet;
import org.frankframework.lifecycle.IbisInitializer;
import org.frankframework.util.AppConstants;

/**
 * The example add-on's servlet (docs/add-ons.md, extension points 3 and 4). Registered by the Frank!Framework's
 * {@code @IbisInitializer} component scan, which only covers the {@code org.frankframework} package: hence this
 * package name. A release list names it in {@code servlets} ({@code exampleAddOn}), so the platform renders its gate
 * as {@code servlet.exampleAddOn.authenticator} and {@code servlet.exampleAddOn.securityRoles}.
 *
 * <p>It checks the roles itself as well: without {@code securityRoles} the required role is one nobody holds, so the
 * servlet never answers 200 without its gate. It answers the add-on's own property {@code example.addon.greeting},
 * whose default is in this jar's {@code DeploymentSpecifics.properties}.</p>
 */
@IbisInitializer
public class ExampleAddOnServlet extends AbstractHttpServlet {

	@Serial
	private static final long serialVersionUID = 1L;

	static final String NAME = "exampleAddOn";
	static final String URL_MAPPING = "/api-service/example-add-on";
	static final String SECURITY_ROLES_PROPERTY = "servlet." + NAME + ".securityRoles";
	static final String GREETING_PROPERTY = "example.addon.greeting";
	/** Deliberately a role no login could hold: an unconfigured gate stays shut. */
	static final String UNCONFIGURED_ROLE = "example-add-on:UNCONFIGURED";

	@Override
	public String getName() {
		return NAME;
	}

	@Override
	public String getUrlMapping() {
		return URL_MAPPING;
	}

	@Override
	public String[] getAccessGrantingRoles() {
		return requiredRoles(configuredRoles()).toArray(new String[0]);
	}

	String configuredRoles() {
		return AppConstants.getInstance().getProperty(SECURITY_ROLES_PROPERTY);
	}

	/** The comma list of {@code servlet.exampleAddOn.securityRoles}; nothing left means the role nobody holds. */
	static List<String> requiredRoles(String raw) {
		List<String> roles = new ArrayList<>();
		if (raw != null) {
			for (String part : raw.split(",")) {
				String role = part.trim();
				if (!role.isEmpty() && !roles.contains(role)) {
					roles.add(role);
				}
			}
		}
		if (roles.isEmpty()) {
			roles.add(UNCONFIGURED_ROLE);
		}
		return roles;
	}

	static String body(String greeting) {
		return "{\"addOn\":\"example\",\"greeting\":\"" + jsonString(greeting) + "\"}";
	}

	static String jsonString(String s) {
		StringBuilder b = new StringBuilder();
		for (char c : (s == null ? "" : s).toCharArray()) {
			switch (c) {
				case '"' -> b.append("\\\"");
				case '\\' -> b.append("\\\\");
				case '\n' -> b.append("\\n");
				case '\r' -> b.append("\\r");
				case '\t' -> b.append("\\t");
				default -> {
					if (c < 0x20) {
						b.append(String.format("\\u%04x", (int) c));
					} else {
						b.append(c);
					}
				}
			}
		}
		return b.toString();
	}

	@Override
	protected void doGet(HttpServletRequest req, HttpServletResponse resp) throws IOException {
		boolean allowed = req.getUserPrincipal() != null
				&& requiredRoles(configuredRoles()).stream().anyMatch(req::isUserInRole);
		if (!allowed) {
			resp.sendError(HttpServletResponse.SC_UNAUTHORIZED, "authentication required");
			return;
		}
		byte[] out = body(AppConstants.getInstance().getProperty(GREETING_PROPERTY)).getBytes(StandardCharsets.UTF_8);
		resp.setContentType("application/json");
		resp.setCharacterEncoding("UTF-8");
		resp.setHeader("Cache-Control", "no-store");
		resp.getOutputStream().write(out);
	}
}
