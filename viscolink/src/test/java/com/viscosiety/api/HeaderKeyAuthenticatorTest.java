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

package com.viscosiety.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import org.frankframework.credentialprovider.ICredentials;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.userdetails.UserDetails;

class HeaderKeyAuthenticatorTest {

    private static ICredentials credentials(String username, String password) {
        ICredentials credentials = mock(ICredentials.class);
        when(credentials.getUsername()).thenReturn(username);
        when(credentials.getPassword()).thenReturn(password);
        return credentials;
    }

    @Test
    void keyWithoutUsernameTakesTheConfiguredUsername() {
        HeaderKeyAuthenticator authenticator = new HeaderKeyAuthenticator();
        authenticator.setUsername("partner");
        UserDetails user = authenticator.createUserDetails(credentials(null, "key1"));
        assertEquals("partner", user.getUsername());
        assertEquals("{noop}key1", user.getPassword());
    }

    @Test
    void keyWithoutAnyUsernameTakesTheDefaultName() {
        UserDetails user = new HeaderKeyAuthenticator().createUserDetails(credentials("  ", "key1"));
        assertEquals(HeaderKeyAuthenticator.DEFAULT_USERNAME, user.getUsername());
    }

    @Test
    void usernameOfTheAliasIsKept() {
        HeaderKeyAuthenticator authenticator = new HeaderKeyAuthenticator();
        authenticator.setUsername("partner");
        assertEquals("caller", authenticator.createUserDetails(credentials("caller", "key1")).getUsername());
    }

    @Test
    void missingKeyIsRefused() {
        HeaderKeyAuthenticator authenticator = new HeaderKeyAuthenticator();
        authenticator.setUsername("partner");
        IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                () -> authenticator.createUserDetails(credentials("partner", "")));
        assertEquals("An API key must be provided either directly as the password or via an AuthAlias", error.getMessage());
    }

    @Test
    void theKeyIsComparedAsBytes() {
        var matcher = HeaderKeyAuthenticator.CONSTANT_TIME_KEY_MATCHER;
        assertTrue(matcher.matches("key1", "{noop}key1"));
        assertFalse(matcher.matches("key2", "{noop}key1"));
        assertFalse(matcher.matches("key", "{noop}key1"));
        assertFalse(matcher.matches(null, "{noop}key1"));
        assertTrue(matcher.matches("sleutel-é", matcher.encode("sleutel-é")));
    }
}

