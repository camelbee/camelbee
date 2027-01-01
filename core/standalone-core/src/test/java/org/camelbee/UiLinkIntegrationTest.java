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
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.main.Main;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/** With the login of the UI, agents and the code of routes switched on. */
class UiLinkIntegrationTest {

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
    main.addOverrideProperty("camelbee.auth-enabled", "true");
    main.addOverrideProperty("camelbee.password", UiLinkCheck.PASSWORD);
    main.addOverrideProperty("camelbee.code-enabled", "true");
    main.addOverrideProperty("uilink.test.name", "orders");
    main.addOverrideProperty("uilink.test.password", "uilink-secret");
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
  void uiAndAgentWorkTogether() throws Exception {
    UiLinkCheck.uiAndAgentWorkTogether(server);
  }

  @Test
  void everyReadingToolAnswers() throws Exception {
    UiLinkCheck.everyReadingToolAnswers(server);
  }

  @Test
  void codeAndSettingsAreShown() throws Exception {
    // added here and not as a bean, which the other tests of this module would find too
    if (main.getCamelContext().getRoute("uiLinkTestRoute") == null) {
      main.getCamelContext().addRoutes(new RouteBuilder() {

        @Override
        public void configure() {
          from("direct:uiLinkTest").routeId("uiLinkTestRoute")
              .to("log:{{uilink.test.name}}?marker={{uilink.test.password}}");
        }
      });
    }
    UiLinkCheck.codeAndSettingsAreShown(server, "uiLinkTestRoute", "uilink.test.name", "uilink-secret");
  }
}
