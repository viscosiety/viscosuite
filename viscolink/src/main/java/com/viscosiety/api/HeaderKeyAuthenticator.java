/*
   Copyright 2022-2024 WeAreFrank!

   Licensed under the Apache License, Version 2.0 (the "License");
   you may not use this file except in compliance with the License.
   You may obtain a copy of the License at

       http://www.apache.org/licenses/LICENSE-2.0

   Unless required by applicable law or agreed to in writing, software
   distributed under the License is distributed on an "AS IS" BASIS,
   WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
   See the License for the specific language governing permissions and
   limitations under the License.
*/
package com.viscosiety.api;

import jakarta.servlet.http.HttpServletResponse;

import org.apache.commons.lang3.StringUtils;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.ProviderManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.provisioning.InMemoryUserDetailsManager;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.www.BasicAuthenticationFilter;

import org.frankframework.lifecycle.servlets.AbstractServletAuthenticator;

import org.frankframework.credentialprovider.CredentialFactory;
import org.frankframework.credentialprovider.ICredentials;

/**
 * Validate an opaque header credential using a configured Frank credential alias. The key is the alias's password.
 * The username is optional: the caller is named after the alias's username, else the configured {@code username},
 * else {@value #DEFAULT_USERNAME}, so a secret that holds only a key can be used as is. The same change is on the
 * Frank!Framework branch feature/api-authentication-groups (InMemoryAuthenticator with apiKeyHeader).
 */
public final class HeaderKeyAuthenticator extends AbstractServletAuthenticator {
	/** The caller's name when neither the alias nor the configuration supplies a username. */
	public static final String DEFAULT_USERNAME = "api-key";

	private String username;
	private String password;
	private String authAlias;
	private String apiKeyHeader;

	public void setUsername(String username) { this.username = username; }
	public void setPassword(String password) { this.password = password; }
	public void setAuthAlias(String authAlias) { this.authAlias = authAlias; }
	public void setApiKeyHeader(String apiKeyHeader) { this.apiKeyHeader = apiKeyHeader; }

	@Override
	public SecurityFilterChain configure(HttpSecurity http) {
		ICredentials credentials = CredentialFactory.getCredentials(authAlias, username, password);
		UserDetails userDetails = createUserDetails(credentials);

		InMemoryUserDetailsManager udm = new InMemoryUserDetailsManager(userDetails);
		String headerName = apiKeyHeader;
		if (headerName == null || !headerName.matches("[A-Za-z0-9-]+")) {
			throw new IllegalArgumentException("Invalid API key header name");
		}
		AuthenticationEntryPoint unauthorized = (request, response, error) -> response.sendError(HttpServletResponse.SC_UNAUTHORIZED);
		var filter = new BasicAuthenticationFilter(new ProviderManager(new DaoAuthenticationProvider(udm)), unauthorized);
		filter.setAuthenticationConverter(request -> {
			var values = request.getHeaders(headerName);
			if (!values.hasMoreElements()) {
				return null;
			}
			String key = values.nextElement();
			if (values.hasMoreElements() || StringUtils.isBlank(key)) {
				throw new BadCredentialsException("Expected one API key");
			}
			return UsernamePasswordAuthenticationToken.unauthenticated(userDetails.getUsername(), key);
		});
		http.addFilter(filter).exceptionHandling(errors -> errors.authenticationEntryPoint(unauthorized));
		return http.build();
	}

	protected UserDetails createUserDetails(ICredentials credentials) {
		String user = credentials.getUsername();
		String pass = credentials.getPassword();

		if (StringUtils.isBlank(pass)) {
			throw new IllegalArgumentException("An API key must be provided either directly as the password or via an AuthAlias");
		}
		if (StringUtils.isBlank(user)) {
			user = StringUtils.isNotBlank(username) ? username : DEFAULT_USERNAME;
		}

		return User.builder()
				.username(user)
				.password("{noop}"+pass)
				.roles(getSecurityRoles().toArray(new String[0]))
				.build();
	}
}
