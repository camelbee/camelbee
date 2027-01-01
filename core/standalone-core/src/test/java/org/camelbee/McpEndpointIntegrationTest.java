/*
 * Copyright 2023 Rahmi Ege Karaosmanoglu
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package org.camelbee;

import java.net.ServerSocket;
import org.apache.camel.main.Main;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/** With the UI login off, to show that the MCP token is needed anyway. */
class McpEndpointIntegrationTest {

  private static Main main;

  private static String server;

  @BeforeAll
  static void start() throws Exception {
    final int port;
    try (ServerSocket socket = new ServerSocket(0)) {
      port = socket.getLocalPort();
    }
    server = "http://localhost:" + port;

    main = new Main();
    main.addOverrideProperty("camel.management.port", String.valueOf(port));
    main.addOverrideProperty("camelbee.context-enabled", "true");
    main.addOverrideProperty("camelbee.auth-enabled", "false");
    main.addOverrideProperty("camelbee.mcp.enabled", "true");
    main.addOverrideProperty("camelbee.mcp.token", McpEndpointCheck.TOKEN);
    CamelBee.register(main);
    main.start();
  }

  @AfterAll
  static void stop() {
    main.stop();
  }

  @Test
  void agentWithTokenGetsAnswers() throws Exception {
    McpEndpointCheck.worksWithToken(server, "Standalone - ");
  }

  @Test
  void everythingElseIsRefused() throws Exception {
    McpEndpointCheck.refusesEverythingElse(server);
  }

  @Test
  void withoutALoginTheUiPartIsOff() throws Exception {
    UiLinkCheck.isOffWithoutALogin(server);
  }
}
