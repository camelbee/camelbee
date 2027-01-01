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

package org.camelbee.mcp;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import java.nio.charset.StandardCharsets;
import org.apache.camel.CamelContext;
import org.camelbee.config.CamelBeeCoreBeans;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;

class McpControllerTest {

  private static final String TOKEN = "a-token-of-more-than-24-characters";

  private final ApplicationContextRunner runner = new ApplicationContextRunner()
      .withBean(CamelContext.class, () -> mock(CamelContext.class))
      .withUserConfiguration(CamelBeeCoreBeans.class, McpController.class)
      .withPropertyValues("camelbee.context-enabled=true", "camelbee.mcp.token=" + TOKEN);

  private static ResponseEntity<String> post(McpController controller, String token, String body) throws Exception {
    final MockHttpServletRequest request = new MockHttpServletRequest("POST", McpServer.PATH);
    request.setContent(body.getBytes(StandardCharsets.UTF_8));
    if (token != null) {
      request.addHeader("Authorization", "Bearer " + token);
    }
    return controller.post(request);
  }

  @Test
  void passesTheAnswerOn() {
    runner.withPropertyValues("camelbee.mcp.enabled=true").run(context -> {
      final McpController controller = context.getBean(McpController.class);

      final ResponseEntity<String> answer = post(controller, TOKEN, "{\"id\":1,\"method\":\"tools/list\"}");
      assertThat(answer.getStatusCode().value()).isEqualTo(200);
      assertThat(answer.getHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_JSON);
      assertThat(answer.getBody()).contains("get_overview");

      final ResponseEntity<String> refused = post(controller, null, "{}");
      assertThat(refused.getStatusCode().value()).isEqualTo(401);
      assertThat(refused.getHeaders().getFirst("WWW-Authenticate")).isEqualTo("Bearer");

      assertThat(controller.notSupported().getStatusCode().value()).isEqualTo(405);
    });
  }

  @Test
  void isOffByDefault() {
    runner.run(context -> {
      final McpController controller = context.getBean(McpController.class);

      final ResponseEntity<String> answer = post(controller, TOKEN, "{}");
      assertThat(answer.getStatusCode().value()).isEqualTo(404);
      assertThat(answer.getBody()).isNull();
      assertThat(controller.notSupported().getStatusCode().value()).isEqualTo(404);
    });
  }
}
