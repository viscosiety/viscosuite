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

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

import jakarta.servlet.http.HttpServletResponse;

import org.apache.commons.lang3.StringUtils;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.ProviderManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.crypto.password.PasswordEncoder;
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
	private static final String NOOP_PREFIX = "{noop}";

	/**
	 * Compares a presented key with the configured one in constant time (bytes, MessageDigest.isEqual), so the time
	 * a refusal takes does not reveal how much of the key was right. Same as InMemoryAuthenticator in F!F PR #12197.
	 */
	static final PasswordEncoder CONSTANT_TIME_KEY_MATCHER = new PasswordEncoder() {
		@Override
		public String encode(CharSequence rawPassword) {
			return NOOP_PREFIX + rawPassword;
		}

		@Override
		public boolean matches(CharSequence rawPassword, String encodedPassword) {
			if (rawPassword == null || encodedPassword == null) {
				return false;
			}
			String expected = encodedPassword.startsWith(NOOP_PREFIX) ? encodedPassword.substring(NOOP_PREFIX.length()) : encodedPassword;
			return MessageDigest.isEqual(rawPassword.toString().getBytes(StandardCharsets.UTF_8), expected.getBytes(StandardCharsets.UTF_8));
		}
	};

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
		DaoAuthenticationProvider provider = new DaoAuthenticationProvider(udm);
		provider.setPasswordEncoder(CONSTANT_TIME_KEY_MATCHER);
		var filter = new BasicAuthenticationFilter(new ProviderManager(provider), unauthorized);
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
