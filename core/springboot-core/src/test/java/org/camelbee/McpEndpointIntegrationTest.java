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

import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.TestPropertySource;

/** With the UI login off, to show that the MCP token is needed anyway. */
@SpringBootTest(
    classes = McpEndpointIntegrationTest.McpTestApplication.class,
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
// Camel allows one CamelServlet per JVM, so the context has to go before the next class starts its own.
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@TestPropertySource(properties = {
    "camelbee.context-enabled=true",
    "camelbee.auth-enabled=false",
    "camelbee.mcp.enabled=true",
    "camelbee.mcp.token=" + McpEndpointCheck.TOKEN,
    "spring.main.allow-bean-definition-overriding=true",
})
class McpEndpointIntegrationTest {

  @SpringBootApplication
  static class McpTestApplication {
  }

  @LocalServerPort
  private int port;

  @Test
  void agentWithTokenGetsAnswers() throws Exception {
    McpEndpointCheck.worksWithToken("http://localhost:" + port, "SpringBoot - ");
  }

  @Test
  void everythingElseIsRefused() throws Exception {
    McpEndpointCheck.refusesEverythingElse("http://localhost:" + port);
  }

  @Test
  void withoutALoginTheUiPartIsOff() throws Exception {
    UiLinkCheck.isOffWithoutALogin("http://localhost:" + port);
  }
}
