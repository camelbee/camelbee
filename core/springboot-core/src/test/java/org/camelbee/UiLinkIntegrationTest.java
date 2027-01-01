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

import org.apache.camel.CamelContext;
import org.apache.camel.builder.RouteBuilder;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.TestPropertySource;

/** With the login of the UI, agents and the code of routes switched on. */
@SpringBootTest(
    classes = UiLinkIntegrationTest.UiLinkTestApplication.class,
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
// Camel allows one CamelServlet per JVM, so the context has to go before the next class starts its own.
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@TestPropertySource(properties = {
    "camelbee.context-enabled=true",
    "camelbee.auth-enabled=true",
    "camelbee.password=" + UiLinkCheck.PASSWORD,
    "camelbee.code-enabled=true",
    "uilink.test.name=orders",
    "uilink.test.password=uilink-secret",
    "camelbee.mcp.enabled=true",
    "camelbee.mcp.token=" + McpEndpointCheck.TOKEN,
    "spring.main.allow-bean-definition-overriding=true",
})
class UiLinkIntegrationTest {

  @SpringBootApplication
  static class UiLinkTestApplication {
  }

  @Autowired
  private CamelContext camelContext;

  @LocalServerPort
  private int port;

  @Test
  void uiAndAgentWorkTogether() throws Exception {
    UiLinkCheck.uiAndAgentWorkTogether("http://localhost:" + port);
  }

  @Test
  void everyReadingToolAnswers() throws Exception {
    UiLinkCheck.everyReadingToolAnswers("http://localhost:" + port);
  }

  @Test
  void codeAndSettingsAreShown() throws Exception {
    // added here and not as a bean, which the other tests of this module would find too
    if (camelContext.getRoute("uiLinkTestRoute") == null) {
      camelContext.addRoutes(new RouteBuilder() {

        @Override
        public void configure() {
          from("direct:uiLinkTest").routeId("uiLinkTestRoute")
              .to("log:{{uilink.test.name}}?marker={{uilink.test.password}}");
        }
      });
    }
    UiLinkCheck.codeAndSettingsAreShown("http://localhost:" + port, "uiLinkTestRoute", "uilink.test.name", "uilink-secret");
  }
}
