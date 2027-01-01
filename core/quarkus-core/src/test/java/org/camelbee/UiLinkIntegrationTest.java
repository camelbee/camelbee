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

import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.QuarkusTestProfile;
import io.quarkus.test.junit.TestProfile;
import jakarta.inject.Inject;
import java.util.Map;
import org.apache.camel.CamelContext;
import org.apache.camel.builder.RouteBuilder;
import org.junit.jupiter.api.Test;

@QuarkusTest
@TestProfile(UiLinkIntegrationTest.UiLinkProfile.class)
class UiLinkIntegrationTest {

  /** With the login of the UI, agents and the code of routes switched on. */
  public static class UiLinkProfile implements QuarkusTestProfile {

    @Override
    public Map<String, String> getConfigOverrides() {
      return Map.of(
          "camelbee.context-enabled", "true",
          "camelbee.auth-enabled", "true",
          "camelbee.password", UiLinkCheck.PASSWORD,
          "camelbee.code-enabled", "true",
          "uilink.test.name", "orders",
          "uilink.test.password", "uilink-secret",
          "camelbee.mcp.enabled", "true",
          "camelbee.mcp.token", McpEndpointCheck.TOKEN);
    }
  }

  @Inject
  CamelContext camelContext;

  private static String server() {
    return "http://localhost:" + System.getProperty("quarkus.http.test-port", "8081");
  }

  @Test
  void uiAndAgentWorkTogether() throws Exception {
    UiLinkCheck.uiAndAgentWorkTogether(server());
  }

  @Test
  void everyReadingToolAnswers() throws Exception {
    UiLinkCheck.everyReadingToolAnswers(server());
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
    UiLinkCheck.codeAndSettingsAreShown(server(), "uiLinkTestRoute", "uilink.test.name", "uilink-secret");
  }
}
