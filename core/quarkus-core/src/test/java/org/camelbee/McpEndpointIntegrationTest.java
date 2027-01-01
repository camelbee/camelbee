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
import java.util.Map;
import org.junit.jupiter.api.Test;

@QuarkusTest
@TestProfile(McpEndpointIntegrationTest.McpProfile.class)
class McpEndpointIntegrationTest {

  /** With the UI login off, to show that the MCP token is needed anyway. */
  public static class McpProfile implements QuarkusTestProfile {

    @Override
    public Map<String, String> getConfigOverrides() {
      return Map.of(
          "camelbee.context-enabled", "true",
          "camelbee.auth-enabled", "false",
          "camelbee.mcp.enabled", "true",
          "camelbee.mcp.token", McpEndpointCheck.TOKEN);
    }
  }

  private static String server() {
    return "http://localhost:" + System.getProperty("quarkus.http.test-port", "8081");
  }

  @Test
  void agentWithTokenGetsAnswers() throws Exception {
    McpEndpointCheck.worksWithToken(server(), "Quarkus - ");
  }

  @Test
  void everythingElseIsRefused() throws Exception {
    McpEndpointCheck.refusesEverythingElse(server());
  }

  @Test
  void withoutALoginTheUiPartIsOff() throws Exception {
    UiLinkCheck.isOffWithoutALogin(server());
  }
}
