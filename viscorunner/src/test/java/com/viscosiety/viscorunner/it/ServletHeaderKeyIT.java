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

package com.viscosiety.viscorunner.it;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.net.http.HttpRequest;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;

/**
 * All REST endpoints behind one header key, without endpoint groups: {@code ApiListenerServlet}'s own login is an
 * IN_MEMORY authenticator with {@code apiKeyHeader}, and the key comes without a username.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class ServletHeaderKeyIT {
    private static final String API = "/runtime/api/";
    private static final String HEADER = "X-API-Key";

    private final TunnelApiLauncher runtime = new TunnelApiLauncher("ServletHeaderKeyIT", true,
            "src/test/resources/api-groups", "apigroups");

    @BeforeAll
    void start() throws Exception {
        runtime.start(runtime.withConsoleLogin(List.of(
                "-Dviscolink.context.path=/runtime",
                "-Dviscolink.rewrite.rules=" + Path.of("conf/Catalina/localhost/rewrite.config").toAbsolutePath(),
                "-Dapplication.security.http.authentication=true",
                "-Dapplication.security.http.transportGuarantee=NONE",
                "-Dapplication.security.http.authenticators=apiKey,agent",
                "-Dapplication.security.http.authenticators.apiKey.type=IN_MEMORY",
                "-Dapplication.security.http.authenticators.apiKey.password=" + runtime.publicPassword,
                "-Dapplication.security.http.authenticators.apiKey.apiKeyHeader=" + HEADER,
                "-Dapplication.security.http.authenticators.agent.type=IN_MEMORY",
                "-Dapplication.security.http.authenticators.agent.username=local-agent",
                "-Dapplication.security.http.authenticators.agent.password=" + runtime.consolePassword,
                "-Dservlet.agentApi.authenticator=agent",
                "-Dservlet.agentApi.securityRoles=TenantAgent",
                "-Dservlet.ApiListenerServlet.authenticator=apiKey",
                "-Dservlet.ApiListenerServlet.securityRoles=ApiKeyCaller")));
        runtime.awaitReady(() -> withKey("ping", runtime.publicPassword), "header-key listener");
    }

    private int withKey(String path, String key) throws Exception {
        var request = HttpRequest.newBuilder(runtime.open(API + path)).header(HEADER, key).build();
        return runtime.send(runtime.http, request).statusCode();
    }

    @Test
    void theKeyOpensEveryEndpoint() throws Exception {
        assertEquals(200, withKey("ping", runtime.publicPassword));
        assertEquals(200, withKey("webhooks/ping", runtime.publicPassword));
    }

    @Test
    void noKeyWrongKeyOrBasicLoginIsRefused() throws Exception {
        assertEquals(401, runtime.send(runtime.http, TunnelApiLauncher.get(runtime.open(API + "ping"), null, null)).statusCode());
        assertEquals(401, withKey("ping", "wrong-" + runtime.publicPassword));
        assertEquals(401, runtime.send(runtime.http,
                TunnelApiLauncher.get(runtime.open(API + "ping"), "api-key", runtime.publicPassword)).statusCode());
    }

    @Test
    void authorizedGatewayStillReachesTheEndpoints() throws Exception {
        var uri = runtime.open("/runtime/api-service/api/ping");
        assertEquals(401, runtime.send(runtime.http, TunnelApiLauncher.get(uri, null, null)).statusCode());
        assertEquals(200, runtime.send(runtime.http, TunnelApiLauncher.get(uri, "local-agent", runtime.consolePassword)).statusCode());
    }

    /** The gateway forwards inside the container, which hands the query string on by itself: adding it doubled every value. */
    @Test
    void aQueryParameterArrivesOnceThroughTheGateway() throws Exception {
        String query = "echo?q=J%26J%20UP-5&other=1";
        var direct = HttpRequest.newBuilder(runtime.open(API + query)).header(HEADER, runtime.publicPassword).build();
        assertEquals("J&J UP-5", runtime.send(runtime.http, direct).body());
        var uri = runtime.open("/runtime/api-service/api/" + query);
        assertEquals("J&J UP-5", runtime.send(runtime.http,
                TunnelApiLauncher.get(uri, "local-agent", runtime.consolePassword)).body());
    }

    @AfterAll
    void stop() {
        runtime.stop();
    }
}
